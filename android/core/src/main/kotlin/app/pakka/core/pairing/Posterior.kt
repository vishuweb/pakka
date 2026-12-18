package app.pakka.core.pairing

/**
 * One probability per candidate plus UNSUPPORTED (FR-PAIR-3), updated by Bayes' rule with the likelihoods of the
 * pairing simulator (`gt2.py`, plan 4 Task A2). Starts from the candidates' priors scaled to 1 − [pUnsupported].
 */
class Posterior(candidates: List<Candidate>, pUnsupported: Double = 0.1) {
    val ids: List<String> = candidates.map { it.id }
    private val index = ids.withIndex().associate { it.value to it.index }
    private val p = DoubleArray(ids.size + 1)

    init {
        require(index.size == ids.size) { "candidate ids must be unique" }
        require(pUnsupported in 0.0..1.0) { "pUnsupported must be 0..1" }
        val total = candidates.sumOf { it.prior }
        for (i in candidates.indices) p[i] = if (total > 0) candidates[i].prior / total * (1 - pUnsupported) else 0.0
        p[ids.size] = pUnsupported
    }

    fun of(id: String): Double = p[requireNotNull(index[id]) { "unknown candidate $id" }]

    fun unsupported(): Double = p[ids.size]

    /** The most likely candidate and its probability; on a tie, the first in table order. */
    fun best(): Pair<String, Double> {
        require(ids.isNotEmpty()) { "no candidates" }
        var b = 0
        for (i in 1 until ids.size) if (p[i] > p[b]) b = i
        return ids[b] to p[b]
    }

    /** Every candidate's probability, in table order. */
    fun snapshot(): Map<String, Double> = ids.withIndex().associate { it.value to p[it.index] }

    /**
     * A timed sweep: [ends] per candidate, [beeps] all onsets heard, both monotonic ns. With B beeps, x = λ·1e-3 per ms
     * and W = toMs − fromMs: a candidate with a beep in its window scores (1−b)/W·x^(B−1) + b·x^B, one without scores
     * b·x^B, UNSUPPORTED scores x^B (with no beeps: b and 1). The common factor x^(B−1) is divided out before
     * multiplying, which leaves the normalised result unchanged and keeps a long beep list from underflowing to 0.
     */
    fun updateFromSweep(ends: Map<String, Long>, beeps: List<Long>, rates: BeepRates = BeepRates(), w: Window = Window()) {
        val b = rates.miss
        if (beeps.isEmpty()) {
            for (i in ids.indices) p[i] *= b
        } else {
            val x = rates.falsePerSec * 1e-3
            val width = (w.toMs - w.fromMs).toDouble()
            val hit = SweepScorer.score(ends, beeps, w)
            for (i in ids.indices) {
                val h = if (hit[ids[i]] == true) 1.0 else 0.0
                p[i] *= (1 - b) * h * (1 / width) + b * x
            }
            p[ids.size] *= x
        }
        normalise()
    }

    /** A group burst: one that beeped multiplies members by 1 − b and the rest by a; a silent one, by b and 1 − a. */
    fun updateFromGroup(group: Set<String>, beeped: Boolean, rates: BeepRates = BeepRates()) {
        val a = rates.groupFalse
        val b = rates.miss
        for (i in 0..ids.size) {
            val pb = if (i < ids.size && ids[i] in group) 1 - b else a
            p[i] *= if (beeped) pb else 1 - pb
        }
        normalise()
    }

    private fun normalise() {
        val z = p.sum()
        check(z > 0 && z.isFinite()) { "posterior collapsed" }
        for (i in p.indices) p[i] /= z
    }
}
