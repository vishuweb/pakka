package app.pakka.core.pairing

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Posteriors from the pairing simulator's own formulas (`gt2.py`: sweep likelihoods; `gt.py`: group update), run on
 * four small cases. `sim/golden/posterior_cases.json` (plan 4 Task A4) isn't written yet; when it lands, its cases
 * join these. Four candidates, priors as given, UNSUPPORTED starts at 0.1; frames end at 1000, 1300, 1600, 1900 ms.
 * Case 1 by hand: candidate 0 has the only beep in its window, 0.225 × (0.9/500 + 0.1 × 1.4e-5) against 0.225 × 0.1 ×
 * 1.4e-5 for the others and 0.1 × 1.4e-5 for UNSUPPORTED, so 0.99425.
 */
class GoldenSimTest {
    private val ends = mapOf("0" to 1_000 * MS, "1" to 1_300 * MS, "2" to 1_600 * MS, "3" to 1_900 * MS)

    /** The simulator's window (100-600 ms, 40 ms slack); the app's now opens 50 ms before the frame's end. */
    private val sim = Window(fromMs = 100, toMs = 600, slackMs = 40)

    private fun post(vararg w: Double) = Posterior(candidatesWithPriors(*w))

    private fun check(expected: List<Double>, p: Posterior) {
        val got = p.ids.map { p.of(it) } + p.unsupported()
        expected.zip(got).forEachIndexed { i, (e, g) -> assertEquals(e, g, 1e-9, "entry $i") }
    }

    @Test
    fun oneBeepInOneWindow() {
        val p = post(1.0, 1.0, 1.0, 1.0)
        p.updateFromSweep(ends, listOf(1_350 * MS), w = sim)
        check(listOf(0.9942476573615268, 0.0007727027424814797, 0.0007727027424814797, 0.0007727027424814797, 0.0034342344110287987), p)
    }

    @Test
    fun noBeepsWithABrandPrior() {
        val p = post(4.0, 1.0, 1.0, 1.0)
        p.updateFromSweep(ends, emptyList(), w = sim)
        check(listOf(0.2706766917293233, 0.06766917293233082, 0.06766917293233082, 0.06766917293233082, 0.5263157894736842), p)
    }

    @Test
    fun twoBeepsThenAGroupThatBeeped() {
        val p = post(1.0, 1.0, 1.0, 1.0)
        p.updateFromSweep(ends, listOf(1_400 * MS, 2_300 * MS), w = sim)   // windows of 0, 1 and 3; 2 is 700 ms away
        p.updateFromGroup(setOf("0", "1"), beeped = true)
        check(listOf(0.48643085881999176, 0.48643085881999176, 2.1002282248004282e-05, 0.027023936601110653, 9.33434766577968e-05), p)
    }

    @Test
    fun aSilentGroupThenOneThatBeeped() {
        val p = post(1.0, 1.0, 1.0, 1.0)
        p.updateFromGroup(setOf("2"), beeped = false)
        p.updateFromGroup(setOf("0", "3"), beeped = true)
        check(listOf(0.47936458495561435, 0.026631365830867466, 0.002803301666407101, 0.47936458495561435, 0.011836162591496653), p)
    }
}
