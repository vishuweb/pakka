package app.pakka.core.alerts

/** FR-ALERT-3: wait after the n-th failed delivery: 30 s, 2 min, 10 min, 30 min, then hourly. */
object Backoff {
    private val STEPS = longArrayOf(30_000, 120_000, 600_000, 1_800_000)
    private const val HOURLY = 3_600_000L

    fun delayMs(failures: Int): Long {
        require(failures >= 1) { "failures counts from 1" }
        return if (failures <= STEPS.size) STEPS[failures - 1] else HOURLY
    }
}
