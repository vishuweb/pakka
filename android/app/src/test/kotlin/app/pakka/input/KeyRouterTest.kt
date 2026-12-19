package app.pakka.input

import android.view.KeyEvent
import app.pakka.core.input.DockPhase
import app.pakka.core.input.TapAction
import app.pakka.core.input.TapGate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Plan 2 A3 (review focus 2): no key leaks, double presses ignored. */
class KeyRouterTest {
    private var now = 10_000L
    private var phase = DockPhase.IDLE
    private val actions = ArrayList<TapAction>()
    private val router = KeyRouter(TapGate(), { phase }, { actions += it }, { now })

    private fun down(code: Int) = router.onKey(code, KeyEvent.ACTION_DOWN)
    private fun up(code: Int) = router.onKey(code, KeyEvent.ACTION_UP)

    @Test
    fun volumeUpFromTheButtonIsATap() {
        assertTrue(down(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(listOf(TapAction.START_LISTEN), actions)
    }

    @Test
    fun backIsConsumedAndDoesNothing() {
        assertTrue(down(KeyEvent.KEYCODE_BACK))
        assertTrue(up(KeyEvent.KEYCODE_BACK))
        assertEquals(emptyList(), actions)
    }

    /** G6: off the dock, Back reaches the screen (it does what the screen's back arrow does); on the dock it is still consumed. */
    @Test
    fun backIsPassedToTheScreenOffTheDock() {
        var onDock = false
        val r = KeyRouter(TapGate(), { phase }, { actions += it }, { now }, passBack = { !onDock })
        assertFalse(r.onKey(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN))
        assertFalse(r.onKey(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_UP))
        assertEquals(emptyList(), actions)
        onDock = true
        assertTrue(r.onKey(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN))
        assertTrue(r.onKey(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_UP))
        assertEquals(emptyList(), actions)
    }

    @Test
    fun aSecondPressWithinTheGateIsConsumedAndIgnored() {
        assertTrue(down(KeyEvent.KEYCODE_VOLUME_UP))
        now += 1_200
        assertTrue(down(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(1, actions.size)
        now += 400
        assertTrue(down(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(2, actions.size, "1.6 s after the accepted tap counts again")
    }

    @Test
    fun aHeldButtonIsOnePress() {
        val start = now
        assertTrue(down(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(1, actions.size)
        for (repeat in 1..40) {
            now = start + 500 + 50L * (repeat - 1)
            assertTrue(router.onKey(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, repeat), "repeat $repeat consumed")
        }
        assertEquals(start + 2_450, now)
        assertEquals(1, actions.size, "key repeats while held are not taps")
        now = start + 2_500
        assertTrue(up(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(1, actions.size)
        now = start + 3_000
        assertTrue(down(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(2, actions.size, "a fresh press after release counts")
    }

    @Test
    fun keyUpIsConsumedSilently() {
        assertTrue(up(KeyEvent.KEYCODE_VOLUME_UP))
        assertTrue(up(KeyEvent.KEYCODE_HEADSETHOOK))
        assertEquals(emptyList(), actions)
    }

    @Test
    fun volumeKeysAreConsumedEvenWhenNotConfiguredAsTaps() {
        val r = KeyRouter(TapGate(), { phase }, { actions += it }, { now }, tapKeys = setOf(KeyEvent.KEYCODE_HEADSETHOOK))
        assertTrue(r.onKey(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN))
        assertTrue(r.onKey(KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.ACTION_DOWN))
        assertEquals(emptyList(), actions)
        assertTrue(r.onKey(KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.ACTION_DOWN))
        assertEquals(listOf(TapAction.START_LISTEN), actions)
    }

    @Test
    fun otherKeysPassThrough() {
        assertFalse(down(KeyEvent.KEYCODE_A))
        assertEquals(emptyList(), actions)
    }

    @Test
    fun meaningFollowsThePhase() {
        phase = DockPhase.LISTENING
        down(KeyEvent.KEYCODE_VOLUME_UP)
        now += 2_000
        phase = DockPhase.READBACK
        assertTrue(down(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE), "a press during the read-back is consumed and ignored (D2)")
        now += 2_000
        phase = DockPhase.ASKING
        down(KeyEvent.KEYCODE_VOLUME_UP)
        now += 2_000
        phase = DockPhase.SENDING
        assertTrue(down(KeyEvent.KEYCODE_VOLUME_UP), "consumed even when ignored")
        assertEquals(listOf(TapAction.END_SPEECH, TapAction.YES), actions)
    }

    /** D2: a press while the read-back is still being said is no yes, and the next yes waits 1.5 s from it. */
    @Test
    fun aPressDuringTheReadBackIsIgnoredAndRestartsTheGate() {
        val t = now
        phase = DockPhase.READBACK
        down(KeyEvent.KEYCODE_VOLUME_UP)
        phase = DockPhase.ASKING
        now = t + 1_000
        down(KeyEvent.KEYCODE_VOLUME_UP)
        assertEquals(emptyList(), actions, "1 s after the ignored press: too soon for a yes")
        now = t + 2_600
        down(KeyEvent.KEYCODE_VOLUME_UP)
        assertEquals(listOf(TapAction.YES), actions)
    }

    /** D2: tremor or impatient presses across the end of the read-back never turn into a yes. */
    @Test
    fun aBurstOfPressesNeverBecomesAYes() {
        val t = now
        phase = DockPhase.READBACK
        for (s in 0..2) {
            now = t + s * 1_000L
            down(KeyEvent.KEYCODE_VOLUME_UP)
        }
        phase = DockPhase.ASKING   // at t + 2.5 s the read-back has ended
        for (s in 3..6) {
            now = t + s * 1_000L
            down(KeyEvent.KEYCODE_VOLUME_UP)
        }
        assertEquals(emptyList(), actions)
    }

    @Test
    fun aPressInAskingAfterAPauseIsAYes() {
        phase = DockPhase.ASKING
        val t = now
        down(KeyEvent.KEYCODE_VOLUME_UP)
        now = t + 1_000
        down(KeyEvent.KEYCODE_VOLUME_UP)
        now = t + 2_600   // 1.6 s after the last press of any kind
        down(KeyEvent.KEYCODE_VOLUME_UP)
        assertEquals(listOf(TapAction.YES, TapAction.YES), actions)
    }

    /**
     * O2 + D2: the talk area taps on release, however long the press, so a press is judged by when it went down. One
     * that went down while the read-back was still being said is no yes, even if it lifts inside the yes window.
     */
    @Test
    fun aTalkAreaPressThatWentDownInTheReadBackIsNoYes() {
        val t = now
        phase = DockPhase.READBACK
        router.onTalkAreaDown()
        phase = DockPhase.ASKING
        now = t + 3_000
        assertTrue(router.onTalkArea(), "consumed")
        assertEquals(emptyList(), actions, "lifted in the yes window, but pressed during the read-back")
        now = t + 3_500
        router.onTalkAreaDown()
        router.onTalkArea()
        assertEquals(emptyList(), actions, "0.5 s after the ignored press: too soon for a yes")
        now = t + 5_000
        router.onTalkAreaDown()
        router.onTalkArea()
        assertEquals(listOf(TapAction.YES), actions, "a fresh press in the yes window, 1.5 s after the last one")
    }

    @Test
    fun aTalkAreaPressInTheYesWindowIsAYes() {
        phase = DockPhase.ASKING
        router.onTalkAreaDown()
        now += 800
        router.onTalkArea()
        assertEquals(listOf(TapAction.YES), actions)
    }

    /** A press that never became a tap (the settings hold took it) leaves nothing behind for the next one. */
    @Test
    fun onlyTheLatestPressDownCounts() {
        phase = DockPhase.READBACK
        router.onTalkAreaDown()
        phase = DockPhase.ASKING
        now += 2_000
        router.onTalkAreaDown()
        now += 300
        router.onTalkArea()
        assertEquals(listOf(TapAction.YES), actions)
    }

    @Test
    fun theTalkAreaSharesTheGate() {
        assertTrue(router.onTalkArea())
        now += 500
        down(KeyEvent.KEYCODE_VOLUME_UP)
        assertEquals(listOf(TapAction.START_LISTEN), actions)
        now += 1_500
        router.onTalkArea()
        assertEquals(2, actions.size)
    }
}
