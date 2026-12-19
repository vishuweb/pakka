package app.pakka.ui.dock

import app.pakka.core.model.AcMode
import app.pakka.core.model.AcState
import app.pakka.core.model.FanLevel
import app.pakka.core.model.Plan
import app.pakka.core.model.PlanSource
import app.pakka.core.model.Step
import app.pakka.demo.DemoMode
import app.pakka.ui.theme.PakkaMotion
import java.time.ZoneId
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The dock's motion decisions (motion plan P1-01 to P1-11), checked without a screen. */
class DockMotionTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun b(s: DockUiState, night: Boolean = false) = bedside(s, night, zone)
    private val ac26 = Plan(listOf(Step.AcSet(AcState(true, AcMode.COOL, 26, FanLevel.AUTO, swing = false, sleep = false))), PlanSource.GRAMMAR)

    @Test
    fun idleDayAndNightShareTheLargeClockKeySoTheTenPmSwitchNeverDipsThroughBlack() {
        assertEquals(ClockSize.LARGE, clockKey(b(DockUiState.IdleDay(26))))
        assertEquals(clockKey(b(DockUiState.IdleDay(26))), clockKey(b(DockUiState.IdleNight(26, acOff = false), night = true)))
        assertEquals(ClockSize.NONE, clockKey(b(DockUiState.Chup)))
    }

    @Test
    fun everyActiveStateSharesTheSmallClockKey() {
        for ((name, s, night) in GalleryStates.all) {
            val expected = when (s) {
                is DockUiState.IdleDay, is DockUiState.IdleNight -> ClockSize.LARGE
                DockUiState.Chup -> ClockSize.NONE
                else -> ClockSize.SMALL
            }
            assertEquals(expected, clockKey(b(s, night)), name)
        }
    }

    @Test
    fun theSameDeviceAndValueKeepOneHeroFromTheReadBackToTheResult() {
        val keys = listOf(
            DockUiState.ReadBack(ac26), DockUiState.WaitingYes(ac26), DockUiState.Sending(DeviceGlyph.AC, 26),
            DockUiState.Acknowledged(26), DockUiState.Verified(26),
        ).map { heroKey(b(it)) }
        assertEquals(1, keys.toSet().size, "$keys")
        assertEquals(heroKey(b(DockUiState.Sending(DeviceGlyph.AC, 26))), heroKey(b(DockUiState.SentUnconfirmed(DeviceGlyph.AC, 26))))
    }

    @Test
    fun theHeroFadesThroughWhenTheCentreBecomesSomethingElse() {
        // The value disappears on a failure, so the glyphs grow: a new centre.
        assertNotEquals(heroKey(b(DockUiState.Sending(DeviceGlyph.AC, 26))), heroKey(b(DockUiState.Failed(DeviceGlyph.AC))))
        // A fan sent with no level, then its level once it is known.
        assertNotEquals(heroKey(b(DockUiState.Sending(DeviceGlyph.FAN, null))), heroKey(b(DockUiState.SentUnconfirmed(DeviceGlyph.FAN, 2))))
        // Plan steps: TV, then the fan.
        assertNotEquals(heroKey(b(DockUiState.Sending(DeviceGlyph.TV, null))), heroKey(b(DockUiState.Sending(DeviceGlyph.FAN, null))))
        // Thinking to the read-back.
        assertNotEquals(heroKey(b(DockUiState.Listening(0, "AC 26"))), heroKey(b(DockUiState.ReadBack(ac26))))
        // The mic closing is not a new centre: the ring changes in place (P1-11).
        assertEquals(heroKey(b(DockUiState.Listening(4))), heroKey(b(DockUiState.Listening(0))))
        assertEquals(heroKey(b(DockUiState.Listening(4, "AC"))), heroKey(b(DockUiState.Listening(0, "AC 26"))))
    }

    @Test
    fun onlyEvidenceMarksDrawThemselvesIn() {
        assertTrue(drawsIn(StateGlyph.DISPLAY_TICK))
        assertTrue(drawsIn(StateGlyph.SOUND_WAVE))
        assertTrue(drawsIn(StateGlyph.CROSS))
        for (g in listOf(StateGlyph.IR_ARCS, StateGlyph.BUTTON_RING, StateGlyph.MIC, StateGlyph.OUTLINED_ARROW, null)) {
            assertFalse(drawsIn(g), "$g")
        }
    }

    /** With the truth gate in BedsideTest: the tick draw-in is reachable only from Verified. */
    @Test
    fun theTickDrawInIsReachableOnlyFromVerified() {
        for ((name, s, _) in GalleryStates.all) {
            for (night in listOf(false, true)) {
                val mark = (b(s, night).hero as? Hero.Value)?.mark
                if (mark == StateGlyph.DISPLAY_TICK) assertTrue(s is DockUiState.Verified, name)
                if (drawsIn(mark)) {
                    assertTrue(s is DockUiState.Verified || s is DockUiState.Acknowledged || s is DockUiState.Failed, name)
                }
            }
        }
    }

    @Test
    fun aPressDipsOnlyWhereATapIsTaken() {
        assertEquals(Press.DISC, pressTarget(DockUiState.IdleDay(26)))
        assertEquals(Press.DISC, pressTarget(DockUiState.Listening(4)))
        assertEquals(Press.DISC, pressTarget(DockUiState.Listening(1, "AC")))
        assertEquals(Press.YES_PILL, pressTarget(DockUiState.WaitingYes(ac26)))
        for (s in listOf(
            DockUiState.IdleNight(26, acOff = false), DockUiState.Listening(0), DockUiState.ReadBack(ac26),
            DockUiState.Sending(DeviceGlyph.AC, 26), DockUiState.Acknowledged(26), DockUiState.Verified(26),
            DockUiState.SentUnconfirmed(DeviceGlyph.FAN, 2), DockUiState.Failed(DeviceGlyph.AC), DockUiState.SetupNeeded(),
            DockUiState.Chup,
        )) {
            assertEquals(Press.NONE, pressTarget(s), "$s")
        }
        for ((name, s, _) in GalleryStates.all) {
            val p = pressTarget(s)
            if (p == Press.YES_PILL) assertTrue(s is DockUiState.WaitingYes, name)
            if (p == Press.DISC) assertTrue(s is DockUiState.IdleDay || s is DockUiState.Listening && s.segments > 0, name)
        }
    }

    @Test
    fun theRingHasStillFormsWhenAnimationsAreOff() {
        assertEquals(RingForm.NONE, ringForm(MicState.WAITING, true))
        assertEquals(RingForm.NONE, ringForm(MicState.WAITING, false))
        assertEquals(RingForm.PULSE, ringForm(MicState.LISTENING, true))
        assertEquals(RingForm.ARC, ringForm(MicState.THINKING, true))
        assertEquals(RingForm.STEADY, ringForm(MicState.LISTENING, false))
        assertEquals(RingForm.DIM, ringForm(MicState.THINKING, false))
        for (s in MicState.entries) {
            val still = ringForm(s, false)
            assertTrue(still != RingForm.PULSE && still != RingForm.ARC, "$s with animations off")
        }
    }

    @Test
    fun theBurnInStepGlidesOnlyWhileTheSameAllDayScreenStaysUp() {
        val idleDay = b(DockUiState.IdleDay(26))
        val idleNight = b(DockUiState.IdleNight(26, acOff = false), night = true)
        assertTrue(shiftAnimates(idleDay, idleDay))
        assertTrue(shiftAnimates(idleDay, idleNight))
        val setup = b(DockUiState.SetupNeeded())
        assertTrue(shiftAnimates(setup, setup), "the setup screen is the daytime idle dock while nothing is set up (D9)")
        val qr = b(DockUiState.SetupNeeded("https://pakka.invalid/setup"))
        assertFalse(shiftAnimates(qr, qr), "a QR code is never moved by an animation")
        for ((_, a, an) in GalleryStates.all) {
            for ((_, c, cn) in GalleryStates.all) {
                val va = b(a, an)
                val vc = b(c, cn)
                val glides = shiftAnimates(va, vc)
                val bothIdle = va.clock == ClockSize.LARGE && vc.clock == ClockSize.LARGE
                val bothSetup = a is DockUiState.SetupNeeded && c is DockUiState.SetupNeeded
                assertEquals(bothIdle || bothSetup, glides, "$a -> $c")
            }
        }
    }

    @Test
    fun eachGlideIsAtMostOneStepPerAxis() {
        for (m in -20L..40L) {
            val (x0, y0) = burnInStep(m)
            val (x1, y1) = burnInStep(m + 1)
            assertTrue(abs(x1 - x0) <= 1 && abs(y1 - y0) <= 1, "minute $m")
        }
    }

    @Test
    fun theVerifiedMomentRunsInAFixedOrder() {
        for (night in listOf(false, true)) {
            // [through]: the 26 comes back in a new centre (another device was sent after the AC), which fades in
            // after the old one has gone, so the whole moment starts that much later and keeps its order.
            for (through in listOf(false, true)) {
                val t = verifiedTimeline(night, through)
                val gap = if (through) PakkaMotion.GAP_MS else 0
                assertEquals(gap, t.frameStart, "night $night, through $through")
                assertTrue(t.tickStart >= t.frameStart, "tick after the frame, night $night")
                if (!night) assertTrue(t.tintStart >= t.tickStart, "green after the tick has begun, through $through")
                assertTrue(t.wordStart >= t.tickEnd, "\"Pakka\" after the tick, night $night, through $through")
                assertTrue(t.end <= gap + if (night) 900 else 800, "ends by ${t.end} ms, night $night")
            }
        }
        val day = verifiedTimeline(false)
        assertEquals(120, day.frameEnd)
        assertEquals(520, day.tickEnd)
        assertEquals(300, day.tintStart)
        assertEquals(520, day.wordStart)
        assertEquals(620, verifiedTimeline(true).tickEnd)
    }

    @Test
    fun byDayOnlyVerifiedWaitsForItsTint() {
        assertEquals(300, tintDelay(Tone.SUCCESS, night = false))
        for (t in listOf(Tone.NORMAL, Tone.RESULT, Tone.FAULT)) assertEquals(0, tintDelay(t, night = false), "$t")
    }

    /** D-32: at night every result level takes the same orange-red the same way, so colour alone never says success. */
    @Test
    fun atNightEveryResultLevelTintsTheSameWay() {
        val levels = listOf(
            DockUiState.Acknowledged(26), DockUiState.SentUnconfirmed(DeviceGlyph.FAN, 2), DockUiState.Failed(DeviceGlyph.AC), DockUiState.Verified(26),
        ).map { b(it, night = true).tone }
        assertEquals(setOf(0), levels.map { tintDelay(it, night = true) }.toSet())
    }

    @Test
    fun theResultWordsComeJustAfterTheirGlyph() {
        assertEquals(520, captionDelay(Tone.SUCCESS, night = false))
        assertEquals(620, captionDelay(Tone.SUCCESS, night = true))
        for (night in listOf(false, true)) {
            assertEquals(100, captionDelay(Tone.RESULT, night))
            assertEquals(100, captionDelay(Tone.FAULT, night))
            assertEquals(0, captionDelay(Tone.NORMAL, night))
            assertTrue(captionDelay(Tone.SUCCESS, night) >= markMs(StateGlyph.DISPLAY_TICK, night))
        }
    }

    @Test
    fun eachGlyphDrawsInItsOwnTime() {
        assertEquals(520, markMs(StateGlyph.DISPLAY_TICK, night = false))
        assertEquals(620, markMs(StateGlyph.DISPLAY_TICK, night = true))
        assertEquals(350, markMs(StateGlyph.SOUND_WAVE, night = false))
        assertEquals(350, markMs(StateGlyph.CROSS, night = false))
        assertEquals(500, markMs(StateGlyph.CROSS, night = true))
        assertEquals(180, markMs(StateGlyph.IR_ARCS, night = false))
        assertEquals(180, markMs(StateGlyph.OUTLINED_ARROW, night = true))
        for (g in StateGlyph.entries) for (night in listOf(false, true)) assertTrue(markMs(g, night) in 100..700, "$g")
    }

    /**
     * P2-10, D6: 'Phir se' fades in once the cross has drawn, even when the cross came in a new centre, and well within
     * a second. It is a request, so it never pulses and the result's tone stays the fault's.
     */
    @Test
    fun phirSeArrivesOnceTheCrossHasDrawn() {
        for (night in listOf(false, true)) {
            assertTrue(retryDelay(night) >= PakkaMotion.GAP_MS + markMs(StateGlyph.CROSS, night), "night $night")
            assertTrue(retryDelay(night) + PakkaMotion.REVEAL_MS <= 1_000, "night $night")
            assertEquals(Tone.FAULT, b(DockUiState.Failed(DeviceGlyph.AC), night).tone)
        }
    }

    /**
     * P2-10, D10: the countdown ring is still, stepped once a second by the screen's clock, and only while the power-back
     * state is up; every other screen, idle included, wakes once a minute.
     */
    @Test
    fun onlyThePowerBackCountdownTicksEverySecond() {
        assertEquals(1_000L, clockTickMs(DockUiState.PowerBack(24, 0L, 30_000L)))
        for ((name, s, _) in GalleryStates.all) {
            if (s !is DockUiState.PowerBack) assertEquals(60_000L, clockTickMs(s), name)
        }
        val v = b(DockUiState.PowerBack(24, 0L, 30_000L))
        assertNotEquals(heroKey(b(DockUiState.IdleDay(24))), heroKey(v))
        assertEquals(Press.NONE, pressTarget(DockUiState.PowerBack(24, 0L, 30_000L)), "a press stops it, so nothing dips as if to start")
    }

    @Test
    fun theReadBackChipsArriveInTurnAndAllWithinAboutThreeQuartersOfASecond() {
        assertEquals(200, staggerDelay(0))
        for (i in 0..10) {
            assertTrue(staggerDelay(i) <= 560, "chip $i")
            assertTrue(staggerDelay(i + 1) - staggerDelay(i) in 0..120, "chip $i")
        }
        assertEquals(staggerDelay(3), staggerDelay(4), "at most four steps")
        assertEquals(staggerDelay(3), staggerDelay(9))
    }

    @Test
    fun aResultGlyphShowsExactlyWhenTheDemoSaysSimulatedResult() {
        for ((name, s, night) in GalleryStates.all + GalleryStates.demo) {
            for (n in listOf(night, !night)) {
                assertEquals(DemoMode.resultLabel(s) != null, showsResult(b(s, n)), "$name, night $n")
            }
        }
    }

    @Test
    fun inTheDemoAResultLeavesInTheSameFrameAsItsLabel() {
        val verified = b(DockUiState.Verified(26))
        val sending = b(DockUiState.Sending(DeviceGlyph.AC, 26))
        assertTrue(leavesAtOnce(verified, demo = true))
        assertFalse(leavesAtOnce(verified, demo = false))
        assertFalse(leavesAtOnce(sending, demo = true))
        for ((name, s, night) in GalleryStates.all) {
            assertEquals(DemoMode.resultLabel(s) != null, leavesAtOnce(b(s, night), demo = true), name)
        }
    }

    /**
     * A leaving centre is hidden from the frame it starts to leave (before its exit's first frame) when entering chup,
     * which is instant, and in the demo when it shows a result, whose label goes in that same frame.
     */
    @Test
    fun whatMustGoAtOnceIsHiddenAsItStartsToLeave() {
        val verified = b(DockUiState.Verified(26))
        val idle = b(DockUiState.IdleDay(26))
        val chup = b(DockUiState.Chup)
        assertTrue(goneAtOnce(verified, idle, demo = true))
        assertFalse(goneAtOnce(verified, idle, demo = false), "outside the demo a result fades out")
        assertFalse(goneAtOnce(b(DockUiState.Sending(DeviceGlyph.AC, 26)), verified, demo = true))
        for ((name, s, night) in GalleryStates.all) {
            assertTrue(goneAtOnce(b(s, night), chup, demo = false), "$name into chup")
            assertEquals(DemoMode.resultLabel(s) != null, goneAtOnce(b(s, night), idle, demo = true), name)
        }
    }

    /**
     * A multi-device plan: the AC is sent, then the fan, then the AC's reading arrives. The 26 comes back in a new
     * centre, which still starts in the plain colour and turns green after its tick has begun, as the same centre
     * would; its tick and "Pakka" wait for the fade-in.
     */
    @Test
    fun aValueThatComesBackWithItsResultStillTurnsGreenAfterItsTick() {
        val fan = b(DockUiState.Sending(DeviceGlyph.FAN, null))
        val verified = b(DockUiState.Verified(26))
        assertNotEquals(heroKey(fan), heroKey(verified), "a new centre")
        assertEquals(PakkaMotion.GAP_MS, throughDelay(fan, verified))
        assertEquals(0, throughDelay(b(DockUiState.Sending(DeviceGlyph.AC, 26)), verified), "the same centre: nothing to wait for")
        assertFalse(startsFinished(animationsOn = true, shownBefore = false))
        assertEquals(Tone.NORMAL, tintFrom(verified.tone, animationsOn = true, shownBefore = false))
        // Drawn again (turned on its side, or back from the overlay): already green, the tick already whole.
        assertTrue(startsFinished(animationsOn = true, shownBefore = true))
        assertEquals(Tone.SUCCESS, tintFrom(verified.tone, animationsOn = true, shownBefore = true))
        // Animations off: the final frame at once.
        assertTrue(startsFinished(animationsOn = false, shownBefore = false))
        assertEquals(Tone.SUCCESS, tintFrom(verified.tone, animationsOn = false, shownBefore = false))
    }

    /**
     * One meaning per motion: something built again for the same state (turned on its side, or back from the overlay)
     * is not news, but the same values arriving in a new state are new evidence.
     */
    @Test
    fun onlyWhatAppearsForTheFirstTimeInAStateCountsAsJustArrived() {
        val seen = Appearances()
        val verified = DockUiState.Verified(26)
        val tick = b(verified).hero
        assertTrue(seen.first(verified, tick), "the tick arrives: it draws in")
        assertFalse(seen.first(verified, tick), "built again for the same state: whole at once")
        // A centre fading out and the new one fading in are told apart by what they show.
        val fanArcs = b(DockUiState.Sending(DeviceGlyph.FAN, null)).hero
        assertTrue(seen.first(verified, fanArcs))
        assertTrue(seen.first(DockUiState.Verified(26), tick), "a second reading of 26 is new evidence")
        val sending = DockUiState.Sending(DeviceGlyph.TV, null)
        assertTrue(seen.first(sending, b(sending).hero))
        assertTrue(seen.first(sending, fanArcs), "the next plan step's arcs fade in too")
    }
}
