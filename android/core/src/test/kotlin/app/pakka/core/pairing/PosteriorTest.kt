package app.pakka.core.pairing

import app.pakka.core.ir.Encoders
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PosteriorTest {
    private val ends = mapOf("0" to 1_000 * MS, "1" to 1_300 * MS, "2" to 1_600 * MS)

    private fun sum(p: Posterior) = p.snapshot().values.sum() + p.unsupported()

    @Test
    fun anEmptyBeepListLowersEveryCandidateAndRaisesUnsupported() {
        val p = Posterior(candidates(3))
        val before = p.snapshot()
        val u = p.unsupported()
        p.updateFromSweep(ends, emptyList())
        p.ids.forEach { assertTrue(p.of(it) < before.getValue(it)) }
        assertTrue(p.unsupported() > u)
    }

    @Test
    fun aFalseBeepInOneWindowAndATrueBeepInAnotherNeverDoubleCount() {
        val twice = Posterior(candidates(3))
        twice.updateFromSweep(ends, listOf(1_200 * MS, 1_250 * MS, 1_900 * MS))   // two in 0's window, one in 1's and 2's
        val once = Posterior(candidates(3))
        once.updateFromSweep(ends, listOf(1_200 * MS, 1_550 * MS, 1_900 * MS))   // one each
        assertEquals(once.of("0"), twice.of("0"), 1e-12)
        assertEquals(1.0, sum(twice), 1e-12)
    }

    @Test
    fun manyBeepsDoNotUnderflow() {
        val p = Posterior(candidates(3))
        p.updateFromSweep(ends, (0 until 300).map { (it * 10L) * MS })
        assertEquals(1.0, sum(p), 1e-9)
        assertTrue(p.snapshot().values.all { it.isFinite() })
    }

    @Test
    fun theWindowIsMinusTenToSixHundredMsWithFortyMsSlack() {
        val w = Window()
        val e = mapOf("a" to 0L)
        assertTrue(SweepScorer.score(e, listOf(-50 * MS), w).getValue("a"))
        assertTrue(SweepScorer.score(e, listOf(15 * MS), w).getValue("a"), "a real LG beeps within 50 ms")
        assertTrue(SweepScorer.score(e, listOf(640 * MS), w).getValue("a"))
        assertFalse(SweepScorer.score(e, listOf(-50 * MS - 1), w).getValue("a"))
        assertFalse(SweepScorer.score(e, listOf(640 * MS + 1), w).getValue("a"))
        assertFalse(SweepScorer.score(e, emptyList(), w).getValue("a"))
    }

    @Test
    fun aGroupThatBeepedMultipliesMembersByNinetyPercentAndTheRestByFive() {
        val p = Posterior(candidates(3))
        val r0 = p.of("0") / p.of("1")
        val ru = p.unsupported() / p.of("1")
        p.updateFromGroup(setOf("0"), beeped = true)
        assertEquals(r0 * 0.90 / 0.05, p.of("0") / p.of("1"), 1e-9)
        assertEquals(ru, p.unsupported() / p.of("1"), 1e-9)
    }

    @Test
    fun theSweepGoesNear38kHzFirstThenByPrior() {
        val c = CandidateTable.build(
            listOf(FakeAc("P36", carrierHz = 36_700), FakeAc("A"), FakeAc("B"), FakeAc("BRANDX"), FakeAc("D36", carrierHz = 36_700)),
            brandHint = "brand-x",
        )
        assertEquals(listOf("BRANDX", "A", "B", "P36", "D36"), SweepScheduler.order(c).map { it.id })
    }

    @Test
    fun theBrandHintWeighsFourTimesAndPriorsSumToOne() {
        val c = CandidateTable.build(listOf(FakeAc("LG"), FakeAc("LG2"), FakeAc("VOLTAS")), brandHint = "lg")
        assertEquals(1.0, c.sumOf { it.prior }, 1e-12)
        assertEquals(4.0, c[0].prior / c[2].prior, 1e-12)
        assertEquals(4.0, c[1].prior / c[2].prior, 1e-12)
    }

    @Test
    fun togglesNeverAppearInTheTable() {
        val c = CandidateTable.build(listOf(FakeAc("A"), FakeAc("T", isToggle = true), FakeAc("WHIRLPOOL")), null)
        assertEquals(listOf("A"), c.map { it.id })
        assertTrue(CandidateTable.build(Encoders.all, null).none { it.encoder.isToggle || it.id in Encoders.toggleOnly })
    }

    /** Cases worked with the simulator's `choose` (gt.py): six frames of 60, 460, 200, 95, 550 and 70 ms. */
    @Test
    fun theGroupPickerMatchesTheSimulator() {
        val frames = listOf(60, 460, 200, 95, 550, 70)
        fun pickFor(vararg probs: Double): Set<String> {
            val p = Posterior(candidatesWithPriors(*probs.copyOf(6)), pUnsupported = probs[6])
            return GroupPicker.pick(p, frames.withIndex().associate { "${it.index}" to it.value })
        }
        assertEquals(setOf("0", "1"), pickFor(0.30, 0.25, 0.15, 0.10, 0.08, 0.02, 0.10))
        assertEquals(setOf("0", "1", "3", "4", "5"), pickFor(0.05, 0.06, 0.04, 0.05, 0.05, 0.05, 0.70))
        assertEquals(setOf("0"), pickFor(0.6, 0.3, 0.02, 0.02, 0.02, 0.02, 0.02))
    }

    @Test
    fun aGroupNeverExceedsItsTwoSecondBudget() {
        val c = candidates(30, frameMs = 300)
        val g = GroupPicker.pick(Posterior(c), c.associate { it.id to it.frameMs })
        assertTrue(g.size * (300 + 100) <= 2_000)
        assertTrue(g.isNotEmpty())
    }
}
