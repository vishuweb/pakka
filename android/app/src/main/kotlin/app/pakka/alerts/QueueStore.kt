package app.pakka.alerts

import app.pakka.core.alerts.FaultType
import app.pakka.core.alerts.PendingAlert
import java.io.File
import java.io.IOException

/**
 * The alert queue on disk (FR-ALERT-3: alerts wait offline and survive a restart): one JSON line per pending alert,
 * written to a temporary file and renamed. Holds only the type, the key, the night flag, when it is due and the
 * failed attempts. A line that can't be read is skipped.
 */
class QueueStore(private val file: File) {
    @Synchronized
    fun save(items: List<PendingAlert>) {
        val text = items.joinToString("") { a ->
            """{"type":"${a.type.name}","key":"${a.key.filter { it.isLetterOrDigit() || it in "_-" }}","night":${a.night},"due":${a.dueMs},"attempt":${a.attempt}}""" + "\n"
        }
        try {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        } catch (e: IOException) {
            // The queue in memory still holds them; the next save tries again.
        }
    }

    @Synchronized
    fun load(): List<PendingAlert> {
        if (!file.exists()) return emptyList()
        return try {
            file.readLines().mapNotNull { parse(it) }
        } catch (e: IOException) {
            emptyList()
        }
    }

    private fun parse(line: String): PendingAlert? {
        val m = LINE.matchEntire(line.trim()) ?: return null
        val type = FaultType.entries.firstOrNull { it.name == m.groupValues[1] } ?: return null
        return PendingAlert(
            type, m.groupValues[2], night = m.groupValues[3] == "true",
            dueMs = m.groupValues[4].toLongOrNull() ?: return null, attempt = m.groupValues[5].toIntOrNull() ?: return null,
        )
    }

    private companion object {
        val LINE = Regex("""\{"type":"([A-Z_]+)","key":"([A-Za-z0-9_-]+)","night":(true|false),"due":(-?\d+),"attempt":(\d+)\}""")
    }
}
