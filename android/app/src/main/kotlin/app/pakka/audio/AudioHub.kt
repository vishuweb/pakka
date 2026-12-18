package app.pakka.audio

import app.pakka.core.audio.AudioFrame
import app.pakka.core.privacy.Receipt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Why the mic is open; every window is one of the FR-PRIV-2 windows. */
enum class MicPurpose { LISTEN, YES, VERIFY, PAIRING, POWER_RESTORE, CALIBRATION, TV_SOUND }

/** One microphone stream. [read] returns the next frame, or null when the stream has ended. */
interface Recorder {
    fun start()
    fun stop()
    suspend fun read(): AudioFrame?
}

/**
 * The one shared microphone (FR-PRIV-2). The recorder runs only while at least one window is
 * open: the first window opens it, the last one to close stops it. A window closes when its
 * block returns or throws, or at `maxMs`, whichever comes first. The time the recorder was open
 * goes into the current receipt once, even when windows overlap.
 */
class AudioHub(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val recorderFactory: () -> Recorder,
    private val receipt: () -> Receipt,
    private val now: () -> Long,
    /** Chup (FR-PRIV-4): while true, a window gets no frames and the mic stays off. */
    private val muted: () -> Boolean = { false },
) {
    private val _frames = MutableSharedFlow<AudioFrame>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Every frame while any window is open. Prefer the flow a window hands its block. */
    val frames: SharedFlow<AudioFrame> = _frames.asSharedFlow()

    private val lock = Any()
    private var open = 0
    private var recorder: Recorder? = null
    private var reader: Job? = null
    private var openedAt = 0L

    /** Number of windows open now (for the debug overlay and tests). */
    val openWindows: Int get() = synchronized(lock) { open }

    suspend fun <T> window(maxMs: Long, purpose: MicPurpose, block: suspend (Flow<AudioFrame>) -> T): T = coroutineScope {
        if (muted()) return@coroutineScope block(emptyFlow())
        val handle = acquire()
        val deadline = now() + maxMs
        val timer = launch { delay(maxMs); release(handle) }
        try {
            block(
                flow {
                    withTimeoutOrNull((deadline - now()).coerceAtLeast(0)) { _frames.collect { emit(it) } }
                },
            )
        } finally {
            timer.cancel()
            release(handle)
        }
    }

    private class Handle {
        var released = false
    }

    /** The count only goes up once the recorder runs; if it can't start, nothing changes and the error is rethrown. */
    private fun acquire(): Handle = synchronized(lock) {
        if (recorder == null) {   // none open, or chup stopped it while windows were open
            val r = recorderFactory()
            try {
                r.start()
            } catch (e: Throwable) {
                runCatching { r.stop() }
                throw e
            }
            recorder = r
            openedAt = now()
            reader = scope.launch(io) {
                while (isActive) {
                    val f = r.read() ?: break
                    _frames.emit(f)
                }
            }
        }
        open++
        Handle()
    }

    private fun release(h: Handle) {
        val stop: Recorder?
        val ms: Long
        synchronized(lock) {
            if (h.released) return
            h.released = true
            if (--open > 0) return
            reader?.cancel()
            reader = null
            stop = recorder
            recorder = null
            ms = now() - openedAt
        }
        if (stop == null) return   // chup already stopped it and counted its time
        stop.stop()
        receipt().micMs(ms.coerceAtLeast(0))
    }

    /**
     * Chup (FR-PRIV-4): stops the mic now. Open windows get no more frames and end at their own time; the time the
     * mic was on is counted once, here.
     */
    fun cut() {
        val stop: Recorder
        val ms: Long
        synchronized(lock) {
            stop = recorder ?: return
            reader?.cancel()
            reader = null
            recorder = null
            ms = now() - openedAt
        }
        stop.stop()
        receipt().micMs(ms.coerceAtLeast(0))
    }
}
