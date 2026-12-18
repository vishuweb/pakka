package app.pakka.core.pairing

import kotlin.math.abs

/**
 * The order of a timed sweep (FR-PAIR-1, FR-PAIR-2): carriers near 38 kHz first, then the other carrier batches
 * (nearest to 38 kHz first, so a 36.7 kHz batch stays together); inside a batch, highest prior first. Equal priors
 * keep the table's order. Each frame goes in its own transmit, at least [MIN_GAP_MS] after the previous one ended.
 */
object SweepScheduler {
    const val MIN_GAP_MS = 100

    /** Carriers within this of 38 kHz are one batch. */
    private const val BATCH_HZ = 500

    fun order(c: List<Candidate>): List<Candidate> = c.withIndex().sortedWith(
        compareBy<IndexedValue<Candidate>> { batch(it.value.encoder.carrierHz) }
            .thenByDescending { it.value.prior }
            .thenBy { it.index },
    ).map { it.value }

    private fun batch(carrierHz: Int): Int {
        val d = abs(carrierHz - 38_000)
        return if (d <= BATCH_HZ) 0 else d / 100   // other carriers grouped to the nearest 100 Hz
    }
}
