package app.pakka.core.trace

import app.pakka.core.audio.BeepKind
import app.pakka.core.nlu.Json
import app.pakka.core.verify.OutcomeLevel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TraceJsonTest {
    private val names = listOf(
        "tap_ts", "path", "backend", "init_ms", "audio_ms", "prefill_tokens", "ttft_ms", "decode_tokens", "llm_ms", "raw_calls",
        "valid", "readback", "confirm", "ir_ms", "verify", "total_ms",
        "tx_start_ms", "tx_end_ms", "beep_delay_ms", "beep_kind", "display", "display_margin", "retries", "thermal", "simulated", "forced_family", "pairing",
        "rate_limited",
    )

    private val full = TapTrace(
        tapTs = 1_766_000_000_000, path = "gemma", backend = "GPU", initMs = 2_100, audioMs = 3_400, prefillTokens = 812, ttftMs = 610,
        decodeTokens = 41, llmMs = 1_350, rawCalls = """[{"name":"set_ac","arguments":{"temp":26}}]""", valid = true,
        readback = "ac 26 haan_ho_to_button", confirm = true, irMs = 140, verify = OutcomeLevel.VERIFIED, totalMs = 7_900,
        txStartMs = listOf(5_200, 5_400), txEndMs = listOf(5_330, 5_530), beepDelayMs = listOf(310), beepKind = BeepKind.SET,
        display = "26", displayMargin = 0.4f, retries = 0, thermalHeadroom = 0.62f, simulated = false, forcedFamily = false,
    )

    @Suppress("UNCHECKED_CAST")
    private fun parse(line: String) = Json.parse(line) as Map<String, Any?>

    @Test fun `one line with exactly the trace field names, in order`() {
        val line = TraceJson.encode(full)
        assertFalse('\n' in line || '\r' in line)
        assertEquals(names, parse(line).keys.toList())
    }

    @Test fun `values come through`() {
        val m = parse(TraceJson.encode(full))
        assertEquals(1_766_000_000_000L, m["tap_ts"])
        assertEquals("gemma", m["path"])
        assertEquals("""[{"name":"set_ac","arguments":{"temp":26}}]""", m["raw_calls"])
        assertEquals(true, m["valid"])
        assertEquals("VERIFIED", m["verify"])
        assertEquals(listOf(5_200L, 5_400L), m["tx_start_ms"])
        assertEquals(listOf(310L), m["beep_delay_ms"])
        assertEquals("SET", m["beep_kind"])
        assertEquals(0.4, (m["display_margin"] as Double), 1e-6)
        assertEquals(0.62, (m["thermal"] as Double), 1e-6)
        assertEquals(false, m["forced_family"])
        assertEquals(false, m["rate_limited"])
        assertEquals(true, parse(TraceJson.encode(full.copy(rateLimited = true)))["rate_limited"])
    }

    @Test fun `quotes, backslashes and line breaks are escaped`() {
        val nasty = "say \"26\"\\\nnext\r\tline\u0001 "
        val line = TraceJson.encode(full.copy(readback = nasty))
        assertFalse('\n' in line || '\r' in line || ' ' in line)
        assertEquals(nasty, parse(line)["readback"])
    }

    @Test fun `unknowns are null, and a grammar tap has no model fields`() {
        val g = TapTrace(tapTs = 5, path = "grammar", backend = null, initMs = null, audioMs = null, prefillTokens = null, ttftMs = null,
            decodeTokens = null, llmMs = null, rawCalls = null, valid = true, readback = "ac_band haan_ho_to_button", confirm = null,
            irMs = null, verify = null, totalMs = 900, displayMargin = Float.NaN)
        val m = parse(TraceJson.encode(g))
        assertEquals(names, m.keys.toList())
        for (k in listOf("backend", "llm_ms", "raw_calls", "confirm", "verify", "beep_kind", "display", "display_margin", "thermal")) {
            assertTrue(m.containsKey(k) && m[k] == null, k)
        }
        assertEquals(emptyList<Any?>(), m["tx_start_ms"])
    }

    @Test fun `no field can carry a transcript`() {
        val keys = parse(TraceJson.encode(full)).keys
        assertTrue(keys.none { "transcript" in it || "text" in it || "audio" == it || "utterance" in it })
    }

    @Test fun `the writer takes lines`() {
        val lines = ArrayList<String>()
        val w = TraceWriter { lines += it }
        w.write(TraceJson.encode(full))
        assertEquals(1, lines.size)
    }
}
