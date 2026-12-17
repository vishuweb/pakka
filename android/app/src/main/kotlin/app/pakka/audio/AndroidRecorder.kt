package app.pakka.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaRecorder
import android.util.Log
import app.pakka.core.audio.AudioFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * `AudioRecord`, VOICE_RECOGNITION, 16 kHz mono 16-bit, 20 ms frames. Each frame's `t0Ns` comes
 * from `getTimestamp(TIMEBASE_MONOTONIC)`, extrapolated by frame position. Nothing is stored.
 */
class AndroidRecorder(private val frameSamples: Int = 320) : Recorder {
    private var rec: AudioRecord? = null
    private var position = 0L
    private val ts = AudioTimestamp()

    @SuppressLint("MissingPermission") // The dock asks for RECORD_AUDIO at setup; without it start() throws and the window fails.
    override fun start() {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val r = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(min, frameSamples * 2 * 8),
        )
        check(r.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord not initialised" }
        r.startRecording()
        position = 0
        rec = r
    }

    override fun stop() {
        rec?.let {
            runCatching { it.stop() }
            it.release()
        }
        rec = null
    }

    override suspend fun read(): AudioFrame? = withContext(Dispatchers.IO) {
        val r = rec ?: return@withContext null
        val buf = ShortArray(frameSamples)
        var n = 0
        while (n < frameSamples) {
            val got = r.read(buf, n, frameSamples - n)
            if (got <= 0) return@withContext null
            n += got
        }
        val t0 = if (r.getTimestamp(ts, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) {
            ts.nanoTime + (position - ts.framePosition) * 1_000_000_000L / RATE
        } else {
            System.nanoTime() - frameSamples * 1_000_000_000L / RATE
        }
        position += frameSamples
        AudioFrame(buf, RATE, t0)
    }

    companion object {
        const val RATE = 16_000

        /** Logs whether the phone offers the UNPROCESSED source (research 03): it is probed, not used yet. */
        fun logUnprocessedSupport(am: AudioManager) {
            Log.i("Audio", "UNPROCESSED source: ${am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)}")
        }
    }
}
