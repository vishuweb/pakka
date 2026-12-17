package app.pakka.trace

import app.pakka.core.trace.TraceWriter
import java.io.File

/**
 * FR-TRACE-1: trace lines as JSON lines in [dir] (the app's external files, "trace"), rotated at [maxBytes] with
 * [keep] files in all: `trace.jsonl` (newest), `trace.1.jsonl`, `trace.2.jsonl`. No audio, frames or transcripts are
 * ever written (the runner's trace has the intent path and outcome only). The last ten lines are kept in memory for
 * the debug overlay.
 */
class FileTraceWriter(
    private val dir: File,
    private val maxBytes: Long = 5L * 1024 * 1024,
    private val keep: Int = 3,
) : TraceWriter {
    private val recent = ArrayDeque<String>()

    @Synchronized
    override fun write(line: String) {
        recent.addFirst(line)
        while (recent.size > RECENT) recent.removeLast()
        try {
            dir.mkdirs()
            val bytes = (line + "\n").toByteArray()
            val current = file(0)
            if (current.exists() && current.length() + bytes.size > maxBytes) rotate()
            file(0).appendBytes(bytes)
        } catch (e: java.io.IOException) {
            // A full or missing disk must never stop an action; the line stays in memory.
        }
    }

    /** Newest first. */
    @Synchronized
    fun recent(): List<String> = recent.toList()

    /** The files on disk, oldest first, for export. */
    @Synchronized
    fun files(): List<File> = (keep - 1 downTo 0).map { file(it) }.filter { it.exists() }

    private fun rotate() {
        file(keep - 1).delete()
        for (i in keep - 2 downTo 0) {
            val f = file(i)
            if (f.exists()) f.renameTo(file(i + 1))
        }
    }

    private fun file(i: Int) = File(dir, if (i == 0) "trace.jsonl" else "trace.$i.jsonl")

    private companion object {
        const val RECENT = 10
    }
}

/** What the debug overlay shows of one trace line (FR-UI-3). */
data class TraceSummary(
    val path: String?, val verify: String?, val totalMs: Long?, val irMs: Long?, val retries: Int?,
    val beepDelays: String, val calls: String?, val readback: String?, val simulated: Boolean,
) {
    companion object {
        fun of(line: String): TraceSummary = TraceSummary(
            path = str(line, "path"),
            verify = str(line, "verify"),
            totalMs = num(line, "total_ms")?.toLong(),
            irMs = num(line, "ir_ms")?.toLong(),
            retries = num(line, "retries")?.toInt(),
            beepDelays = Regex("\"beep_delay_ms\":\\[([^]]*)]").find(line)?.groupValues?.get(1) ?: "",
            calls = str(line, "raw_calls"),
            readback = str(line, "readback"),
            simulated = Regex("\"simulated\":true").containsMatchIn(line),
        )

        private fun str(line: String, k: String): String? =
            Regex("\"$k\":\"((?:[^\"\\\\]|\\\\.)*)\"").find(line)?.groupValues?.get(1)?.replace("\\\"", "\"")?.replace("\\\\", "\\")

        private fun num(line: String, k: String): Double? = Regex("\"$k\":(-?[0-9.]+)").find(line)?.groupValues?.get(1)?.toDoubleOrNull()
    }
}
