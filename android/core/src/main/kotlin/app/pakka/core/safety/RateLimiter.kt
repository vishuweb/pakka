package app.pakka.core.safety

/** Sliding window: at most [max] commands in any [windowMs] (FR-SAFE-4). A refused command uses no slot. */
class RateLimiter(val max: Int = 6, val windowMs: Long = 60_000) {
    private val accepted = ArrayDeque<Long>()

    fun tryAcquire(nowMs: Long): Boolean {
        while (accepted.isNotEmpty() && nowMs - accepted.first() >= windowMs) accepted.removeFirst()
        if (accepted.size >= max) return false
        accepted.addLast(nowMs)
        return true
    }
}
