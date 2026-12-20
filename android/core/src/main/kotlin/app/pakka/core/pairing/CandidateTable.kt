package app.pakka.core.pairing

import app.pakka.core.ir.AcEncoder
import app.pakka.core.ir.Encoders

/** One AC code family that pairing may try (FR-PAIR-1). [prior] is its share before any probe; all sum to 1. */
data class Candidate(val id: String, val encoder: AcEncoder, val frameMs: Int, val prior: Double)

/**
 * Measured beep rates (FR-PAIR-3): [miss] is the chance the AC's beep isn't detected (b), [falsePerSec] is the rate of
 * false beeps during a sweep (λ), and [groupFalse] is the chance a group burst hears a beep that isn't the AC's (a).
 */
data class BeepRates(val miss: Double = 0.10, val falsePerSec: Double = 0.014, val groupFalse: Double = 0.05)

/**
 * Where a candidate's beep may start after its frame ends: [fromMs, toMs] ms, widened by [slackMs] each side. The
 * low end is 50 ms before the transmit call returns (VerifyWindow.EARLY_MS): a real LG beeps within 50 ms of it.
 */
data class Window(val fromMs: Int = -10, val toMs: Int = 600, val slackMs: Int = 40)

object CandidateTable {
    /** How much more likely a family of the brand the child picked is, before any probe. */
    const val BRAND_WEIGHT = 4.0

    /**
     * The families to try, with priors: equal, except families whose id starts with the brand ([brandHint], any case,
     * letters and digits only) weigh [BRAND_WEIGHT]. Toggle families are dropped: they are never swept or sent blind.
     * The caller passes encoders already filtered by the phone's pattern cap ([Encoders.sweepable]).
     */
    fun build(encoders: List<AcEncoder>, brandHint: String?): List<Candidate> {
        val brand = brandHint?.uppercase()?.filter { it.isLetterOrDigit() }?.takeIf { it.isNotEmpty() }
        val usable = encoders.filter { !it.isToggle && it.id !in Encoders.toggleOnly }
        val weights = usable.map { e -> if (brand != null && e.id.filter { it.isLetterOrDigit() }.startsWith(brand)) BRAND_WEIGHT else 1.0 }
        val total = weights.sum()
        return usable.mapIndexed { i, e -> Candidate(e.id, e, e.frameMs, weights[i] / total) }
    }
}
