package app.pakka.core.pairing

import app.pakka.core.verify.OutcomeLevel
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PairingSessionTest {
    /** Frame ends for a sweep of [ids], each frame [frameMs] long with a 100 ms gap, starting at 1 s. */
    private fun ends(ids: List<String>, frameMs: Int = 100): Map<String, Long> {
        var t = 1_000L
        return ids.associateWith { t += frameMs; val e = t; t += SweepScheduler.MIN_GAP_MS; e * MS }
    }

    /** Frame ends 700 ms apart, so a beep falls in exactly one candidate's window. */
    private fun apart(ids: List<String>): Map<String, Long> = ids.withIndex().associate { it.value to (1_000L + 700L * it.index) * MS }

    @Test
    fun aFortyCandidateSweepIsOneProbeEachGroupIsOneAndConfirmIsNone() {
        val s = PairingSession(candidates(40))
        val sweep = assertIs<PairingStep.Sweep>(s.next())
        assertEquals(40, sweep.ids.size)
        assertEquals(1, s.probes)
        s.observe(Observation.SweepDone(ends(sweep.ids), emptyList()))   // the AC's beep was missed
        val g1 = assertIs<PairingStep.Group>(s.next())
        assertEquals(2, s.probes)
        val target = g1.ids.first()
        var step: PairingStep = g1
        var groups = 0
        while (step is PairingStep.Group) {
            s.observe(Observation.GroupDone(beeped = target in step.ids))
            groups++
            step = s.next()
            if (step is PairingStep.Group) assertEquals(1 + groups + 1, s.probes)
        }
        val before = s.probes
        assertEquals(1 + groups, before)
        assertIs<PairingStep.ConfirmAlone>(step)
        s.observe(Observation.ConfirmDone(OutcomeLevel.VERIFIED))
        assertIs<PairingStep.Done>(s.next())
        assertEquals(before, s.probes, "confirm-alone is not counted")
    }

    @Test
    fun theBudgetRunningOutWithTheLeaderBelow99IsUnsupported() {
        // Two candidates both hear a beep; the brand prior puts the first near 0.97 but not at 0.99.
        val c = candidatesWithPriors(30.0, 1.0)
        val s = PairingSession(c, budgetBursts = 1)
        val sweep = assertIs<PairingStep.Sweep>(s.next())
        val e = mapOf("0" to 1_000 * MS, "1" to 1_300 * MS)
        s.observe(Observation.SweepDone(e, listOf(1_400 * MS)))   // 400 ms after 0, 100 ms after 1: both in window
        val (_, p) = s.posterior.best()
        assertTrue(p > 0.9 && p < 0.99, "leader at $p")
        assertEquals(PairingStep.Done(PairingResult.Unsupported), s.next())
        assertEquals(listOf("0", "1"), sweep.ids)
    }

    @Test
    fun anAcThatNeverBeepsEndsUnsupportedWithinTheBudget() {
        val s = PairingSession(candidates(9))
        var step = s.next()
        while (step !is PairingStep.Done) {
            when (step) {
                is PairingStep.Sweep -> s.observe(Observation.SweepDone(ends(step.ids), emptyList()))
                is PairingStep.Group -> s.observe(Observation.GroupDone(beeped = false))
                is PairingStep.ConfirmAlone -> error("never confirms a silent AC")
                is PairingStep.Done -> Unit
            }
            step = s.next()
        }
        assertEquals(PairingResult.Unsupported, step.result)
        assertTrue(s.probes <= 15)
        assertTrue(s.posterior.unsupported() >= 0.95)
    }

    @Test
    fun aClearSweepGoesStraightToConfirmAndAVerifiedDisplayPairs() {
        val s = PairingSession(candidates(4))
        val sweep = assertIs<PairingStep.Sweep>(s.next())
        val e = apart(sweep.ids)
        s.observe(Observation.SweepDone(e, listOf(e.getValue("2") + 300 * MS)))
        assertEquals(PairingStep.ConfirmAlone("2"), s.next())
        s.observe(Observation.ConfirmDone(OutcomeLevel.VERIFIED))
        val done = assertIs<PairingStep.Done>(s.next())
        val paired = assertIs<PairingResult.Paired>(done.result)
        assertEquals("2", paired.id)
        assertTrue(paired.p >= 0.99)
    }

    @Test
    fun withADarkDisplayConfirmNeedsTwoAcknowledgedBeeps() {
        val s = PairingSession(candidates(4))
        val e = apart(assertIs<PairingStep.Sweep>(s.next()).ids)
        s.observe(Observation.SweepDone(e, listOf(e.getValue("1") + 250 * MS)))
        assertEquals(PairingStep.ConfirmAlone("1"), s.next())
        s.observe(Observation.ConfirmDone(OutcomeLevel.ACKNOWLEDGED))
        assertEquals(PairingStep.ConfirmAlone("1"), s.next(), "one beep is not enough")
        s.observe(Observation.ConfirmDone(OutcomeLevel.ACKNOWLEDGED))
        assertEquals("1", assertIs<PairingResult.Paired>(assertIs<PairingStep.Done>(s.next()).result).id)
    }

    @Test
    fun aFailedConfirmLowersTheCandidateAndPairingGoesOn() {
        val s = PairingSession(candidates(4))
        val e = apart(assertIs<PairingStep.Sweep>(s.next()).ids)
        s.observe(Observation.SweepDone(e, listOf(e.getValue("1") + 250 * MS)))
        assertEquals(PairingStep.ConfirmAlone("1"), s.next())
        val before = s.posterior.of("1")
        s.observe(Observation.ConfirmDone(OutcomeLevel.FAILED))
        assertTrue(s.posterior.of("1") < before)
        assertIs<PairingStep.Group>(s.next())
    }

    @Test
    fun anAcknowledgedThenFailedConfirmStartsTheCountAgain() {
        val s = PairingSession(candidates(4))
        val e = apart(assertIs<PairingStep.Sweep>(s.next()).ids)
        s.observe(Observation.SweepDone(e, listOf(e.getValue("3") + 250 * MS)))
        s.next()
        s.observe(Observation.ConfirmDone(OutcomeLevel.ACKNOWLEDGED))
        s.next()
        s.observe(Observation.ConfirmDone(OutcomeLevel.FAILED))
        var step = s.next()
        // Whatever comes next, a later single ACKNOWLEDGED must not pair on its own.
        while (step is PairingStep.Group) {
            s.observe(Observation.GroupDone(beeped = "3" in step.ids))
            step = s.next()
        }
        assertEquals(PairingStep.ConfirmAlone("3"), step)
        s.observe(Observation.ConfirmDone(OutcomeLevel.ACKNOWLEDGED))
        assertEquals(PairingStep.ConfirmAlone("3"), s.next())
    }

    @Test
    fun noCandidatesIsUnsupportedAtOnce() {
        val s = PairingSession(emptyList())
        assertEquals(PairingStep.Done(PairingResult.Unsupported), s.next())
        assertEquals(0, s.probes)
    }

    @Test
    fun anObservationThatDoesNotFitTheStepIsRefused() {
        val s = PairingSession(candidates(3))
        assertFailsWith<IllegalStateException> { s.observe(Observation.GroupDone(true)) }
        s.next()
        assertFailsWith<IllegalStateException> { s.observe(Observation.ConfirmDone(OutcomeLevel.VERIFIED)) }
    }

    @Test
    fun askingTwiceRepeatsTheSameStepWithoutCountingAgain() {
        val s = PairingSession(candidates(3))
        assertEquals(s.next(), s.next())
        assertEquals(1, s.probes)
    }

    /**
     * The simulator's world (gt2.py): a random true family among 9, the AC's beep 100–600 ms after its frame
     * (missed 10% of the time), false beeps at 0.014/s during a sweep and 5% per group burst, and a display that
     * changes only for the true family. Seeded, so the counts are fixed.
     */
    @Test
    fun inTheSimulatorsWorldItNeverAcceptsAWrongFamily() {
        val rng = Random(7)
        var wrong = 0
        var paired = 0
        repeat(300) {
            val c = candidates(9)
            val truth = c[rng.nextInt(c.size)].id
            val s = PairingSession(c)
            var step = s.next()
            while (step !is PairingStep.Done) {
                when (step) {
                    is PairingStep.Sweep -> {
                        val e = ends(step.ids)
                        val beeps = ArrayList<Long>()
                        if (rng.nextDouble() >= 0.10) beeps += e.getValue(truth) + (100 + rng.nextInt(501)) * MS
                        val spanMs = (e.values.max() / MS) + 1_000
                        repeat(spanMs.toInt() / 10) { if (rng.nextDouble() < 0.014 / 100) beeps += rng.nextLong(spanMs) * MS }
                        s.observe(Observation.SweepDone(e, beeps))
                    }
                    is PairingStep.Group -> {
                        val beeped = if (truth in step.ids) rng.nextDouble() >= 0.10 else rng.nextDouble() < 0.05
                        s.observe(Observation.GroupDone(beeped))
                    }
                    is PairingStep.ConfirmAlone ->
                        s.observe(Observation.ConfirmDone(if (step.id == truth) OutcomeLevel.VERIFIED else OutcomeLevel.FAILED))
                    is PairingStep.Done -> Unit
                }
                step = s.next()
            }
            val r = step.result
            if (r is PairingResult.Paired) {
                paired++
                if (r.id != truth) wrong++
            }
        }
        assertEquals(0, wrong)
        assertTrue(paired >= 290, "paired $paired of 300")
    }
}
