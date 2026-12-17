package app.pakka.core.input

/** Ignores a tap that comes within [minGapMs] of the last accepted tap (FR-IN-2: double presses from tremor). */
class TapGate(val minGapMs: Long = 1_500) {
    private var lastAcceptedMs: Long? = null

    /** [nowMs] is a monotonic clock. */
    fun accept(nowMs: Long): Boolean {
        val last = lastAcceptedMs
        if (last != null && nowMs >= last && nowMs - last < minGapMs) return false
        lastAcceptedMs = nowMs
        return true
    }
}
