package app.pakka.core.input

/**
 * Ignores a tap that comes within [minGapMs] of the last accepted tap (FR-IN-2: double presses from tremor). A yes
 * also needs [minGapMs] since the last tap of any kind, even one this gate ignored (D2), so a burst of presses never
 * becomes a yes.
 */
class TapGate(val minGapMs: Long = 1_500) {
    private var lastAcceptedMs: Long? = null
    private var lastSeenMs: Long? = null

    /** [nowMs] is a monotonic clock. [yes]: this tap would mean yes (TapMeaning). */
    fun accept(nowMs: Long, yes: Boolean = false): Boolean {
        val seen = lastSeenMs
        lastSeenMs = nowMs
        val last = lastAcceptedMs
        if (last != null && within(last, nowMs)) return false
        if (yes && seen != null && within(seen, nowMs)) return false
        lastAcceptedMs = nowMs
        return true
    }

    private fun within(beforeMs: Long, nowMs: Long) = nowMs >= beforeMs && nowMs - beforeMs < minGapMs
}
