package app.pakka.core.input

import app.pakka.core.model.AcMode
import app.pakka.core.model.AcState
import app.pakka.core.model.CommandIntent
import app.pakka.core.model.Step
import app.pakka.core.nlu.PlanBuilder
import app.pakka.core.nlu.PlanContext
import app.pakka.core.nlu.Understood
import app.pakka.core.nlu.Validation
import app.pakka.core.model.AcField
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TapTest {
    @Test fun `a tap within 1_5 s of the last accepted tap is ignored`() {
        val g = TapGate()
        assertTrue(g.accept(0))
        assertFalse(g.accept(1_000))
        assertTrue(g.accept(1_600))
        assertFalse(g.accept(3_000))   // 1.4 s after the last accepted one
        assertTrue(g.accept(3_100))
    }

    @Test fun `the gap is measured from the last accepted tap, not the last tap`() {
        val g = TapGate()
        assertTrue(g.accept(0))
        assertFalse(g.accept(1_400))
        assertTrue(g.accept(1_500))   // exactly 1.5 s after the accepted one
    }

    @Test fun `silence after a read-back is a no, a tap inside 10 s is a yes`() {
        // 10 s from the end of the read-back (owner, 19 Dec: a press during the read-back no longer counts, D2)
        assertEquals(false, ConfirmWindow(0).answer(null, 10_001))
        assertEquals(true, ConfirmWindow(0).answer(9_900, 9_950))
        assertNull(ConfirmWindow(0).answer(null, 9_999))
        assertNull(ConfirmWindow(0).answer(null, 10_000))
        assertEquals(true, ConfirmWindow(1_000).answer(11_000, 11_000))
        assertEquals(false, ConfirmWindow(1_000).answer(11_001, 11_001))   // too late
    }

    /** D2: the window opens when the read-back ends; a stamp from before that is never a yes. */
    @Test fun `a tap from before the window opened is not a yes`() {
        assertNull(ConfirmWindow(10_000).answer(8_000, 9_000))
        assertEquals(false, ConfirmWindow(10_000).answer(8_000, 20_001))
    }

    /** D2: FR-IN-2's gate still counts from the last accepted tap; a yes also needs 1.5 s since any tap, even an ignored one. */
    @Test fun `a yes needs 1_5 s since the last tap of any kind`() {
        val g = TapGate()
        assertTrue(g.accept(0))
        assertFalse(g.accept(1_000))
        assertFalse(g.accept(2_000, yes = true))   // 1 s after the ignored tap
        assertTrue(g.accept(3_600, yes = true))
    }

    @Test fun `tap meaning follows the dock phase`() {
        assertEquals(TapAction.START_LISTEN, TapMeaning.of(DockPhase.IDLE))
        assertEquals(TapAction.START_LISTEN, TapMeaning.of(DockPhase.RESULT))
        assertEquals(TapAction.END_SPEECH, TapMeaning.of(DockPhase.LISTENING))
        assertEquals(TapAction.YES, TapMeaning.of(DockPhase.ASKING))
        assertEquals(TapAction.IGNORE, TapMeaning.of(DockPhase.READBACK))   // D2: while it is still being said
        assertEquals(TapAction.IGNORE, TapMeaning.of(DockPhase.SENDING))
        assertEquals(TapAction.IGNORE, TapMeaning.of(DockPhase.THINKING))
        assertEquals(TapAction.IGNORE, TapMeaning.of(DockPhase.SETUP_NEEDED))
        assertEquals(TapAction.CANCEL, TapMeaning.of(DockPhase.RESTORE))   // D10: a press stops the power-cut resend
    }

    @Test fun `the no-speech offer is the bedtime routine from 20_00 to 06_00`() {
        assertEquals(CommandIntent.AC_ON, TapOffer.forTime(LocalTime.of(19, 59)))
        assertEquals(CommandIntent.ROUTINE_SLEEP, TapOffer.forTime(LocalTime.of(20, 0)))
        assertEquals(CommandIntent.ROUTINE_SLEEP, TapOffer.forTime(LocalTime.of(5, 59)))
        assertEquals(CommandIntent.AC_ON, TapOffer.forTime(LocalTime.of(6, 0)))
    }

    @Test fun `the family can move the evening start`() {
        val nine = LocalTime.of(21, 0)
        assertEquals(CommandIntent.AC_ON, TapOffer.forTime(LocalTime.of(20, 30), nine))
        assertEquals(CommandIntent.ROUTINE_SLEEP, TapOffer.forTime(LocalTime.of(21, 0), nine))
        val half = LocalTime.of(0, 30)
        assertEquals(CommandIntent.AC_ON, TapOffer.forTime(LocalTime.of(23, 0), half))
        assertEquals(CommandIntent.ROUTINE_SLEEP, TapOffer.forTime(LocalTime.of(1, 0), half))
    }

    @Test fun `the day offer runs exactly what V02d says, COOL 26, whatever the AC was on`() {
        val m = TapOffer.matchFor(LocalTime.of(15, 0))
        assertEquals(Understood.Matched(CommandIntent.AC_ON, mapOf("temp" to 26)), m)
        val base = AcState.COMFORT.copy(power = false, mode = AcMode.DRY, tempC = 22)
        val ctx = PlanContext(base, null, 0, LocalTime.of(15, 0), night = false, acSupports = AcField.entries.toSet())
        val plan = (PlanBuilder.fromIntent(m, ctx) as Validation.Ok).plan
        assertEquals(listOf(Step.AcSet(base.copy(power = true, mode = AcMode.COOL, tempC = 26))), plan.steps)
        assertEquals(Understood.Matched(CommandIntent.ROUTINE_SLEEP, emptyMap()), TapOffer.matchFor(LocalTime.of(22, 0)))
    }

    /** D5: a picture only chooses which one question is asked; the AC's is the day offer's, at any hour. */
    @Test fun `each picture offers one command`() {
        for (night in listOf(false, true)) {
            assertEquals(Understood.Matched(CommandIntent.AC_ON, mapOf("temp" to 26)), TapOffer.forPick(Pick.AC, night))
            assertEquals(Understood.Matched(CommandIntent.FAN_ON, emptyMap()), TapOffer.forPick(Pick.FAN, night))
        }
        assertEquals(Understood.Matched(CommandIntent.TV_OFF, emptyMap()), TapOffer.forPick(Pick.TV, night = true))
        assertEquals(Understood.Matched(CommandIntent.TV_ON, emptyMap()), TapOffer.forPick(Pick.TV, night = false))
        assertEquals(TapAction.START_LISTEN, TapMeaning.of(DockPhase.PICKING), "a press while the pictures are up listens again")
    }
}
