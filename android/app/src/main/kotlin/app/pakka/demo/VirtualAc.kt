package app.pakka.demo

import app.pakka.core.audio.BeepEvent
import app.pakka.core.audio.BeepKind
import app.pakka.core.audio.dsp.BeepTemplate
import app.pakka.core.ir.AcEncoder
import app.pakka.core.ir.Encoders
import app.pakka.core.ir.IrPattern
import app.pakka.core.model.AcField
import app.pakka.core.model.AcMode
import app.pakka.core.model.AcState
import app.pakka.core.model.FanLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.random.Random

/**
 * A simulated AC for phones without an IR emitter and for repeatable tests (D-19, D-25). It knows the frames of
 * one encoder by building them: [AcEncoder.encode] for every state in a grid, plus [AcEncoder.discreteOff]. A frame
 * equal to one of them changes the state and gives a beep; anything else is ignored, as a real AC ignores a frame
 * it can't decode. It has no display, so a result against it is at best ACKNOWLEDGED, and is labelled simulated.
 *
 * [clock] is monotonic ns (the clock of [IrPort][app.pakka.core.ir.IrPort] timings); [play] sounds a beep at its onset.
 */
class VirtualAc(
    encoder: AcEncoder,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val rng: Random = Random.Default,
    private val families: List<AcEncoder> = Encoders.all,
    private val play: suspend (BeepEvent) -> Unit = {},
    /** When a hidden-family AC beeps after the frame ends (a real LG beeps within 50 ms). */
    private val hiddenDelayMs: LongRange = 100L..600L,
) {
    /** Which family the AC answers (A13 pairs against [Hidden]). */
    sealed interface Hidden {
        data class Protocol(val id: String) : Hidden
        data object Random : Hidden
        data object None : Hidden
    }

    private val lock = Any()
    private val lookups = HashMap<String, Map<IrPattern, List<AcState>>>()
    private val heard = ArrayDeque<BeepEvent>()
    private var hidden = false
    private val _state = MutableStateFlow(INITIAL)

    /** The family whose frames it answers; null never answers (an unsupported AC). */
    var answering: AcEncoder? = encoder
        private set

    val state: StateFlow<AcState> = _state.asStateFlow()

    private val _unplugged = MutableStateFlow(false)

    /**
     * Unplugged from the debug overlay, so the failure path can be shown on a phone without IR: like a real AC with
     * no power, it ignores every frame. Off at start and never saved, so a restart plugs it back in.
     */
    val unplugged: StateFlow<Boolean> = _unplugged.asStateFlow()

    /** Unplug ([on]) or plug back in. While unplugged [receive] is false, the state stays and no beep is scheduled. */
    fun unplug(on: Boolean) = synchronized(lock) { _unplugged.value = on }

    /** Answer only one family's frames, after a random 100–600 ms, so pairing can run against an unknown AC. */
    fun hide(h: Hidden) = synchronized(lock) {
        hidden = true
        answering = when (h) {
            is Hidden.Protocol -> Encoders.byId(h.id)
            Hidden.Random -> families.filter { !it.isToggle }.random(rng)
            Hidden.None -> null
        }
    }

    /** A frame that ended at [endNs]. True if the AC understood it (state changed or re-sent, beep scheduled). */
    fun receive(p: IrPattern, endNs: Long): Boolean {
        val event: BeepEvent
        synchronized(lock) {
            if (_unplugged.value) return false
            val enc = answering ?: return false
            val candidates = lookup(enc)[p] ?: return false
            val before = _state.value
            val after = if (!candidates[0].power) before.copy(power = false)
            else candidates.minBy { differences(it, before) }
            val kind = when {
                !after.power -> BeepKind.STOP
                !before.power -> BeepKind.START
                else -> BeepKind.SET
            }
            val delayMs = if (hidden) rng.nextLong(hiddenDelayMs.first, hiddenDelayMs.last + 1) else BEEP_DELAY_MS
            val t = TEMPLATES.getValue(kind)
            event = BeepEvent(endNs + delayMs * 1_000_000L, t.durationMs, t.freqHz, t.count)
            _state.value = after
            heard.addLast(event)
            while (heard.size > KEEP) heard.removeFirst()
        }
        scope.launch {
            waitUntil(event.onsetNs)
            play(event)
        }
        return true
    }

    /** Waits for a beep in the window to finish sounding, or for the window to end if there is none. */
    suspend fun beeps(afterNs: Long, windowMs: Long): List<BeepEvent> {
        val endNs = afterNs + windowMs * 1_000_000L
        val inWindow = { synchronized(lock) { heard.filter { it.onsetNs in afterNs..endNs } } }
        val now = inWindow()
        if (now.isNotEmpty()) {
            waitUntil(now.maxOf { it.onsetNs + soundingNs(it) })
            return now
        }
        waitUntil(endNs)
        return inWindow()
    }

    private suspend fun waitUntil(ns: Long) {
        val ms = (ns - clock() + 999_999) / 1_000_000L
        if (ms > 0) delay(ms)
    }

    private fun lookup(enc: AcEncoder): Map<IrPattern, List<AcState>> = lookups.getOrPut(enc.id) {
        val m = LinkedHashMap<IrPattern, MutableList<AcState>>()
        val swings = if (AcField.SWING in enc.supports) listOf(false, true) else listOf(false)
        val sleeps = if (AcField.SLEEP in enc.supports) listOf(false, true) else listOf(false)
        for (power in listOf(true, false)) for (mode in MODES) for (t in 18..30) for (fan in FanLevel.entries)
            for (swing in swings) for (sleep in sleeps) {
                val s = AcState(power, mode, t, fan, swing, sleep)
                val p = try { enc.encode(s) } catch (_: IllegalArgumentException) { continue }
                m.getOrPut(p) { ArrayList() } += s
            }
        enc.discreteOff?.let { m.getOrPut(it) { ArrayList() }.add(0, INITIAL) }
        m
    }

    companion object {
        /** The family the demo starts with on a phone without IR. */
        const val DEFAULT_FAMILY = "LG"
        const val BEEP_DELAY_MS = 300L
        private const val GAP_MS = 150
        private const val KEEP = 32
        private val MODES = listOf(AcMode.COOL, AcMode.DRY, AcMode.FAN)

        /** Off, at the comfort state: the display is dark. */
        val INITIAL: AcState = AcState.COMFORT.copy(power = false)

        /** The virtual AC's beeps, as the runner's learned templates (on: beep-beep, change: beep, off: one long beep). */
        val TEMPLATES: Map<BeepKind, BeepTemplate> = mapOf(
            BeepKind.START to BeepTemplate(freqHz = 2_700, durationMs = 90, count = 2),
            BeepKind.SET to BeepTemplate(freqHz = 2_700, durationMs = 120, count = 1),
            BeepKind.STOP to BeepTemplate(freqHz = 2_700, durationMs = 500, count = 1),
        )

        /** How long a beep sounds, all pulses and gaps. */
        fun soundingNs(e: BeepEvent): Long = (e.count * e.durationMs + (e.count - 1) * GAP_MS) * 1_000_000L

        fun gapMs(): Int = GAP_MS

        private fun differences(a: AcState, b: AcState): Int =
            listOf(a.mode != b.mode, a.tempC != b.tempC, a.fan != b.fan, a.swing != b.swing, a.sleep != b.sleep).count { it }
    }
}
