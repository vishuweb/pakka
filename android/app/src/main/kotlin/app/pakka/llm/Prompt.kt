package app.pakka.llm

import app.pakka.core.nlu.ToolSchema

/**
 * What Gemma is given (research 01 §2.5, spec Appendix B): a fixed system prompt, the ten tools from the core's
 * [ToolSchema] (every argument an enum or a bounded integer), and one user turn: the STATE line, then either the
 * listen window's audio or the typed words. Never any model text back to the parent: the read-back is templated.
 */
object Prompt {
    val SYSTEM = """
        You turn one short Hindi or Hinglish request into tool calls for the user's AC, TV and fan.
        Reply only with tool calls, at most 5. Use only these tools.
        AC temperature must be 18 to 30; otherwise call ask_clarify with reason OUT_OF_RANGE.
        Leave out the AC mode unless the user names one. "thoda thanda" or "aur thanda" means STATE temperature minus 1; "thoda garam" means plus 1.
        Hours are spoken clock hours 1 to 12 ("4 baje" is 4); the app works out morning or night.
        If the device or the value is unclear, or the request is not about the AC, TV or fan, call ask_clarify. Never guess.
        STATE is what the phone knows from the AC display and its own log. Trust STATE.
    """.trimIndent()

    private val DESCRIPTIONS = mapOf(
        "set_ac" to "Set the AC temperature. Give the mode only if the user names one.",
        "ac_power" to "Turn the AC on or off.",
        "ac_sleep" to "Turn the AC's sleep mode on or off.",
        "ac_off_at" to "Turn the AC off at a spoken clock hour, 1 to 12.",
        "fan_speed" to "Set the ceiling fan speed, 1 to 5.",
        "fan_power" to "Turn the ceiling fan on or off.",
        "tv_power" to "Turn the TV on or off: the state the user wants.",
        "tv_volume" to "Turn the TV volume up or down.",
        "tv_fav" to "Go to one of the five favourite TV channels.",
        "ask_clarify" to "Ask again: the device or value is unclear, out of range, not supported, or nothing was heard.",
    )

    /** One OpenAPI function declaration per tool, in [ToolSchema] order. */
    fun declarations(): List<String> = ToolSchema.tools.map { t ->
        val d = requireNotNull(DESCRIPTIONS[t.name]) { "no description for ${t.name}" }
        "{\"name\":\"${t.name}\",\"description\":\"${esc(d)}\",\"parameters\":${ToolSchema.jsonSchemaFor(t.name)}}"
    }

    /** The user turn: STATE first, then where the request is. */
    fun userTurn(state: String, typed: String?): String =
        if (typed == null) "STATE: $state\nThe request is in the audio."
        else "STATE: $state\nThe request, typed: \"${typed.trim().replace('"', '\'')}\""

    const val SAMPLE_RATE = 16_000
    const val MAX_AUDIO_BYTES = 30 * SAMPLE_RATE * 2   // the model takes at most 30 s

    /** 16 kHz mono 16-bit PCM (little-endian) wrapped as a WAV file, as the runtime expects; at most 30 s. */
    fun wav(pcm: ByteArray, rate: Int = SAMPLE_RATE): ByteArray {
        val n = minOf(pcm.size, MAX_AUDIO_BYTES) and 1.inv()
        val out = ByteArray(44 + n)
        fun put(at: Int, s: String) = s.toByteArray(Charsets.US_ASCII).copyInto(out, at)
        fun le32(at: Int, v: Int) { for (i in 0 until 4) out[at + i] = (v ushr (8 * i)).toByte() }
        fun le16(at: Int, v: Int) { out[at] = v.toByte(); out[at + 1] = (v ushr 8).toByte() }
        put(0, "RIFF"); le32(4, 36 + n); put(8, "WAVE"); put(12, "fmt ")
        le32(16, 16); le16(20, 1); le16(22, 1); le32(24, rate); le32(28, rate * 2); le16(32, 2); le16(34, 16)
        put(36, "data"); le32(40, n)
        pcm.copyInto(out, 44, 0, n)
        return out
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")
}
