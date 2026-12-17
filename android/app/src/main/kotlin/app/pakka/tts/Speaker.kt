package app.pakka.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import app.pakka.core.nlu.Clip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** Something that can say a list of recorded clips. The action runner (A8) tests fake it. */
interface Voice {
    suspend fun say(clips: List<Clip>)
}

/**
 * Plays recorded clips one after another and returns when the last one ends. Day and night have
 * their own volume (FR-NIGHT-4); the night level is low enough for a dark bedroom.
 */
class Speaker(
    private val context: Context,
    private val registry: ClipRegistry,
    private val night: () -> Boolean,
    private val dayVolume: Float = 1.0f,
    private val nightVolume: Float = 0.35f,
) : Voice {
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    override suspend fun say(clips: List<Clip>) = withContext(Dispatchers.Main) {
        val v = if (night()) nightVolume else dayVolume
        for (c in clips) playOne(registry.resIdFor(c), v)
    }

    private suspend fun playOne(resId: Int, volume: Float) {
        val afd = context.resources.openRawResourceFd(resId) ?: return
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(attributes)
            afd.use { mp.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            mp.prepare()
            mp.setVolume(volume, volume)
            suspendCancellableCoroutine { cont ->
                mp.setOnCompletionListener { if (cont.isActive) cont.resume(Unit) }
                mp.setOnErrorListener { _, _, _ -> if (cont.isActive) cont.resume(Unit); true }
                cont.invokeOnCancellation { runCatching { mp.stop() } }
                mp.start()
            }
        } finally {
            mp.release()
        }
    }
}
