package app.pakka.testset

import android.content.Context
import androidx.core.content.edit
import app.pakka.audio.AudioClip
import app.pakka.camera.DisplayShot
import app.pakka.core.model.DisplayRead
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** When the AC owner agreed to the test set (epoch ms), or null: off. */
interface ConsentFlag {
    fun agreedAtMs(): Long?
    fun set(ms: Long?)
}

class PrefsConsentFlag(context: Context) : ConsentFlag {
    private val prefs = context.getSharedPreferences("pakka_eval", Context.MODE_PRIVATE)
    override fun agreedAtMs(): Long? = prefs.getLong(KEY, -1L).takeIf { it >= 0 }
    override fun set(ms: Long?) = prefs.edit { if (ms == null) remove(KEY) else putLong(KEY, ms) }

    private companion object {
        const val KEY = "owner_ok_ms"
    }
}

/**
 * A18 Step 3 (eval build only): writes the consented test set into [dir]. Each display frame is a small grey PGM of
 * the box and its surroundings; each verify window is a 16-bit WAV; every file gets one line in `index.jsonl` with
 * what the reader or the beep detector said, and `"truth": null` for a person to fill in. Nothing leaves the phone.
 */
class TestSetWriter(private val dir: File, private val consent: ConsentFlag, private val clock: () -> Long) : TestSet {
    private val lock = Any()
    private var seq = 0
    private var crops = -1
    private var sounds = -1

    override fun on(): Boolean = consent.agreedAtMs() != null

    override fun switchOn() = consent.set(clock())

    override fun switchOff() = consent.set(null)

    override fun status(): String {
        val at = consent.agreedAtMs() ?: return "off (nothing saved)"
        counts()
        return String.format(Locale.ROOT, "on (owner's OK at %tR) · %d crop%s, %d sound%s in %s", at, crops, if (crops == 1) "" else "s", sounds, if (sounds == 1) "" else "s", dir.path)
    }

    override suspend fun save(shot: DisplayShot): Int {
        if (!on()) return 0
        return withContext(Dispatchers.IO) {
            synchronized(lock) {
                counts()
                dir.mkdirs()
                val c = shot.cal
                for (f in shot.frames) {
                    val p = f.patch
                    val name = "d-${clock()}-${++seq}.pgm"
                    File(dir, name).outputStream().use { out ->
                        out.write("P5\n${p.w} ${p.h}\n255\n".toByteArray(Charsets.US_ASCII))
                        out.write(p.pixels)
                    }
                    val quad = c.quad.joinToString(",", "[", "]") { "[${num(it.x - p.x0)},${num(it.y - p.y0)}]" }
                    line(
                        "{\"kind\":\"display\",\"file\":\"$name\",\"wall_ms\":${clock()},\"not_before_ns\":${shot.notBeforeNs}," +
                            "\"frame_ts_ns\":${f.ts},\"frame_read\":\"${label(f.read)}\",\"decision\":\"${label(shot.decision)}\",\"truth\":null," +
                            "\"w\":${p.w},\"h\":${p.h},\"quad\":$quad,\"off_ref\":${num(c.offRef)},\"contrast\":${num(c.contrast)}," +
                            "\"zoom\":${num(c.zoom)},\"iso\":${c.iso},\"exposure_ns\":${c.exposureNs},\"shown_at_setup\":${c.shown}}",
                    )
                    crops++
                }
                shot.frames.size
            }
        }
    }

    override suspend fun save(clip: AudioClip) {
        if (!on()) return
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                counts()
                dir.mkdirs()
                val name = "a-${clock()}-${++seq}.wav"
                File(dir, name).writeBytes(wav(clip.pcm, clip.sampleRate))
                val beeps = clip.beeps.joinToString(",", "[", "]") { ((it.onsetNs - clip.startNs) / 1_000_000L).toString() }
                line(
                    "{\"kind\":\"audio\",\"file\":\"$name\",\"wall_ms\":${clock()},\"start_ns\":${clip.startNs}," +
                        "\"after_ms\":${(clip.afterNs - clip.startNs) / 1_000_000L},\"window_ms\":${clip.windowMs},\"rate\":${clip.sampleRate}," +
                        "\"beeps_ms\":$beeps,\"truth\":null}",
                )
                sounds++
            }
        }
    }

    /** Counts what an earlier run left in the index, once. Under [lock] or before any write. */
    private fun counts() {
        if (crops >= 0) return
        val lines = File(dir, INDEX).takeIf { it.isFile }?.readLines().orEmpty()
        crops = lines.count { "\"kind\":\"display\"" in it }
        sounds = lines.count { "\"kind\":\"audio\"" in it }
    }

    private fun line(json: String) = File(dir, INDEX).appendText(json + "\n")

    private fun label(r: DisplayRead?) = when (r) {
        is DisplayRead.Value -> String.format(Locale.ROOT, "%d (%.2f)", r.tempC, r.margin)
        DisplayRead.Dark -> "dark"
        DisplayRead.Invalid -> "invalid"
        null -> "none"
    }

    private fun num(v: Float) = String.format(Locale.ROOT, "%.2f", v)

    private fun wav(pcm: ShortArray, rate: Int): ByteArray {
        val n = pcm.size * 2
        val out = ByteArray(44 + n)
        fun put(at: Int, s: String) = s.toByteArray(Charsets.US_ASCII).copyInto(out, at)
        fun le32(at: Int, v: Int) { for (i in 0 until 4) out[at + i] = (v ushr (8 * i)).toByte() }
        fun le16(at: Int, v: Int) { out[at] = v.toByte(); out[at + 1] = (v ushr 8).toByte() }
        put(0, "RIFF"); le32(4, 36 + n); put(8, "WAVE"); put(12, "fmt ")
        le32(16, 16); le16(20, 1); le16(22, 1); le32(24, rate); le32(28, rate * 2); le16(32, 2); le16(34, 16)
        put(36, "data"); le32(40, n)
        for (i in pcm.indices) le16(44 + 2 * i, pcm[i].toInt())
        return out
    }

    private companion object {
        const val INDEX = "index.jsonl"
    }
}
