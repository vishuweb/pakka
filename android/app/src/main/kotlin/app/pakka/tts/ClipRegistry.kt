package app.pakka.tts

import app.pakka.R
import app.pakka.core.nlu.Clip

/**
 * Maps a clip to its recording in `res/raw`: phrases are `p_<id>`, numbers `n<1-30>`, clock
 * hours `h_<daypart>_<hour>` ("subah 4 baje" is `h_subah_4`).
 */
class ClipRegistry(private val raw: Map<String, Int> = rawResources()) {
    fun has(c: Clip): Boolean = nameOf(c) in raw

    fun resIdFor(c: Clip): Int = requireNotNull(raw[nameOf(c)]) { "no recording for $c (${nameOf(c)})" }

    companion object {
        fun nameOf(c: Clip): String = when (c) {
            is Clip.Phrase -> "p_${c.id}"
            is Clip.Num -> "n${c.n}"
            is Clip.Hour -> "h_${c.part.name.lowercase()}_${c.h}"
        }

        /** Every `R.raw` entry by name. */
        fun rawResources(): Map<String, Int> =
            R.raw::class.java.fields.filter { it.type == Int::class.javaPrimitiveType }.associate { it.name to it.getInt(null) }
    }
}
