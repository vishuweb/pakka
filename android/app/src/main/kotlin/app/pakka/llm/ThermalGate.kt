package app.pakka.llm

/** NFR-7: thermal headroom read at most every [everyMs]; above [limit] the dock uses the grammar only and no camera. */
class ThermalGate(
    private val read: () -> Float?,
    private val clock: () -> Long,
    private val everyMs: Long = 10_000,
    private val limit: Float = 0.85f,
) {
    private var at = Long.MIN_VALUE
    private var last: Float? = null

    @Synchronized
    fun headroom(): Float? {
        val now = clock()
        if (at == Long.MIN_VALUE || now - at >= everyMs) {
            last = runCatching { read() }.getOrNull()
            at = now
        }
        return last?.takeIf { !it.isNaN() }
    }

    fun hot(): Boolean = (headroom() ?: return false) > limit
}
