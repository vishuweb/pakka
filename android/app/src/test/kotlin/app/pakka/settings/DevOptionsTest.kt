package app.pakka.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DevOptionsTest {
    @Test
    fun sevenQuickTapsUnlockDeveloper() {
        val u = DevUnlock()
        assertEquals(listOf(6, 5, 4, 3, 2, 1, 0), (0..6).map { u.tap(it * 300L) })
    }

    @Test
    fun aPauseOverTwoSecondsStartsTheCountAgain() {
        val u = DevUnlock()
        assertEquals(listOf(6, 5, 4), listOf(0L, 300L, 600L).map { u.tap(it) })
        assertEquals(6, u.tap(600L + 2_500))
        assertEquals(5, u.tap(600L + 2_500 + 2_000), "a gap of exactly 2 s still counts")
    }

    @Test
    fun tapsAfterTheUnlockStayAtZero() {
        val u = DevUnlock()
        (0..6).forEach { u.tap(it * 100L) }
        assertEquals(0, u.tap(800))
        assertEquals(0, u.tap(60_000), "even after a long pause")
    }

    @Test
    fun theNoteCountsDownOnlyNearTheEnd() {
        assertNull(DevUnlock.note(6))
        assertNull(DevUnlock.note(5))
        assertEquals("4 more taps to turn on Developer", DevUnlock.note(4))
        assertEquals("2 more taps to turn on Developer", DevUnlock.note(2))
        assertEquals("1 more tap to turn on Developer", DevUnlock.note(1))
        assertEquals("Developer is on", DevUnlock.note(0))
    }

    @Test
    fun developerIsAlwaysShownInDebugAndEvalBuilds() {
        assertTrue(DevOptions.visible("debug", unlocked = false))
        assertTrue(DevOptions.visible("eval", unlocked = false))
        assertTrue(DevOptions.visible("release", unlocked = true))
        assertFalse(DevOptions.visible("release", unlocked = false))
    }
}
