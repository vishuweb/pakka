package app.pakka.demo

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import app.pakka.core.audio.BeepEvent
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/** Sounds the virtual AC's beep through the speaker, so the demo is heard as well as seen. */
object ToneBeeper {
    private const val SR = 44_100

    suspend fun play(e: BeepEvent) {
        val pulse = SR * e.durationMs / 1_000
        val gap = SR * VirtualAc.gapMs() / 1_000
        val total = e.count * pulse + (e.count - 1) * gap
        val ramp = SR * 5 / 1_000
        val pcm = ShortArray(total)
        for (k in 0 until e.count) {
            val o = k * (pulse + gap)
            for (i in 0 until pulse) {
                val env = min(1.0, min(i, pulse - 1 - i) / ramp.toDouble())
                pcm[o + i] = (12_000 * env * sin(2 * PI * e.freqHz * i / SR)).toInt().toShort()
            }
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SR)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(total * 2)
            .build()
        try {
            track.write(pcm, 0, pcm.size)
            track.play()
            delay(total * 1_000L / SR + 50)
        } finally {
            track.release()
        }
    }
}
