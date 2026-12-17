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
        down(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        now += 2_000
        phase = DockPhase.SENDING
        assertTrue(down(KeyEvent.KEYCODE_VOLUME_UP), "consumed even when ignored")
        assertEquals(listOf(TapAction.END_SPEECH, TapAction.YES), actions)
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
