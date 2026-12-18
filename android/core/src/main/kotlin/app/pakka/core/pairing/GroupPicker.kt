package app.pakka.core.pairing

import kotlin.math.ln

/**
 * The group-test fallback (FR-PAIR-5), as the simulator's `choose`: walk the candidates by probability, add each one
 * whose frame plus a [gapMs] gap still fits in [budgetMs], and keep the prefix whose yes/no answer tells the most
 * (mutual information between "the AC is in the group" and "a beep was heard", with the group's false and missed
 * beep rates). Members are sent in one burst, each in its own transmit.
 */
object GroupPicker {
    fun pick(
        post: Posterior,
        frameMs: Map<String, Int>,
        budgetMs: Int = 2_000,
        rates: BeepRates = BeepRates(),
        gapMs: Int = SweepScheduler.MIN_GAP_MS,
    ): Set<String> {
        val probs = post.snapshot()
        val order = post.ids.withIndex().sortedWith(
            compareByDescending<IndexedValue<String>> { probs.getValue(it.value) }.thenBy { it.index },
        ).map { it.value }
        var best: List<String> = emptyList()
        var bestV = -1.0
        val s = ArrayList<String>()
        var t = 0
        var mass = 0.0
        for (id in order) {
            val slot = requireNotNull(frameMs[id]) { "no frame length for $id" } + gapMs
            if (t + slot > budgetMs) continue
            s += id
            t += slot
            mass += probs.getValue(id)
            val v = mutualInfo(mass, rates.groupFalse, rates.miss)
            if (v > bestV) {
                bestV = v
                best = ArrayList(s)
            }
        }
        return best.toSet()
    }

    internal fun mutualInfo(p: Double, a: Double, b: Double): Double {
        val q = a + (1 - a - b) * p
        return h(q) - (p * h(1 - b) + (1 - p) * h(a))
    }

    private fun h(x: Double): Double = if (x <= 0 || x >= 1) 0.0 else (-x * ln(x) - (1 - x) * ln(1 - x)) / LN2

    private val LN2 = ln(2.0)
}
