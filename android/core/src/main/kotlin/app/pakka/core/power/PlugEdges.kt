package app.pakka.core.power

/**
 * FR-PWR-1: the charger state from two sources (the power broadcasts and a BATTERY_CHANGED poll as a backstop) turned
 * into one [RestoreEvent.Lost] or [RestoreEvent.Back] per change. Starting on battery counts as a cut from that moment:
 * how long it had lasted is unknown, so it can only be longer than measured.
 */
class PlugEdges {
    private var plugged: Boolean? = null

    fun sample(plugged: Boolean, atMs: Long): RestoreEvent? {
        val was = this.plugged
        this.plugged = plugged
        return when {
            was == plugged -> null
            plugged -> if (was == null) null else RestoreEvent.Back(atMs)
            else -> RestoreEvent.Lost(atMs)
        }
    }
}

/**
 * FR-PWR-6: the setup drill. The child switches the AC's board off for about a minute and on again; power-cut recovery
 * is turned on only if the dock saw that cut (longer than [blipMs]), proving the dock's charger and the AC share the
 * supply. No cut within [timeoutMs] fails (an inverter, or a charger on another board); while the power is off there
 * is no time limit. A result, once reached, stays.
 */
class DrillCheck(val startedAt: Long, val timeoutMs: Long = 180_000, val blipMs: Long = 10_000) {
    enum class Result { WAITING, CUT_SEEN, PASSED, FAILED }

    var result = Result.WAITING
        private set
    private var lostAt: Long? = null

    /** When the timeout is due, or null when it can't fire (power off, or done). */
    fun nextAt(): Long? = if (result == Result.WAITING) startedAt + timeoutMs else null

    fun on(e: RestoreEvent): Result {
        if (result == Result.PASSED || result == Result.FAILED) return result
        when (e) {
            is RestoreEvent.Lost -> if (e.atMs >= startedAt) {
                lostAt = e.atMs
                result = Result.CUT_SEEN
            }
            is RestoreEvent.Back -> lostAt?.let { lost ->
                lostAt = null
                result = if (e.atMs - lost > blipMs) Result.PASSED else Result.WAITING
            }
            is RestoreEvent.Tick -> if (result == Result.WAITING && e.atMs >= startedAt + timeoutMs) result = Result.FAILED
            is RestoreEvent.Beep, is RestoreEvent.Tap -> Unit
        }
        return result
    }
}
