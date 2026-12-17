package app.pakka.core.verify

import app.pakka.core.audio.BeepKind.SET
import app.pakka.core.audio.BeepKind.START
import app.pakka.core.audio.BeepKind.STOP
import app.pakka.core.model.AcMode
import app.pakka.core.model.AcState
import app.pakka.core.model.DisplayRead.Dark
import app.pakka.core.model.DisplayRead.Invalid
import app.pakka.core.model.DisplayRead.Value
import app.pakka.core.model.Step
import app.pakka.core.verify.OutcomeLevel.ACKNOWLEDGED
import app.pakka.core.verify.OutcomeLevel.FAILED
import app.pakka.core.verify.OutcomeLevel.SENT
import app.pakka.core.verify.OutcomeLevel.VERIFIED
import app.pakka.core.verify.Verifier.decide
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VerifierTest {
    private val set26 = Step.AcSet(AcState.COMFORT)
    private val acOff = Step.AcSet(AcState.COMFORT.copy(power = false))
    private val fan26 = Step.AcSet(AcState.COMFORT.copy(mode = AcMode.FAN))
    private val fan2 = Step.FanSpeed(2)
    private val tvOff = Step.TvPower(on = false)
    private val both = Channels(hasDisplay = true, hasBeep = true, hasSound = false)
    private val beepOnly = Channels(hasDisplay = false, hasBeep = true, hasSound = false)
    private val displayOnly = Channels(hasDisplay = true, hasBeep = false, hasSound = false)
    private val sound = Channels(hasDisplay = false, hasBeep = false, hasSound = true)
    private val none = Channels(false, false, false)
    private val ev = Evidence(null, false, null, null)

    @Test fun `display showing the target is VERIFIED`() = assertEquals(VERIFIED, decide(set26, Evidence(SET, false, Value(26, .4f), null), both))
    @Test fun `dark display with the right beep is ACKNOWLEDGED, never VERIFIED`() = assertEquals(ACKNOWLEDGED, decide(set26, Evidence(SET, false, Dark, null), both))
    @Test fun `an unreadable display with the beep is ACKNOWLEDGED, never VERIFIED`() = assertEquals(ACKNOWLEDGED, decide(set26, Evidence(SET, false, Invalid, null), both))
    @Test fun `display showing another number is FAILED even with a beep`() = assertEquals(FAILED, decide(set26, Evidence(SET, false, Value(24, .4f), null), both))
    @Test fun `a long STOP beep after OFF is success`() = assertEquals(ACKNOWLEDGED, decide(acOff, Evidence(STOP, false, Dark, null), both))
    @Test fun `no channels means SENT`() = assertEquals(SENT, decide(fan2, Evidence(null, false, null, null), Channels(false, false, false)))
    @Test fun `nothing heard where a beep is expected is FAILED`() = assertEquals(FAILED, decide(set26, Evidence(null, false, null, null), beepOnly))
    @Test fun `nothing heard and a dark display is FAILED`() = assertEquals(FAILED, decide(set26, Evidence(null, false, Dark, null), both))

    @Test fun `an error beep is FAILED, even when the display shows the target`() =
        assertEquals(FAILED, decide(set26, Evidence(null, true, Value(26, .4f), null), both))

    @Test fun `a STOP beep after an ON command is FAILED`() = assertEquals(FAILED, decide(set26, Evidence(STOP, false, null, null), beepOnly))
    @Test fun `a START beep after an OFF command is FAILED`() = assertEquals(FAILED, decide(acOff, Evidence(START, false, null, null), beepOnly))
    @Test fun `a lit number after OFF is FAILED`() = assertEquals(FAILED, decide(acOff, Evidence(STOP, false, Value(26, .4f), null), both))
    @Test fun `a START beep after turning the AC on is ACKNOWLEDGED`() = assertEquals(ACKNOWLEDGED, decide(set26, Evidence(START, false, null, null), beepOnly))

    @Test fun `in FAN mode the display is not used, either way`() {
        assertEquals(ACKNOWLEDGED, decide(fan26, Evidence(SET, false, Value(26, .4f), null), both))
        assertEquals(ACKNOWLEDGED, decide(fan26, Evidence(SET, false, Value(31, .4f), null), both))
    }

    @Test fun `display only and dark is SENT, not FAILED`() = assertEquals(SENT, decide(set26, Evidence(null, false, Dark, null), displayOnly))
    @Test fun `display only and showing the target is VERIFIED`() = assertEquals(VERIFIED, decide(set26, Evidence(null, false, Value(26, .2f), null), displayOnly))

    @Test fun `TV sound change is ACKNOWLEDGED, no change is SENT`() {
        assertEquals(ACKNOWLEDGED, decide(tvOff, Evidence(null, false, null, true), sound))
        assertEquals(SENT, decide(tvOff, Evidence(null, false, null, false), sound))
        assertEquals(SENT, decide(tvOff, Evidence(null, false, null, null), sound))
    }

    @Test fun `a fan that beeps is ACKNOWLEDGED by its beep and FAILED without it`() {
        assertEquals(ACKNOWLEDGED, decide(fan2, Evidence(SET, false, null, null), beepOnly))
        assertEquals(FAILED, decide(fan2, ev, beepOnly))
        assertEquals(SENT, decide(fan2, ev, none))
    }

    @Test fun `one retry only, never for a toggle`() {
        assertTrue(RetryPolicy.shouldRetry(FAILED, ev, 1, false, toggle = false)); assertFalse(RetryPolicy.shouldRetry(FAILED, ev, 2, false, toggle = false))
        assertFalse(RetryPolicy.shouldRetry(FAILED, ev, 1, false, toggle = true))
    }

    @Test fun `no retry after an error beep or for any other level, and night keeps the one retry`() {
        assertFalse(RetryPolicy.shouldRetry(FAILED, Evidence(null, true, null, null), 1, false, toggle = false))
        for (l in listOf(VERIFIED, ACKNOWLEDGED, SENT)) assertFalse(RetryPolicy.shouldRetry(l, ev, 1, false, toggle = false))
        assertTrue(RetryPolicy.shouldRetry(FAILED, ev, 1, night = true, toggle = false))
        assertFalse(RetryPolicy.shouldRetry(FAILED, ev, 2, night = true, toggle = false))
    }

    @Test fun `beep window is end + 80 ms to end + 1200 ms`() {
        val w = VerifyWindow(); assertFalse(w.contains(0, 50_000_000)); assertTrue(w.contains(0, 1_100_000_000)); assertFalse(w.contains(0, 1_300_000_000))
        assertTrue(w.contains(5_000_000_000, 5_080_000_000)); assertTrue(w.contains(5_000_000_000, 6_200_000_000)); assertFalse(w.contains(5_000_000_000, 4_900_000_000))
    }

    @Test fun `expected beep depends on the state before`() {
        assertEquals(START, expectedBeep(set26, before = null)); assertEquals(SET, expectedBeep(set26, before = AcState.COMFORT))
        assertEquals(STOP, expectedBeep(acOff, before = AcState.COMFORT))
        assertEquals(START, expectedBeep(set26, before = AcState.COMFORT.copy(power = false)))
        assertEquals(SET, expectedBeep(Step.AcOffAt(1L), before = AcState.COMFORT))
        assertEquals(null, expectedBeep(fan2, before = null))
        assertEquals(null, expectedBeep(tvOff, before = null))
    }
}
