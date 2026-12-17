package app.pakka.trace

import app.pakka.core.trace.TapTrace
import app.pakka.core.trace.TraceJson
import app.pakka.core.verify.OutcomeLevel
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FileTraceWriterTest {
    private fun dir(): File = Files.createTempDirectory("trace").toFile()

    @Test
    fun linesGoToOneJsonLinesFile() {
        val d = dir()
        val w = FileTraceWriter(d)
        w.write("{\"a\":1}")
        w.write("{\"a\":2}")
        assertEquals(listOf("{\"a\":1}", "{\"a\":2}"), File(d, "trace.jsonl").readLines())
    }

    @Test
    fun itRotatesAtTheSizeLimitAndKeepsThreeFiles() {
        val d = dir()
        val w = FileTraceWriter(d, maxBytes = 100)
        val line = "x".repeat(39)   // 40 bytes with the newline
        repeat(12) { w.write(line + (it % 10)) }
        val names = d.list()!!.sorted()
        assertEquals(listOf("trace.1.jsonl", "trace.2.jsonl", "trace.jsonl"), names)
        for (n in names) assertTrue(File(d, n).length() <= 100, "$n is ${File(d, n).length()} bytes")
        // 41-byte lines, 100-byte files: two lines a file, three files, so the newest 6 of 12 lines are kept.
        assertEquals(6, w.files().sumOf { it.readLines().size }, "the oldest lines are gone")
        assertEquals(line + 6, w.files().first().readLines().first(), "oldest first")
        assertEquals(3, w.files().size)
        assertEquals(line + 1, w.files().last().readLines().last(), "the newest line is in the current file")
    }

    @Test
    fun itRemembersTheLastTenLinesNewestFirst() {
        val w = FileTraceWriter(dir())
        repeat(12) { w.write("{\"n\":$it}") }
        val r = w.recent()
        assertEquals(10, r.size)
        assertEquals("{\"n\":11}", r.first())
        assertEquals("{\"n\":2}", r.last())
    }

    @Test
    fun aSummaryReadsTheOverlayFieldsBackFromALine() {
        val line = TraceJson.encode(
            TapTrace(
                tapTs = 1, path = "grammar", backend = null, initMs = null, audioMs = null, prefillTokens = null, ttftMs = null,
                decodeTokens = null, llmMs = null, rawCalls = "set_ac{temp=24}", valid = true, readback = "ac n24 haan_ho_to_button",
                confirm = true, irMs = 51, verify = OutcomeLevel.ACKNOWLEDGED, totalMs = 9_200, beepDelayMs = listOf(300, 310),
                retries = 1, simulated = true,
            ),
        )
        val s = TraceSummary.of(line)
        assertEquals("grammar", s.path)
        assertEquals("ACKNOWLEDGED", s.verify)
        assertEquals(9_200L, s.totalMs)
        assertEquals(51L, s.irMs)
        assertEquals(1, s.retries)
        assertEquals("300,310", s.beepDelays)
        assertEquals("set_ac{temp=24}", s.calls)
        assertTrue(s.simulated)
        assertEquals(null, TraceSummary.of("{\"path\":null}").verify)
    }
}
