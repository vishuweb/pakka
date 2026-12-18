package app.pakka.eval

import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs

/**
 * A18 Step 2a: the IR reach on the TV at a set distance. Each try: the room's sound level for [beforeMs], the TV's power
 * toggle, [settleMs] for the TV to come on or go off, then the level for [afterMs]. The TV responded if the level moved
 * by [thresholdDb] or more (it must be playing something with sound). Toggles alternate on and off.
 */
class TvReach(
    private val send: suspend () -> Boolean,
    private val level: suspend (Long) -> Double,
    private val beforeMs: Long = 1_000,
    private val settleMs: Long = 6_000,
    private val afterMs: Long = 2_000,
    private val thresholdDb: Double = 6.0,
) {
    data class Try(val i: Int, val sent: Boolean, val beforeDb: Double, val afterDb: Double, val responded: Boolean)

    suspend fun run(n: Int = 20, progress: (Int) -> Unit = {}): List<Try> = (1..n).map { i ->
        val before = level(beforeMs)
        val sent = send()
        delay(settleMs)
        val after = level(afterMs)
        progress(i)
        Try(i, sent, before, after, sent && abs(after - before) >= thresholdDb)
    }

    companion object {
        fun summary(tries: List<Try>, distance: String): String =
            "$distance: ${tries.count { it.responded }}/${tries.size} responded" + (tries.count { !it.sent }.takeIf { it > 0 }?.let { " ($it not sent)" } ?: "") +
                "; levels " + tries.joinToString(" ") { String.format(Locale.ROOT, "%.0f→%.0f", it.beforeDb, it.afterDb) }
    }
}

/** A18 Step 2b: false beeps in a quiet room, no AC commands: the detector on the mic for [windowMs] windows. */
class QuietRoom(private val listen: suspend (Long) -> Int, private val windowMs: Long = 20_000) {
    data class Result(val windows: Int, val beeps: Int, val minutes: Double) {
        val perMinute: Double get() = if (minutes == 0.0) 0.0 else beeps / minutes
        override fun toString() = String.format(Locale.ROOT, "quiet room: %d false beeps in %.1f min (%.2f per minute)", beeps, minutes, perMinute)
    }

    suspend fun run(minutes: Int): Result {
        val windows = ((minutes * 60_000L + windowMs - 1) / windowMs).toInt()
        var beeps = 0
        repeat(windows) { beeps += listen(windowMs) }
        return Result(windows, beeps, windows * windowMs / 60_000.0)
    }
}

/**
 * A18 Step 2c: the session's counts from the trace (simulated lines left out). Each AC send has 1 + retries verify
 * windows; a line the display VERIFIED had a change the AC made, so no beep there is a missed beep.
 */
data class SessionCounts(val windows: Int, val beepsFound: Int, val displayVerified: Int, val verifiedWithoutBeep: Int, val placements: List<String>) {
    fun summary(): String = "beeps found $beepsFound in $windows verify windows; display VERIFIED $displayVerified, of which " +
        "$verifiedWithoutBeep with no beep heard (missed); placement checks: " + placements.ifEmpty { listOf("none") }.joinToString(", ")

    companion object {
        private val AC_PATHS = setOf("grammar", "model", "typed", "offtime")

        fun of(lines: List<String>): SessionCounts {
            var windows = 0
            var found = 0
            var verified = 0
            var missed = 0
            val placements = ArrayList<String>()
            for (l in lines) {
                if (!l.trimStart().startsWith("{") || "\"simulated\":true" in l) continue
                val path = str(l, "path")
                if (path == "placement") str(l, "pairing")?.let { placements += it }
                if (path !in AC_PATHS || nums(l, "tx_start_ms").isEmpty()) continue
                val w = 1 + (num(l, "retries") ?: 0)
                val beeps = nums(l, "beep_delay_ms").size
                windows += w
                found += minOf(w, beeps)
                if (str(l, "verify") == "VERIFIED") {
                    verified++
                    if (beeps == 0) missed++
                }
            }
            return SessionCounts(windows, found, verified, missed, placements)
        }

        private fun str(l: String, k: String) = Regex("\"$k\":\"([^\"]*)\"").find(l)?.groupValues?.get(1)
        private fun num(l: String, k: String) = Regex("\"$k\":(-?\\d+)").find(l)?.groupValues?.get(1)?.toInt()
        private fun nums(l: String, k: String) = Regex("\"$k\":\\[([^]]*)]").find(l)?.groupValues?.get(1)
            ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
    }
}
