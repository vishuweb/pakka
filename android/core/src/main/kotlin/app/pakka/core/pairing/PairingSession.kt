package app.pakka.core.pairing

import app.pakka.core.verify.OutcomeLevel

sealed interface PairingResult {
    data class Paired(val id: String, val p: Double) : PairingResult
    data object Unsupported : PairingResult
    data class Aborted(val reason: String) : PairingResult
}

/** What the phone should send next. */
sealed interface PairingStep {
    /** Each candidate's comfort frame in its own transmit, in this order, ≥ 100 ms apart (FR-PAIR-2). */
    data class Sweep(val ids: List<String>) : PairingStep

    /** One burst of these candidates' frames (FR-PAIR-5). */
    data class Group(val ids: Set<String>) : PairingStep

    /** The winner alone with a one-degree change (FR-PAIR-6). */
    data class ConfirmAlone(val id: String) : PairingStep

    data class Done(val result: PairingResult) : PairingStep
}

/** What the phone saw after a step. */
sealed interface Observation {
    /** Frame end times per candidate and every beep onset heard across the sweep, monotonic ns. */
    data class SweepDone(val endsNs: Map<String, Long>, val beepsNs: List<Long>) : Observation

    data class GroupDone(val beeped: Boolean) : Observation

    /** VERIFIED (the display changed), ACKNOWLEDGED (a beep at the expected time), or FAILED / SENT (nothing). */
    data class ConfirmDone(val level: OutcomeLevel) : Observation
}

/**
 * Receiver-less pairing (FR-PAIR-2 to -6). One timed sweep, then greedy group bursts, until a candidate reaches
 * [accept] (then confirm alone) or UNSUPPORTED reaches [reject]. **Probes (D-20):** the sweep is one however many
 * candidates it sends, each group burst is one, confirm-alone is none; when [budgetBursts] probes are spent without
 * either level, the result is UNSUPPORTED, and a candidate is never accepted below [accept].
 *
 * Confirm-alone pairs on one VERIFIED, or on two ACKNOWLEDGED in a row (a dark display, FR-PAIR-6). Each confirm
 * send is evidence: an ACKNOWLEDGED one counts as a beeping one-member group, a FAILED or SENT one as a silent one,
 * which lowers the candidate and lets pairing go on with groups.
 */
class PairingSession(
    candidates: List<Candidate>,
    val budgetBursts: Int = 15,
    val accept: Double = 0.99,
    val reject: Double = 0.95,
    private val rates: BeepRates = BeepRates(),
    private val window: Window = Window(),
    pUnsupported: Double = 0.1,
    private val groupBudgetMs: Int = GROUP_BUDGET_MS,
) {
    private val table = candidates
    private val frameMs = candidates.associate { it.id to it.frameMs }

    val posterior = Posterior(candidates, pUnsupported)

    /** Probes sent so far (the sweep and group bursts). */
    var probes = 0
        private set

    private var swept = false
    private var pending: PairingStep? = null
    private var result: PairingResult? = null
    private var acksFor: String? = null
    private var acks = 0

    /** The next step. Asking again before [observe] gives the same step and counts nothing. */
    fun next(): PairingStep {
        result?.let { return PairingStep.Done(it) }
        pending?.let { return it }
        val step = decide()
        when (step) {
            is PairingStep.Sweep, is PairingStep.Group -> probes++
            is PairingStep.Done -> result = step.result
            is PairingStep.ConfirmAlone -> Unit
        }
        if (step !is PairingStep.Done) pending = step
        return step
    }

    fun observe(o: Observation) {
        val step = pending ?: throw IllegalStateException("no step is waiting for $o")
        when {
            step is PairingStep.Sweep && o is Observation.SweepDone -> {
                posterior.updateFromSweep(o.endsNs, o.beepsNs, rates, window)
                swept = true
            }
            step is PairingStep.Group && o is Observation.GroupDone -> posterior.updateFromGroup(step.ids, o.beeped, rates)
            step is PairingStep.ConfirmAlone && o is Observation.ConfirmDone -> confirmed(step.id, o.level)
            else -> throw IllegalStateException("$o does not answer $step")
        }
        pending = null
    }

    private fun confirmed(id: String, level: OutcomeLevel) {
        if (acksFor != id) {
            acksFor = id
            acks = 0
        }
        when (level) {
            OutcomeLevel.VERIFIED -> result = PairingResult.Paired(id, posterior.of(id))
            OutcomeLevel.ACKNOWLEDGED -> {
                posterior.updateFromGroup(setOf(id), beeped = true, rates)
                if (++acks >= 2) result = PairingResult.Paired(id, posterior.of(id))
            }
            OutcomeLevel.SENT, OutcomeLevel.FAILED -> {
                acks = 0
                posterior.updateFromGroup(setOf(id), beeped = false, rates)
            }
        }
    }

    private fun decide(): PairingStep {
        if (table.isEmpty()) return PairingStep.Done(PairingResult.Unsupported)
        if (!swept) return PairingStep.Sweep(SweepScheduler.order(table).map { it.id })
        val (best, p) = posterior.best()
        if (p >= accept) return PairingStep.ConfirmAlone(best)
        if (posterior.unsupported() >= reject || probes >= budgetBursts) return PairingStep.Done(PairingResult.Unsupported)
        val group = GroupPicker.pick(posterior, frameMs, groupBudgetMs, rates).ifEmpty { setOf(best) }
        return PairingStep.Group(group)
    }

    companion object {
        /** The longest a group burst may take, frames and gaps (FR-PAIR-5). The pairing screen's time estimate uses it too. */
        const val GROUP_BUDGET_MS = 2_000
    }
}
