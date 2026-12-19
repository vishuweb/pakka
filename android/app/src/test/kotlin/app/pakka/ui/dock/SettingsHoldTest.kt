package app.pakka.ui.dock

import app.pakka.ui.MAIN
import app.pakka.ui.codeOnly
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SettingsHoldTest {
    @Test
    fun onlyTheTwoTopCornersCount() {
        val w = 1000f
        val c = 100f
        assertTrue(SettingsHold.inCorner(5f, 5f, w, c))
        assertTrue(SettingsHold.inCorner(995f, 5f, w, c))
        assertFalse(SettingsHold.inCorner(500f, 5f, w, c), "the middle of the top edge")
        assertFalse(SettingsHold.inCorner(5f, 150f, w, c), "below the top-left square")
        assertFalse(SettingsHold.inCorner(995f, 500f, w, c), "the right edge, lower down")
        assertTrue(SettingsHold.inCorner(100f, 100f, w, c), "the square's edge counts")
    }

    @Test
    fun anOrdinaryTapNeverShowsTheRing() {
        assertNull(SettingsHold.ring(0))
        assertNull(SettingsHold.ring(999))
    }

    @Test
    fun theRingFillsToFullAtThreeSeconds() {
        assertEquals(1f / 3, SettingsHold.ring(1000)!!, 1e-6f)
        assertEquals(0.5f, SettingsHold.ring(1500))
        assertEquals(1f, SettingsHold.ring(3000))
        assertEquals(1f, SettingsHold.ring(4500))
    }

    @Test
    fun theHoldIsThreeSeconds() {
        assertEquals(3_000L, SettingsHold.HOLD_MS)
        assertEquals(1_000L, SettingsHold.RING_AFTER_MS)
        assertEquals(15f, SettingsHold.CORNER_MM)
    }

    /**
     * With no long click, a press held through the end of the read-back lifts as a tap in the yes window, so the dock
     * reports each press-down (at the Initial pass, before the hold or the clickable) and the router judges the tap by
     * it (KeyRouterTest.aTalkAreaPressThatWentDownInTheReadBackIsNoYes).
     */
    @Test
    fun theDockReportsEachPressDownToTheRouter() {
        val dock = codeOnly(File(MAIN, "ui/dock/DockScreen.kt").readText())
        assertTrue(Regex("""awaitFirstDown\(requireUnconsumed = false, pass = PointerEventPass\.Initial\); down\(\)""").containsMatchIn(dock))
        val activity = codeOnly(File(MAIN, "dock/DockActivity.kt").readText())
        assertTrue("onTalkAreaDown = { router.onTalkAreaDown() }" in activity)
    }
}
