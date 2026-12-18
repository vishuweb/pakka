package app.pakka.core.pairing

import app.pakka.core.ir.AcEncoder
import app.pakka.core.ir.IrPattern
import app.pakka.core.model.AcField
import app.pakka.core.model.AcState

/** A stand-in AC family for pairing tests: only its id, frame length, carrier and toggle flag matter. */
internal class FakeAc(
    override val id: String,
    override val frameMs: Int = 100,
    override val carrierHz: Int = 38_000,
    override val isToggle: Boolean = false,
) : AcEncoder {
    override val supports: Set<AcField> = setOf(AcField.POWER, AcField.TEMP)
    override val discreteOff: IrPattern? = null
    override fun encode(state: AcState): IrPattern = IrPattern(carrierHz, intArrayOf(frameMs * 1_000))
}

internal fun candidates(n: Int, frameMs: Int = 100): List<Candidate> =
    CandidateTable.build((0 until n).map { FakeAc("$it", frameMs) }, null)

internal fun candidatesWithPriors(vararg weights: Double, frameMs: Int = 100): List<Candidate> {
    val total = weights.sum()
    return weights.mapIndexed { i, w -> Candidate("$i", FakeAc("$i", frameMs), frameMs, w / total) }
}

internal const val MS = 1_000_000L
