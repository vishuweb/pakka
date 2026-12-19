package app.pakka.core.input

import app.pakka.core.model.Plan
import app.pakka.core.model.PlanSource
import app.pakka.core.nlu.ClarifyReason
import app.pakka.core.nlu.Validation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** D5: a second miss in a row brings up the pictures. */
class MissCounterTest {
    @Test fun `two misses within two minutes count as two`() {
        val c = MissCounter()
        assertEquals(1, c.add(0))
        assertEquals(2, c.add(60_000))
        assertEquals(1, c.add(200_000), "more than 2 minutes after the last miss: the count starts again")
        assertEquals(2, c.add(260_000))
        c.reset()
        assertEquals(1, c.add(270_000))
    }

    @Test fun `only words that gave no plan are a miss`() {
        assertTrue(MissCounter.isMiss(null))
        for (r in listOf(ClarifyReason.DEVICE, ClarifyReason.VALUE, ClarifyReason.HEARD_NOTHING)) {
            assertTrue(MissCounter.isMiss(Validation.Clarify(r)), "$r")
        }
        for (r in listOf(ClarifyReason.OUT_OF_RANGE, ClarifyReason.NOT_SUPPORTED)) {
            assertFalse(MissCounter.isMiss(Validation.Clarify(r)), "$r")
        }
        assertFalse(MissCounter.isMiss(Validation.Ok(Plan(emptyList(), PlanSource.GRAMMAR))))
    }
}
