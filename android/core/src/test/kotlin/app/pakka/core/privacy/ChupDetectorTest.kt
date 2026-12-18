package app.pakka.core.privacy

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A17 Step 1, FR-PRIV-4. */
class ChupDetectorTest {
    private val down = -9.8f
    private val upright = 6.0f   // propped in a stand
    private val flatUp = 9.8f

    @Test
    fun faceDownForASecondIsChup() {
        val d = ChupDetector()
        assertNull(d.accel(down, 0))
        assertNull(d.accel(down, 999))
        assertEquals(true, d.accel(down, 1_000))
        assertTrue(d.chup)
    }

    @Test
    fun aBriefFlipIsNot() {
        val d = ChupDetector()
        d.accel(down, 0)
        d.accel(upright, 500)
        assertNull(d.accel(down, 900))
        assertNull(d.tick(1_800))
        assertFalse(d.chup)
        assertEquals(true, d.tick(1_900), "the second flip held for its own full second")
    }

    @Test
    fun uprightForASecondEndsIt() {
        val d = ChupDetector()
        d.accel(down, 0); d.accel(down, 1_000)
        assertNull(d.accel(upright, 2_000))
        assertNull(d.accel(down, 2_500))
        assertNull(d.accel(upright, 2_600))
        assertEquals(false, d.tick(3_600))
        assertFalse(d.chup)
    }

    @Test
    fun proximityNearCountsOnlyWhileFlat() {
        val flat = ChupDetector()
        flat.accel(flatUp, 0)
        flat.proximity(true, 0)
        assertEquals(true, flat.tick(1_000))
        assertNull(flat.proximity(false, 1_000))
        assertEquals(false, flat.tick(2_000))

        val inStand = ChupDetector()
        inStand.accel(upright, 0)
        inStand.proximity(true, 0)
        assertNull(inStand.tick(5_000), "a hand near the phone in its stand is not chup")
    }

    @Test
    fun noReadingYetIsNeverChup() {
        val d = ChupDetector()
        d.proximity(true, 0)
        assertNull(d.tick(5_000))
        assertFalse(d.chup)
    }
}
