package app.pakka.core.safety

sealed interface Check {
    data object Ok : Check
    data class Refuse(val reason: Reason) : Check
}

enum class Reason { TEMP_RANGE, MODE_NOT_ALLOWED, OFF_TIME_RANGE, RATE_LIMIT, TOGGLE_BLIND }

object Limits {
    /** AC set temperature, 18..30 (D-08). */
    val TEMP: IntRange = 18..30

    private const val MIN_OFF_AHEAD_MS = 30L * 60_000
    private const val MAX_OFF_AHEAD_MS = 10L * 60 * 60_000

    fun checkTemp(t: Int): Check = if (t in TEMP) Check.Ok else Check.Refuse(Reason.TEMP_RANGE)

    /** The off-time must be 30 minutes to 10 hours ahead (FR-SAFE-3). */
    fun checkOffTime(nowMs: Long, atMs: Long): Check {
        val ahead = atMs - nowMs
        return if (ahead in MIN_OFF_AHEAD_MS..MAX_OFF_AHEAD_MS) Check.Ok else Check.Refuse(Reason.OFF_TIME_RANGE)
    }
}
