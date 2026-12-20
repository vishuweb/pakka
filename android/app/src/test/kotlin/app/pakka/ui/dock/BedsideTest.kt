package app.pakka.ui.dock

import app.pakka.core.input.Pick
import app.pakka.core.model.AcMode
import app.pakka.core.model.AcState
import app.pakka.core.model.FanLevel
import app.pakka.core.model.Plan
import app.pakka.core.model.PlanSource
import app.pakka.core.model.Step
import app.pakka.demo.DemoMode
import app.pakka.ui.theme.DockDimens
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Dock design A, the bedside clock (D-31). */
class BedsideTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(h: Int, m: Int) = LocalDateTime.of(2026, 12, 19, h, m).atZone(zone).toInstant().toEpochMilli()
    private val fourAm = at(4, 0)
    private val sleep26 = AcState(true, AcMode.COOL, 26, FanLevel.AUTO, swing = false, sleep = true)
    private val bedtime = Plan(listOf(Step.TvPower(false), Step.FanSpeed(2), Step.AcSet(sleep26), Step.AcOffAt(fourAm)), PlanSource.ROUTINE)

    private fun b(s: DockUiState, night: Boolean = false) = bedside(s, night, zone)

    @Test
    fun clockIsTwelveHourWithoutAmPm() {
        assertEquals("4:42", clockText(at(16, 42), zone))
        assertEquals("12:05", clockText(at(0, 5), zone))
        assertEquals("12:00", clockText(at(12, 0), zone))
        assertEquals("9:07", clockText(at(9, 7), zone))
    }

    @Test
    fun dateIsTheHindiWeekdayAndDay() {
        assertEquals("Shanivar, 19", dateText(at(10, 0), zone))   // 19 Dec 2026 is a Saturday
        assertEquals(7, BedsideCopy.WEEKDAYS.size)
    }

    @Test
    fun idleDayShowsALargeClockTheSetpointTheOffTimeAndTheButton() {
        val v = b(DockUiState.IdleDay(26, offAtMs = fourAm))
        assertEquals(ClockSize.LARGE, v.clock)
        assertTrue(v.weekday)
        assertEquals(listOf(Chip(ChipIcon.AC, "26°"), Chip(ChipIcon.CLOCK, "4 baje band", hour = 4)), v.chips)
        assertEquals(Hero.Mic(MicState.WAITING), v.hero)
        assertEquals(BedsideCopy.PRESS_THEN_SPEAK, v.caption)
        assertFalse(v.receipt)
    }

    @Test
    fun idleWithNothingConfirmedShowsNoAcChip() {
        assertEquals(emptyList(), b(DockUiState.IdleDay(null)).chips)
    }

    @Test
    fun offTimeOffTheHourShowsTheMinutes() {
        assertEquals(Chip(ChipIcon.CLOCK, "4:30 baje band", hour = 4), idleChips(24, acOff = false, at(4, 30), zone).last())
    }

    @Test
    fun anOffTimeWithNoAcChipBeforeItSaysItIsTheAc() {
        // Idle with no confirmed setting: "AC 4:30 baje band", not a bare time.
        assertEquals(Chip(ChipIcon.AC, "4:30 baje band"), idleChips(null, acOff = false, at(4, 30), zone).single())
        // A fan or TV step in the centre: the off-time is the AC's, so it is drawn as the AC.
        for (first in listOf<Step>(Step.FanSpeed(2), Step.TvPower(false))) {
            val v = b(DockUiState.WaitingYes(Plan(listOf(first, Step.AcOffAt(fourAm)), PlanSource.MODEL)))
            assertEquals(listOf(Chip(ChipIcon.AC, "4 baje band")), v.chips, "$first")
        }
    }

    @Test
    fun idleNightHasNoButtonNoWordsAndNoWeekday() {
        val v = b(DockUiState.IdleNight(24, acOff = false, offAtMs = fourAm), night = true)
        assertEquals(ClockSize.LARGE, v.clock)
        assertFalse(v.weekday)
        assertEquals(Hero.None, v.hero)
        assertNull(v.caption)
        assertEquals(listOf(Chip(ChipIcon.AC, "24°"), Chip(ChipIcon.CLOCK, "4 baje band", hour = 4)), v.chips)
    }

    @Test
    fun afterTheOffTimeTheAcChipSaysOffAndNoOffTimeIsShown() {
        val v = b(DockUiState.IdleNight(26, acOff = true, offAtMs = fourAm), night = true)
        assertEquals(listOf(Chip(ChipIcon.AC, "band", off = true)), v.chips)
    }

    @Test
    fun listeningSaysSpeakOnlyWhileTheMicIsOpen() {
        val v = b(DockUiState.Listening(4))
        assertEquals(ClockSize.SMALL, v.clock)
        assertEquals(Hero.Mic(MicState.LISTENING), v.hero)
        assertEquals(BedsideCopy.SPEAK, v.caption)
        val closed = b(DockUiState.Listening(0))
        assertEquals(Hero.Mic(MicState.THINKING), closed.hero)
        assertNull(closed.caption, "no \"Boliye\" once the mic has closed")
    }

    /** D3: the parent's own words replace "Boliye" once the recogniser hears any. */
    @Test
    fun listeningShowsTheWordsInsteadOfBoliye() {
        val v = b(DockUiState.Listening(4, "AC 24 kar do"))
        assertEquals("AC 24 kar do", v.words)
        assertNull(v.caption)
        assertEquals(Hero.Mic(MicState.LISTENING), v.hero)
        assertEquals(BedsideCopy.SPEAK, b(DockUiState.Listening(4)).caption)
        assertNull(b(DockUiState.Listening(4)).words)
    }

    @Test
    fun thinkingKeepsTheWordsHeard() {
        val v = b(DockUiState.Listening(0, "AC 24 kar do"))
        assertEquals("AC 24 kar do", v.words)
        assertEquals(Hero.Mic(MicState.THINKING), v.hero)
        assertNull(v.caption)
        assertNull(b(DockUiState.ReadBack(bedtime)).words, "the read-back replaces them")
    }

    @Test
    fun dayIdleFollowsTheSameOffRuleAsNight() {
        val v = b(DockUiState.IdleDay(null, offAtMs = fourAm, acOff = true))
        assertEquals(listOf(Chip(ChipIcon.AC, "band", off = true)), v.chips)
    }

    @Test
    fun readBackPutsTheAcInTheCentreAndTheRestInChips() {
        val v = b(DockUiState.ReadBack(bedtime))
        assertEquals(Hero.Value(DeviceGlyph.AC, 26, null), v.hero)
        assertEquals(
            listOf(
                Chip(ChipIcon.TV, "band", off = true),
                Chip(ChipIcon.FAN, "2"),
                Chip(ChipIcon.MOON, BedsideCopy.SLEEP),
                Chip(ChipIcon.CLOCK, "4 baje band", hour = 4),
            ),
            v.chips,
        )
        assertFalse(v.yes)
        assertNull(v.caption)
    }

    @Test
    fun waitingForYesShowsTheYesPillAndTheCopyDeckHint() {
        val v = b(DockUiState.WaitingYes(bedtime))
        assertTrue(v.yes)
        assertEquals("Haan ho to button phir dabaiye", v.caption)   // the copy deck's words (V02, V03)
    }

    @Test
    fun aPlanWithoutTheAcPutsItsFirstDeviceInTheCentre() {
        val v = b(DockUiState.ReadBack(Plan(listOf(Step.TvPower(false)), PlanSource.GRAMMAR)))
        assertEquals(Hero.Value(DeviceGlyph.TV, null, null, off = true), v.hero)
        assertEquals(emptyList(), v.chips)
    }

    @Test
    fun oppositeTvAndFanStepsLookDifferent() {
        fun hero(vararg s: Step) = b(DockUiState.WaitingYes(Plan(s.toList(), PlanSource.GRAMMAR))).hero
        assertEquals(Hero.Value(DeviceGlyph.TV, null, null, label = "awaaz kam"), hero(Step.TvVolume(up = false)))
        assertEquals(Hero.Value(DeviceGlyph.TV, null, null, label = "awaaz zyada"), hero(Step.TvVolume(up = true)))
        assertEquals(Hero.Value(DeviceGlyph.TV, null, null, label = "chalu"), hero(Step.TvPower(true)))
        assertEquals(Hero.Value(DeviceGlyph.TV, null, null, label = "doosra channel"), hero(Step.TvFav(2)))
        assertEquals(Hero.Value(DeviceGlyph.TV, null, null, label = "theek"), hero(Step.TvFix))
        assertEquals(Hero.Value(DeviceGlyph.FAN, null, null, label = "chalu"), hero(Step.FanPower(true)))
        assertEquals(Hero.Value(DeviceGlyph.FAN, null, null, off = true), hero(Step.FanPower(false)))
        val mixed = b(DockUiState.ReadBack(Plan(listOf(Step.TvVolume(up = false), Step.AcSet(sleep26)), PlanSource.MODEL)))
        assertEquals(listOf(Chip(ChipIcon.TV, "awaaz kam"), Chip(ChipIcon.MOON, BedsideCopy.SLEEP)), mixed.chips)
    }

    @Test
    fun thePlanShowsTheOffTimeToTheMinute() {
        val at0037 = at(0, 37) + 24 * 3_600_000L
        val v = b(DockUiState.WaitingYes(Plan(listOf(Step.AcSet(sleep26), Step.AcOffAt(at0037)), PlanSource.GRAMMAR)))
        assertEquals(Chip(ChipIcon.CLOCK, "12:37 baje band", hour = 12), v.chips.last())
        val only = b(DockUiState.WaitingYes(Plan(listOf(Step.AcOffAt(at0037)), PlanSource.GRAMMAR)))
        assertEquals(Hero.Value(DeviceGlyph.AC, null, null, label = "12:37 baje band"), only.hero)
    }

    @Test
    fun anAcOffPlanShowsTheAcAsOff() {
        val off = AcState(false, AcMode.COOL, 26, FanLevel.AUTO, swing = false, sleep = false)
        val v = b(DockUiState.ReadBack(Plan(listOf(Step.AcSet(off)), PlanSource.GRAMMAR)))
        assertEquals(Hero.Value(DeviceGlyph.AC, null, null, off = true), v.hero)
    }

    @Test
    fun pakkaOnlyForADisplayReading() {
        val verified = b(DockUiState.Verified(26))
        assertEquals(BedsideCopy.PAKKA, verified.caption)
        assertEquals(Tone.SUCCESS, verified.tone)
        assertEquals(Hero.Value(DeviceGlyph.AC, 26, StateGlyph.DISPLAY_TICK), verified.hero)
        assertTrue(verified.receipt)

        val beep = b(DockUiState.Acknowledged(26))
        assertEquals("AC ne beep kiya", beep.caption)
        assertEquals(Tone.RESULT, beep.tone)
        assertEquals(Hero.Value(DeviceGlyph.AC, 26, StateGlyph.SOUND_WAVE), beep.hero)

        for (s in listOf(
            DockUiState.Acknowledged(26), DockUiState.Acknowledged(null, DeviceGlyph.TV),
            DockUiState.SentUnconfirmed(DeviceGlyph.FAN, 2), DockUiState.Failed(DeviceGlyph.AC),
            DockUiState.Sending(DeviceGlyph.AC, 26), DockUiState.IdleDay(26), DockUiState.SetupNeeded(),
            DockUiState.PowerBack(24, at(15, 0), at(15, 0) + 30_000), DockUiState.Picking(listOf(Pick.AC, Pick.FAN)),
            DockUiState.IdleDay(26, bedtime = true),
        )) {
            assertFalse(b(s).caption.orEmpty().contains("pakka", ignoreCase = true), "$s")
            assertFalse(b(s).hint.orEmpty().contains("pakka", ignoreCase = true), "$s")
            assertTrue(b(s).tone != Tone.SUCCESS, "$s")
        }
    }

    /**
     * The truth gate every animation hangs on (motion plan): green, the display tick and "Pakka" come only from
     * Verified, a display reading, by day and at night, in every state the gallery shows.
     */
    @Test
    fun successTheTickAndPakkaComeOnlyFromVerified() {
        for ((name, s, _) in GalleryStates.all) {
            for (night in listOf(false, true)) {
                val v = b(s, night)
                val verified = s is DockUiState.Verified
                val mark = (v.hero as? Hero.Value)?.mark
                assertEquals(verified, v.tone == Tone.SUCCESS, "$name, night $night")
                assertEquals(verified, mark == StateGlyph.DISPLAY_TICK, "$name, night $night")
                assertEquals(verified, v.caption == BedsideCopy.PAKKA, "$name, night $night")
                if (v.yes) assertNull(mark, "the \"Haan\" wait shows no result glyph: $name")
            }
        }
        for (s in listOf(DockUiState.Acknowledged(26), DockUiState.SentUnconfirmed(DeviceGlyph.FAN, 2), DockUiState.Failed(DeviceGlyph.AC))) {
            for (night in listOf(false, true)) assertTrue(b(s, night).tone != Tone.SUCCESS, "$s, night $night")
        }
    }

    // ---- rows kept for what a state gains next (motion plan P1-05) ------------------------------------------------

    private val results = listOf(
        DockUiState.Acknowledged(26), DockUiState.Acknowledged(null, DeviceGlyph.TV), DockUiState.Verified(26),
        DockUiState.SentUnconfirmed(DeviceGlyph.FAN, 2), DockUiState.Failed(DeviceGlyph.AC),
    )
    private val sending = listOf(
        DockUiState.Sending(DeviceGlyph.AC, 26), DockUiState.Sending(DeviceGlyph.AC_OFF, null), DockUiState.Sending(DeviceGlyph.FAN, null),
        DockUiState.Sending(DeviceGlyph.TV, null),
    )

    @Test
    fun fromSendingOnTheResultLineAndTheReceiptRowAreKept() {
        for (night in listOf(false, true)) {
            for (s in sending + results) {
                val r = b(s, night).reserve
                assertTrue(r.receipt, "$s keeps the receipt row")
                assertTrue(r.resultLine, "$s keeps a line at the size of \"Pakka\"")
                assertFalse(r.yes, "$s keeps no \"Haan\" row")
                assertFalse(r.mark)
                assertFalse(r.words)
            }
            // So the value has the same box in Sending and in every result: it never jumps or shrinks at the result.
            for (s in results) assertEquals(b(DockUiState.Sending(DeviceGlyph.AC, 26), night).reserve, b(s, night).reserve, "$s")
        }
    }

    @Test
    fun theReadBackKeepsTheRoomTheYesWaitFills() {
        for (night in listOf(false, true)) {
            for (s in listOf(DockUiState.ReadBack(bedtime), DockUiState.WaitingYes(bedtime))) {
                val r = b(s, night).reserve
                assertTrue(r.yes, "$s keeps the pill and its hint")
                assertTrue(r.mark, "$s keeps a place for the IR arcs beside the device")
                assertFalse(r.resultLine)
                assertFalse(r.words)
            }
            assertEquals(b(DockUiState.ReadBack(bedtime), night).reserve, b(DockUiState.WaitingYes(bedtime), night).reserve)
        }
    }

    @Test
    fun listeningKeepsTheLineUnderTheButtonAtTheWordsLargestSize() {
        for (s in listOf(DockUiState.Listening(4), DockUiState.Listening(4, "AC 24 kar do"), DockUiState.Listening(0), DockUiState.Listening(0, "AC"))) {
            val r = b(s).reserve
            assertTrue(r.words, "$s")
            assertFalse(r.yes || r.resultLine || r.receipt || r.mark, "$s")
        }
    }

    /** The "Haan" row is kept only while a yes is asked for, so it never suggests one anywhere else. */
    @Test
    fun onlyTheReadBackAndTheYesWaitKeepTheYesRow() {
        for ((name, s, night) in GalleryStates.all) {
            val keeps = b(s, night).reserve.yes
            assertEquals(s is DockUiState.ReadBack || s is DockUiState.WaitingYes, keeps, name)
        }
        for (s in listOf(DockUiState.IdleDay(26), DockUiState.IdleNight(26, acOff = false), DockUiState.Chup, DockUiState.SetupNeeded())) {
            assertEquals(Reserve(), b(s).reserve, "$s")
        }
    }

    /** D-32: only the result states take the night's brighter result colour; questions and idle stay the dim red. */
    @Test
    fun onlyResultsUseAResultTone() {
        for (s in listOf(DockUiState.Acknowledged(26), DockUiState.Acknowledged(null, DeviceGlyph.TV), DockUiState.SentUnconfirmed(DeviceGlyph.FAN, 2))) {
            assertEquals(Tone.RESULT, b(s).tone, "$s")
            assertEquals(Tone.RESULT, b(s, night = true).tone, "$s at night")
        }
        assertEquals(Tone.SUCCESS, b(DockUiState.Verified(26)).tone)
        assertEquals(Tone.FAULT, b(DockUiState.Failed(DeviceGlyph.AC)).tone)
        for (s in listOf(
            DockUiState.IdleDay(26), DockUiState.IdleNight(26, acOff = false), DockUiState.Listening(4), DockUiState.Listening(0),
            DockUiState.ReadBack(bedtime), DockUiState.WaitingYes(bedtime), DockUiState.Sending(DeviceGlyph.AC, 26),
            DockUiState.SetupNeeded(),
        )) {
            assertEquals(Tone.NORMAL, b(s).tone, "$s")
        }
    }

    @Test
    fun tvHeardBySoundShowsNoNumber() {
        val v = b(DockUiState.Acknowledged(null, DeviceGlyph.TV))
        assertEquals(Hero.Value(DeviceGlyph.TV, null, StateGlyph.SOUND_WAVE), v.hero)
        assertEquals(BedsideCopy.TV_SOUND, v.caption)
    }

    @Test
    fun sentShowsTheArrowAndSaysSent() {
        val v = b(DockUiState.SentUnconfirmed(DeviceGlyph.FAN, 2))
        assertEquals(Hero.Value(DeviceGlyph.FAN, 2, StateGlyph.OUTLINED_ARROW), v.hero)
        assertEquals("Bheja hai", v.caption)
    }

    @Test
    fun failureShowsTheCrossAndNoNumber() {
        val v = b(DockUiState.Failed(DeviceGlyph.AC), night = true)
        assertEquals(Hero.Value(DeviceGlyph.AC, null, StateGlyph.CROSS), v.hero)
        assertEquals("AC ne jawab nahi diya", v.caption)
        assertEquals(Tone.FAULT, v.tone)
    }

    /** D6: a failure offers 'Phir se' and the remote, still with the cross, the fault colour and no number. */
    @Test
    fun failureOffersPhirSeAndTheRemoteButNoNumber() {
        for (night in listOf(false, true)) {
            val v = b(DockUiState.Failed(DeviceGlyph.AC), night)
            assertTrue(v.retry, "night $night")
            assertEquals("Remote se kar lijiye", v.hint)
            assertEquals("AC ne jawab nahi diya", v.caption)
            assertEquals(Tone.FAULT, v.tone)
            assertEquals(Hero.Value(DeviceGlyph.AC, null, StateGlyph.CROSS), v.hero)
            for (w in listOfNotNull(v.caption, v.hint, BedsideCopy.AGAIN)) assertFalse(w.contains("pakka", ignoreCase = true), w)
        }
        for ((name, s, night) in GalleryStates.all) {
            if (s !is DockUiState.Failed) assertFalse(b(s, night).retry, name)
        }
    }

    /** D10: the AC and the setting it will get inside a countdown to the resend, and how to stop it; not a result. */
    @Test
    fun powerBackShowsTheAcTheCountdownAndHowToStopIt() {
        val from = at(15, 0)
        val until = from + 30_000
        for (night in listOf(false, true)) {
            val v = b(DockUiState.PowerBack(24, from, until), night)
            assertEquals(Hero.Countdown(DeviceGlyph.AC, 24, from, until), v.hero)
            assertEquals(BedsideCopy.POWER_BACK, v.caption)
            assertEquals(BedsideCopy.STOP_HINT, v.hint)
            assertEquals(Tone.NORMAL, v.tone)
            assertEquals(ClockSize.SMALL, v.clock)
            assertFalse(v.receipt)
            assertFalse(v.retry)
            assertFalse(v.burnIn, "up for 30 s at most")
        }
        assertEquals("Bijli aayi · AC wapas chalega", BedsideCopy.POWER_BACK)
        assertEquals("Rokna ho to dabaiye", BedsideCopy.STOP_HINT)
    }

    /** D10: the ring shows whole seconds left of the real window, so it steps once a second and needs no animation. */
    @Test
    fun theCountdownDrainsInWholeSeconds() {
        val from = 100_000L
        val until = from + 30_000
        assertEquals(1f, countdownLeft(from, from, until), 0.0001f)
        assertEquals(20f / 30f, countdownLeft(from + 10_000, from, until), 0.0001f)
        assertEquals(21f / 30f, countdownLeft(from + 9_001, from, until), 0.0001f, "a part second counts as a whole one")
        assertEquals(1f / 30f, countdownLeft(from + 29_500, from, until), 0.0001f)
        assertEquals(0f, countdownLeft(until, from, until))
        assertEquals(0f, countdownLeft(until + 5_000, from, until))
        assertEquals(1f, countdownLeft(from - 2_000, from, until), 0.0001f, "never more than full")
        assertEquals(0f, countdownLeft(from, from, from))
        assertEquals(0f, countdownLeft(from, from, from - 1))
    }

    /** D5: each device set up as a picture with its name, under "Tasveer chhuiye"; no number, no receipt. */
    @Test
    fun thePicturesShowEachPairedDeviceWithItsName() {
        val all = listOf(Pick.AC, Pick.FAN, Pick.TV)
        for (night in listOf(false, true)) {
            val v = b(DockUiState.Picking(all), night)
            assertEquals(Hero.Pick(all), v.hero)
            assertEquals("Tasveer chhuiye", v.caption)
            assertEquals(ClockSize.SMALL, v.clock)
            assertEquals(Tone.NORMAL, v.tone)
            assertFalse(v.receipt)
            assertFalse(v.retry)
            assertTrue(v.chips.isEmpty())
        }
        assertEquals(listOf("AC", "Pankha", "TV"), all.map(BedsideCopy::pickName))
        assertEquals(Hero.Pick(listOf(Pick.AC, Pick.TV)), b(DockUiState.Picking(listOf(Pick.AC, Pick.TV))).hero)
    }

    @Test
    fun sendingAnAcOffShowsTheAcAsOff() {
        assertEquals(Hero.Value(DeviceGlyph.AC, null, StateGlyph.IR_ARCS, off = true), b(DockUiState.Sending(DeviceGlyph.AC_OFF, null)).hero)
    }

    /** S7-1: an off's results show "band" under the AC, in the same place as its Sending, with the result's words. */
    @Test
    fun anAcOffsResultsSayBandWhereTheSendingDid() {
        val sending = b(DockUiState.Sending(DeviceGlyph.AC_OFF, null))
        val beeped = b(DockUiState.Acknowledged(null, DeviceGlyph.AC_OFF))
        val sent = b(DockUiState.SentUnconfirmed(DeviceGlyph.AC_OFF, null))
        assertEquals(Hero.Value(DeviceGlyph.AC, null, StateGlyph.SOUND_WAVE, off = true), beeped.hero)
        assertEquals(Hero.Value(DeviceGlyph.AC, null, StateGlyph.OUTLINED_ARROW, off = true), sent.hero)
        for (v in listOf(beeped, sent)) {
            assertEquals("band", BedsideSizes.valueText(v.hero as Hero.Value))
            assertEquals(heroKey(sending), heroKey(v), "the hero doesn't move when the result comes")
            assertEquals(Tone.RESULT, v.tone)
        }
        assertEquals(BedsideCopy.beeped(DeviceGlyph.AC), beeped.caption)
        assertEquals(BedsideCopy.SENT, sent.caption)
    }

    @Test
    fun chupDrawsNothing() {
        val v = b(DockUiState.Chup)
        assertEquals(ClockSize.NONE, v.clock)
        assertEquals(Hero.None, v.hero)
        assertTrue(v.chips.isEmpty())
        assertNull(v.caption)
    }

    @Test
    fun setupNeededShowsTheCodeAndTheCopyDeckLine() {
        val v = b(DockUiState.SetupNeeded("https://pakka.invalid/setup"))
        assertEquals(Hero.Qr("https://pakka.invalid/setup"), v.hero)
        assertEquals(BedsideCopy.SETUP, v.caption)
    }

    /** D9: with no setup link the centre is the phone with the wrench, and the copy deck's line under it. */
    @Test
    fun setupNeededWithoutACodeShowsThePhoneAndTheLine() {
        for (night in listOf(false, true)) {
            val v = b(DockUiState.SetupNeeded(), night)
            assertEquals(Hero.Value(DeviceGlyph.PHONE_WRENCH, null, null), v.hero)
            assertEquals(BedsideCopy.SETUP, v.caption)
            assertEquals(ClockSize.SMALL, v.clock)
            assertFalse(v.receipt)
        }
    }

    /**
     * Screens that can stay up all day move a step each minute so nothing burns into the panel: the idle clock, and
     * the setup screen, which is the daytime idle dock while nothing is set up (D9). Short-lived screens stay still.
     */
    @Test
    fun screensThatCanStayAllDayMoveAgainstBurnIn() {
        for (night in listOf(false, true)) {
            assertTrue(b(DockUiState.IdleDay(26), night).burnIn)
            assertTrue(b(DockUiState.IdleNight(26, acOff = false), night).burnIn)
            assertTrue(b(DockUiState.SetupNeeded(), night).burnIn, "setup needed at night $night")
            assertTrue(b(DockUiState.SetupNeeded("https://pakka.invalid/setup"), night).burnIn)
        }
        for (s in listOf(
            DockUiState.Listening(4), DockUiState.Listening(0, "AC 24"), DockUiState.ReadBack(bedtime), DockUiState.WaitingYes(bedtime),
            DockUiState.Sending(DeviceGlyph.AC, 26), DockUiState.Acknowledged(26), DockUiState.Verified(26),
            DockUiState.SentUnconfirmed(DeviceGlyph.FAN, 2), DockUiState.Failed(DeviceGlyph.AC), DockUiState.Chup,
        )) {
            assertFalse(b(s).burnIn, "$s")
        }
    }

    @Test
    fun burnInVisitsNinePositionsWithinOneStep() {
        val seen = (0L until 9L).map(::burnInStep).toSet()
        assertEquals(9, seen.size)
        assertTrue(seen.all { (x, y) -> x in -1..1 && y in -1..1 })
        assertEquals(burnInStep(0), burnInStep(9))
        assertEquals(burnInStep(-1), burnInStep(8))
    }

    @Test
    fun noLineUsesAGenderedVerb() {
        val words = listOf(
            BedsideCopy.PRESS_THEN_SPEAK, BedsideCopy.SPEAK, BedsideCopy.YES_HINT, BedsideCopy.SENT, BedsideCopy.TV_SOUND, BedsideCopy.SETUP,
            BedsideCopy.AGAIN, BedsideCopy.REMOTE, BedsideCopy.POWER_BACK, BedsideCopy.STOP_HINT, BedsideCopy.PICK,
            BedsideCopy.BEDTIME,
        ) + DeviceGlyph.entries.map(BedsideCopy::noAnswer) + DeviceGlyph.entries.map(BedsideCopy::beeped)
        for (w in words) assertFalse(Regex("\\b(raha|rahi) (hoon|hun|hu)\\b", RegexOption.IGNORE_CASE).containsMatchIn(w), w)
    }

    // ---- sizes (BedsideSizes): what must fit on a real phone ----------------------------------------------------

    private val portraitW = 55.6f   // the realme upright, inside the dock's margins
    private val portraitH = 140.7f
    private val landW = 140.7f      // on its side
    private val landH = 55.6f
    private val demoPill = 10.7f

    @Test
    fun theUnpluggedDemoPillStaysOnOneLine() {
        // A wrapped pill would grow taller and move the dock under it, and the pill never moves anything.
        val words = listOf(DemoMode.VIRTUAL_AC, DemoMode.UNPLUGGED)
        val upright = BedsideSizes.demoPillWidthMm(words)
        assertTrue(upright <= portraitW, "upright the unplugged pill needs $upright of $portraitW mm")
        val side = BedsideSizes.demoPillWidthMm(words + DemoMode.SIMULATED)
        assertTrue(side <= landW, "on its side, with the result inline, it needs $side of $landW mm")
    }

    @Test
    fun theWidestTimeFitsTheClockWidth() {
        assertTrue(BedsideSizes.CLOCK_WIDTH_EM >= 2.35f, "\"10:00\" is 2.35 em in Mukta Medium")
    }

    @Test
    fun theIdleDayFitsUprightWithTheDemoPill() {
        val v = b(DockUiState.IdleDay(26, offAtMs = fourAm))
        val h = portraitH - demoPill
        val disc = BedsideSizes.discMm(MicState.WAITING, portraitW, h)
        val clock = BedsideSizes.idleClockMm(v, portraitW, h, BedsideSizes.CLOCK_MAX_PORTRAIT_MM, disc)
        val used = clock + BedsideSizes.WEEKDAY_MM * BedsideSizes.LINE + BedsideSizes.GAP_MM + BedsideSizes.chipsHeightMm(v.chips, portraitW) +
            2 * BedsideSizes.GAP_MM + disc + 3f + BedsideSizes.captionHeightMm()
        assertTrue(used <= h, "idle needs $used of $h mm")
        assertTrue(clock * BedsideSizes.CLOCK_WIDTH_EM <= portraitW + 0.01f)
    }

    // ---- D11: the bedtime tile ---------------------------------------------------------------------------------

    /** From the family's evening start until night mode (20:00 to 22:00 by default), only when switched on. */
    @Test
    fun bedtimeTileShowsFromTheEveningUntilNight() {
        val eight = LocalTime.of(20, 0)
        fun shown(t: LocalTime, on: Boolean = true, canRun: Boolean = true, night: Boolean = false, from: LocalTime = eight) =
            bedtimeTileShown(on, canRun, night, t, from)
        assertFalse(shown(LocalTime.of(19, 59)))
        assertTrue(shown(LocalTime.of(20, 0)))
        assertTrue(shown(LocalTime.of(21, 59)))
        assertFalse(shown(LocalTime.of(22, 0), night = true), "night idle has no button (D-31)")
        assertFalse(shown(LocalTime.of(20, 30), on = false), "off by default")
        assertFalse(shown(LocalTime.of(20, 30), canRun = false), "nothing set up")
        assertFalse(shown(LocalTime.of(15, 0)))
        assertFalse(shown(LocalTime.of(20, 30), from = LocalTime.of(21, 0)), "the family's evening start moves it")
        assertTrue(shown(LocalTime.of(21, 0), from = LocalTime.of(21, 0)))
    }

    @Test
    fun onlyTheDayIdleCarriesTheTile() {
        assertTrue(b(DockUiState.IdleDay(26, bedtime = true)).bedtime)
        assertFalse(b(DockUiState.IdleDay(26)).bedtime)
        for ((name, s, night) in GalleryStates.all) {
            if (s is DockUiState.IdleDay && s.bedtime) continue
            assertFalse(b(s, night).bedtime, name)
        }
    }

    @Test
    fun theBedtimeTileFitsUprightWithTheDemoPill() {
        val v = b(DockUiState.IdleDay(26, offAtMs = fourAm, bedtime = true))
        val h = portraitH - demoPill
        val disc = BedsideSizes.discMm(MicState.WAITING, portraitW, h)
        val clock = BedsideSizes.idleClockMm(v, portraitW, h, BedsideSizes.CLOCK_MAX_PORTRAIT_MM, disc, BedsideSizes.TILE_MM)
        val used = clock + BedsideSizes.WEEKDAY_MM * BedsideSizes.LINE + BedsideSizes.GAP_MM + BedsideSizes.chipsHeightMm(v.chips, portraitW) +
            BedsideSizes.GAP_MM + BedsideSizes.TILE_MM + 2 * BedsideSizes.GAP_MM + disc + 3f + BedsideSizes.captionHeightMm()
        assertTrue(used <= h, "idle with the tile needs $used of $h mm")
        assertTrue(clock * BedsideSizes.CLOCK_WIDTH_EM <= portraitW + 0.01f)
    }

    @Test
    fun onItsSideTheTileLeavesTheButtonAtLeast17mm() {
        val col = landW / 2
        assertTrue(BedsideSizes.sideDiscMm(MicState.WAITING, col, landH - demoPill, tile = true) >= 17f)
        assertEquals(BedsideSizes.DISC_MM, BedsideSizes.sideDiscMm(MicState.WAITING, col, landH, tile = true))
        assertEquals(BedsideSizes.DISC_MM, BedsideSizes.sideDiscMm(MicState.WAITING, col, landH - demoPill, tile = false))
    }

    @Test
    fun theTileIsNarrowerThanTheScreen() {
        assertTrue(BedsideSizes.tileWidthMm() <= portraitW, "${BedsideSizes.tileWidthMm()} mm")
        assertTrue(BedsideSizes.tileWidthMm() <= landW / 2)
        assertEquals("Sone ka time", BedsideCopy.BEDTIME)
    }

    @Test
    fun theIdleClockFitsOnItsSideEvenWithTheDemoPill() {
        for (h in listOf(landH, landH - demoPill)) {
            val v = b(DockUiState.IdleDay(26, offAtMs = fourAm))
            val col = landW / 2
            val clock = BedsideSizes.idleClockMm(v, col, h, BedsideSizes.CLOCK_MAX_LANDSCAPE_MM, null)
            val used = clock + BedsideSizes.WEEKDAY_MM * BedsideSizes.LINE + BedsideSizes.GAP_MM + BedsideSizes.chipsHeightMm(v.chips, col)
            assertTrue(used <= h, "landscape idle needs $used of $h mm")
            val night = b(DockUiState.IdleNight(26, acOff = false, offAtMs = fourAm), night = true)
            val nc = BedsideSizes.idleClockMm(night, landW, h, BedsideSizes.CLOCK_MAX_LANDSCAPE_MM, null)
            assertTrue(nc + BedsideSizes.GAP_MM + BedsideSizes.chipsHeightMm(night.chips, landW) <= h)
        }
    }

    @Test
    fun theBedtimeYesScreenLeavesRoomForTheValue() {
        // The read-back keeps the same rows (P1-05), so this is its box too.
        for (s in listOf(DockUiState.ReadBack(bedtime), DockUiState.WaitingYes(bedtime))) {
            val v = b(s)
            assertTrue(v.reserve.yes)
            val fixed = BedsideSizes.SMALL_CLOCK_MM + 2f + 3f + BedsideSizes.chipsHeightMm(v.chips, portraitW) + BedsideSizes.yesBlockMm()
            assertEquals(
                BedsideSizes.GAP_MM + BedsideSizes.YES_PILL_MM + 3f + 2 * BedsideSizes.captionHeightMm() + 3f + BedsideSizes.SAY_AGAIN_MM,
                BedsideSizes.yesBlockMm(), 0.001f, "the hint may wrap to two lines, and 'Phir boliye' goes under it",
            )
            assertTrue(BedsideSizes.SAY_AGAIN_MM >= 7.6f, "'Phir boliye' is at least 48 dp tall")
            val box = portraitH - demoPill - fixed
            val hero = v.hero as Hero.Value
            val text = BedsideSizes.valueText(hero)!!
            val glyph = BedsideSizes.glyphMm(text, portraitW, box)
            val size = BedsideSizes.valueTextMm(text, portraitW, box, glyph)
            assertTrue(box > 20f, "the value gets $box mm")
            assertTrue(glyph + 2f + size <= box + 0.01f)
            assertTrue(size >= 15f, "26° stays big: $size mm")
            // The empty place kept for the IR arcs fits beside the device.
            assertTrue(glyph * 2.3f <= portraitW, "device, gap and mark slot in $portraitW mm")
        }
    }

    /** Sending and its result keep the same rows (P1-05), so the value's box, and so its size, is the same in both. */
    @Test
    fun sendingAndItsResultGiveTheValueTheSameBigBox() {
        val demoLine = BedsideSizes.demoResultLineMm()
        for (demo in listOf(false, true)) {
            // Upright: the small clock, then the value, the result line and the receipt row; with the demo pill and the
            // "Simulated result" line under the result's words kept too (S7-4).
            val up = portraitH - (if (demo) demoPill + demoLine else 0f) - BedsideSizes.SMALL_CLOCK_MM - 2f -
                BedsideSizes.resultLineMm() - BedsideSizes.RECEIPT_ROW_MM
            // On its side the value has the right half's full height above the receipt row.
            val side = landH - (if (demo) demoPill else 0f) - BedsideSizes.RECEIPT_ROW_MM
            for ((w, h) in listOf(portraitW to up, landW / 2 to side)) {
                for (s in listOf(DockUiState.Sending(DeviceGlyph.AC, 26), DockUiState.Verified(26), DockUiState.Acknowledged(26))) {
                    val text = BedsideSizes.valueText(b(s).hero as Hero.Value)!!
                    val glyph = BedsideSizes.glyphMm(text, w, h)
                    val size = BedsideSizes.valueTextMm(text, w, h, glyph)
                    assertTrue(size >= 20f, "$s in $w x $h mm, demo $demo: $size mm")
                    assertTrue(glyph + 2f + size <= h + 0.01f)
                }
            }
            // On its side the result's words sit under the small clock, in the left half.
            assertTrue(9f + BedsideSizes.resultLineMm() <= side, "the small clock and \"Pakka\" fit in the left half")
        }
        assertEquals(3f + 9f * BedsideSizes.LINE, BedsideSizes.resultLineMm(), 0.001f)
        assertEquals(2f + 4.2f * BedsideSizes.LINE, BedsideSizes.RECEIPT_ROW_MM, 0.001f)
    }

    /**
     * D6: upright the small clock, the device and its cross, the fault line, the 'Phir se' pill and the remote line fit
     * above the receipt with the demo pill; on its side the clock, the fault line and the remote line fit the left half,
     * and the device keeps at least 12 mm above the pill in the right half.
     */
    @Test
    fun thePhirSeScreenFitsUprightAndOnItsSide() {
        val v = b(DockUiState.Failed(DeviceGlyph.AC))
        val hero = v.hero as Hero.Value
        assertEquals(2f * 3f + 8f * BedsideSizes.LINE, BedsideSizes.RETRY_PILL_MM, 0.001f)
        val demoLine = BedsideSizes.demoResultLineMm()
        val up = portraitH - demoPill - demoLine - BedsideSizes.SMALL_CLOCK_MM - 2f - BedsideSizes.resultLineMm() -
            BedsideSizes.GAP_MM - BedsideSizes.RETRY_PILL_MM - BedsideSizes.hintMm() - BedsideSizes.RECEIPT_ROW_MM
        val glyph = BedsideSizes.glyphMm(BedsideSizes.valueText(hero), portraitW, up)
        assertTrue(glyph >= 20f, "upright the device and its cross get $glyph mm of $up")
        assertTrue(glyph <= up)

        val side = landH - demoPill - BedsideSizes.RECEIPT_ROW_MM
        assertTrue(side >= 35.9f && side <= 36f, "$side")
        // The fault line and the remote line share the line kept for the result's words.
        val words = maxOf(BedsideSizes.resultLineMm(), BedsideSizes.CAPTION_GAP_MM + BedsideSizes.captionHeightMm() + BedsideSizes.hintMm())
        assertTrue(9f + words <= side, "the left half needs ${9f + words} of $side mm")
        val right = BedsideSizes.glyphMm(null, landW / 2, side - BedsideSizes.GAP_MM - BedsideSizes.RETRY_PILL_MM)
        assertTrue(right >= 12f, "on its side the device gets $right mm above the pill")
        val pill = BedsideSizes.retryPillWidthMm()
        assertTrue(pill <= portraitW, "the pill needs $pill of $portraitW mm")
        assertTrue(pill >= 40f, "one big target: $pill mm wide")
    }

    /**
     * D10: upright with the demo pill, the small clock, the countdown ring, its words and the stop line fit, with the ring
     * at least 25 mm; on its side the clock, the words and the stop line fit the left half.
     */
    @Test
    fun thePowerBackScreenFitsUprightAndOnItsSide() {
        val v = b(DockUiState.PowerBack(24, at(15, 0), at(15, 0) + 30_000))
        fun lines(t: String, w: Float) = Math.ceil((BedsideSizes.widthEm(t, semibold = false) * BedsideSizes.CAPTION_MM / w).toDouble()).toInt()
        val caption = v.caption!!
        val hint = v.hint!!
        assertEquals(1, lines(hint, portraitW), "the stop line stays on one line upright")
        val upWords = BedsideSizes.CAPTION_GAP_MM + lines(caption, portraitW) * BedsideSizes.captionHeightMm() + BedsideSizes.hintMm()
        val box = portraitH - demoPill - BedsideSizes.SMALL_CLOCK_MM - 2f - upWords
        val ring = BedsideSizes.discMm(MicState.LISTENING, portraitW, box)
        assertTrue(ring >= 25f, "upright the ring gets $ring mm of $box")
        val h = landH - demoPill
        val col = landW / 2
        val left = 9f + BedsideSizes.CAPTION_GAP_MM + lines(caption, col) * BedsideSizes.captionHeightMm() +
            BedsideSizes.HINT_GAP_MM + lines(hint, col) * BedsideSizes.captionHeightMm()
        assertTrue(left <= h, "on its side the left half needs $left of $h mm")
        assertTrue(BedsideSizes.discMm(MicState.LISTENING, col, h) >= 25f)
    }

    /**
     * D5: three pictures upright on the realme are each at least 30 mm tall; on its side with the demo pill each is at
     * least 40 mm wide and 20 mm tall. Either way they start below the top corners, where a 3 s hold opens Settings
     * (O2): upright under the small clock and a gap, on its side under a row with the small clock and the words.
     */
    @Test
    fun thePicturesAreBigUprightAndOnItsSide() {
        val up = portraitH - demoPill
        val above = BedsideSizes.SMALL_CLOCK_MM + 2f + BedsideSizes.GAP_MM
        assertTrue(DockDimens.MARGIN_TOP_MM + above > SettingsHold.CORNER_MM, "upright the pictures start below the corners")
        val upBox = up - above - BedsideSizes.CAPTION_GAP_MM - BedsideSizes.captionHeightMm()
        val (uw, uh) = BedsideSizes.pickTileMm(3, portraitW, upBox, portrait = true)
        assertEquals(portraitW, uw, 0.001f)
        assertTrue(uh >= 30f, "upright each picture is $uh mm tall")
        assertTrue(3 * uh + 2 * BedsideSizes.GAP_MM <= upBox + 0.01f)
        val side = landH - demoPill
        val top = BedsideSizes.pickTopRowMm()
        assertTrue(DockDimens.MARGIN_TOP_MM + top + BedsideSizes.GAP_MM > SettingsHold.CORNER_MM, "on its side too")
        val sideBox = side - top - BedsideSizes.GAP_MM
        val (sw, sh) = BedsideSizes.pickTileMm(3, landW, sideBox, portrait = false)
        assertTrue(sw >= 40f, "on its side each picture is $sw mm wide")
        assertTrue(sh >= 20f, "and $sh mm tall")
        assertTrue(3 * sw + 2 * BedsideSizes.GAP_MM <= landW + 0.01f)
        val (two, _) = BedsideSizes.pickTileMm(2, landW, sideBox, portrait = false)
        assertTrue(two <= 50f, "two pictures stay picture-sized: $two mm")
        for ((w, h) in listOf(uw to uh, sw to sh)) {
            assertTrue(BedsideSizes.pickGlyphMm(w, h) <= 18f && BedsideSizes.pickGlyphMm(w, h) >= 8f)
            assertTrue(BedsideSizes.pickGlyphMm(w, h) + 1f + BedsideSizes.pickLabelMm(h) * BedsideSizes.LINE <= h, "$w x $h")
        }
    }

    /**
     * As Sending arrives the plan's rows fade out in their own room for 150 ms (P1-08). The receipt row, and upright in
     * the demo the "Simulated result" line, are kept only once they have gone, so during the fade the value keeps the
     * yes wait's box, then grows once: it never shrinks on the way, and on its side the chips still fit their row.
     */
    @Test
    fun asSendingArrivesTheValueNeverShrinksWhileThePlanRowsFade() {
        val yes = b(DockUiState.WaitingYes(bedtime))
        val sending = b(DockUiState.Sending(DeviceGlyph.AC, 26))
        // The value's box for a frame showing [v], with the plan's rows still there or not. Upright in the demo the
        // "Simulated result" line is under the result's words, in the place the plan's rows share (S7-4).
        fun upright(v: BedsideView, planShown: Boolean, demo: Boolean): Float {
            val bottom = keepsReceiptRow(v, planShown)
            val plan = if (planShown) 3f + BedsideSizes.chipsHeightMm(yes.chips, portraitW) + BedsideSizes.yesBlockMm() else 0f
            val result = if (v.reserve.resultLine) BedsideSizes.resultLineMm() + (if (demo) BedsideSizes.demoResultLineMm() else 0f) else 0f
            return portraitH - (if (demo) demoPill else 0f) - BedsideSizes.SMALL_CLOCK_MM - 2f -
                maxOf(plan, result) - (if (bottom) BedsideSizes.RECEIPT_ROW_MM else 0f)
        }
        fun side(v: BedsideView, planShown: Boolean, demo: Boolean): Float =
            landH - (if (demo) demoPill else 0f) - (if (keepsReceiptRow(v, planShown)) BedsideSizes.RECEIPT_ROW_MM else 0f) -
                (if (planShown) 3f + BedsideSizes.YES_PILL_MM else 0f)
        fun size(w: Float, h: Float) = BedsideSizes.valueTextMm("26°", w, h, BedsideSizes.glyphMm("26°", w, h))
        for (demo in listOf(false, true)) {
            val up = listOf(upright(yes, true, demo), upright(sending, true, demo), upright(sending, false, demo))
            val side = listOf(side(yes, true, demo), side(sending, true, demo), side(sending, false, demo))
            for ((w, boxes) in listOf(portraitW to up, landW / 2 to side)) {
                val (waiting, fading, after) = boxes
                assertEquals(waiting, fading, 0.001f, "the value keeps its box while the rows fade, $w mm wide, demo $demo")
                assertTrue(after >= waiting, "then it only grows: $waiting -> $after mm, demo $demo")
                assertTrue(size(w, after) >= size(w, waiting), "demo $demo")
            }
            assertTrue(BedsideSizes.chipsHeightMm(yes.chips, landW / 2) <= side[1], "on its side the fading chips fit, demo $demo")
        }
    }

    /** The line under the listening button is kept at the words' largest size, so the button never moves or shrinks. */
    @Test
    fun theListeningButtonKeepsItsSizeWhenWordsArrive() {
        val line = BedsideSizes.wordsLineMm()
        assertEquals(3f + BedsideSizes.LIVE_MAX_MM * BedsideSizes.LINE, line, 0.001f)
        assertTrue(line >= 3f + BedsideSizes.captionHeightMm(), "\"Boliye\" fits the same line")
        for (h in listOf(landH, landH - demoPill)) {
            val disc = BedsideSizes.discMm(MicState.LISTENING, landW / 2, h - line)
            assertTrue(disc >= BedsideSizes.DISC_MM, "on its side, h = $h: $disc mm is no smaller than the idle button")
        }
        val upright = BedsideSizes.discMm(MicState.LISTENING, portraitW, portraitH - demoPill - BedsideSizes.SMALL_CLOCK_MM - 2f - line)
        assertTrue(upright >= BedsideSizes.DISC_MM, "upright: $upright mm")
    }

    @Test
    fun aValueNeverOutgrowsItsBox() {
        for ((w, h) in listOf(55.6f to 20f, 70f to 30f, 70f to 12f, 30f to 60f)) {
            for (text in listOf("26°", "band", "awaaz zyada", "12:37 baje band")) {
                val g = BedsideSizes.glyphMm(text, w, h)
                val size = BedsideSizes.valueTextMm(text, w, h, g)
                assertTrue(g + 2f + size <= h + 0.01f || size == 0f, "$text in $w x $h")
                assertTrue(size * BedsideSizes.textWidthEm(text) <= w + 0.01f, "$text in $w x $h")
            }
        }
    }

    @Test
    fun chipsWrapLikeFlowRow() {
        val chips = b(DockUiState.WaitingYes(bedtime)).chips
        assertEquals(4, chips.size)
        assertTrue(BedsideSizes.chipRows(chips, portraitW) in 2..3)
        assertEquals(0, BedsideSizes.chipRows(emptyList(), portraitW))
        assertEquals(1, BedsideSizes.chipRows(chips.take(1), 10f), "one chip is one row even when it is wider")
    }

    @Test
    fun onItsSideTheYesScreenKeepsTheValueReadable() {
        val v = b(DockUiState.WaitingYes(bedtime))
        for (h in listOf(landH, landH - demoPill)) {
            // "Haan" and its line run along the bottom; the read-back keeps the same row (P1-05).
            val row = h - 3f - BedsideSizes.YES_PILL_MM
            val col = landW / 2
            assertTrue(BedsideSizes.chipsHeightMm(v.chips, col) <= row, "the plan's chips fit beside the value")
            val text = BedsideSizes.valueText(v.hero as Hero.Value)!!
            val glyph = BedsideSizes.glyphMm(text, col, row)
            val size = BedsideSizes.valueTextMm(text, col, row, glyph)
            assertTrue(size >= 12f, "26 degree on its side with h = $h: $size mm")
        }
    }

    @Test
    fun liveWordsStayOnOneLine() {
        for (w in listOf(portraitW, landW / 2)) {
            for (text in listOf("AC", "AC 24 kar do", "Sone ja rahi hoon", "TV ki awaaz kam kar do")) {
                val (line, size) = BedsideSizes.liveLine(text, w)
                if (text.length <= 17) assertEquals(text, line, "$text fits whole in $w mm")
                else assertTrue(line == text || line.startsWith("… ") && text.endsWith(line.removePrefix("… ")), "$text -> $line")
                assertTrue(size in BedsideSizes.LIVE_MIN_MM..BedsideSizes.LIVE_MAX_MM, "$text: $size mm")
                assertTrue(BedsideSizes.widthEm(line, semibold = true) * size <= 0.92f * w + 0.01f, "$text in $w mm")
            }
            val long = "AC 24 kar do TV ki awaaz kam kar do pankha band"   // 12 words
            val (line, size) = BedsideSizes.liveLine(long, w)
            assertTrue(line.startsWith("…"), line)
            assertTrue(line.endsWith("band"), line)
            assertEquals(BedsideSizes.LIVE_MIN_MM, size)
            assertTrue(BedsideSizes.widthEm(line, semibold = true) * size <= 0.92f * w + 0.01f, "$line in $w mm")
        }
        assertEquals(BedsideSizes.LIVE_MAX_MM, BedsideSizes.liveLine("AC", portraitW).second, "short words stay at 9 mm")
    }

    @Test
    fun onItsSideADemoResultKeepsItsValueBig() {
        // The demo pill takes one line on its side (label inside), the receipt one line; the words sit under the clock.
        val h = landH - (2 * 1f + 4f * BedsideSizes.LINE + 2f) - (2f + 4.2f * BedsideSizes.LINE)
        val col = landW / 2
        val v = b(DockUiState.Verified(26))
        val text = BedsideSizes.valueText(v.hero as Hero.Value)!!
        val glyph = BedsideSizes.glyphMm(text, col, h)
        assertTrue(BedsideSizes.valueTextMm(text, col, h, glyph) >= 20f)
        assertTrue(9f + 3f + BedsideSizes.captionHeightMm(9f) <= h, "the small clock and \"Pakka\" fit in the left half")
    }

    @Test
    fun theDemoPillSaysUnpluggedInsteadOfTheVirtualDisplay() {
        val on = AcState.COMFORT.copy(tempC = 24)
        assertEquals("Demo, virtual AC 24 degree", demoPillLabel(on, unplugged = false, resultLabel = null))
        assertEquals("Demo, virtual AC band", demoPillLabel(on.copy(power = false), unplugged = false, resultLabel = null))
        val staged = demoPillLabel(on, unplugged = true, resultLabel = "Simulated result")
        assertEquals("Demo, virtual AC unplugged, Simulated result", staged)
        assertFalse("24" in staged, "no temperature while unplugged")
        assertTrue("unplugged" in demoPillLabel(on.copy(power = false), unplugged = true, resultLabel = null))
        assertFalse("band" in demoPillLabel(on.copy(power = false), unplugged = true, resultLabel = null))
    }

    @Test
    fun theVisiblePillAndItsLabelMakeTheSameChoice() {
        val on = AcState.COMFORT.copy(tempC = 24)
        assertEquals(DemoPillShows.DIGITS, demoPillShows(on, unplugged = false))
        assertEquals(DemoPillShows.OFF, demoPillShows(on.copy(power = false), unplugged = false))
        assertEquals(DemoPillShows.UNPLUGGED, demoPillShows(on, unplugged = true))
        assertEquals(DemoPillShows.UNPLUGGED, demoPillShows(on.copy(power = false), unplugged = true))
    }

    /**
     * S7-4: upright in the demo nothing is kept under the pill, so the small clock's top is in the same place from the
     * read-back to the result; "Simulated result" has its own line under the result's words, the same from Sending on.
     */
    @Test
    fun uprightInTheDemoTheSmallClockDoesNotMoveAtSending() {
        val dock = java.io.File("src/main/kotlin/app/pakka/ui/dock/BedsideDock.kt").readText()
        assertFalse("keepLine" in dock || "DEMO_LINE_MM" in dock, "nothing is kept under the pill upright")
        assertTrue("DemoResultLine(demoLabel, p)" in dock, "the label's line is under the result's words")
        val states = listOf(
            DockUiState.ReadBack(bedtime), DockUiState.WaitingYes(bedtime), DockUiState.Sending(DeviceGlyph.AC, 26),
            DockUiState.Verified(26), DockUiState.Acknowledged(26), DockUiState.SentUnconfirmed(DeviceGlyph.AC, 26),
            DockUiState.Failed(DeviceGlyph.AC), DockUiState.Acknowledged(null, DeviceGlyph.AC_OFF),
        )
        for (s in states) {
            val v = b(s)
            assertEquals(ClockSize.SMALL, v.clock, "$s")
            // From Sending on the demo line is kept with the result's line; before it the plan's rows have the place.
            assertEquals(s !is DockUiState.ReadBack && s !is DockUiState.WaitingYes, v.reserve.resultLine, "$s")
        }
        assertEquals(1.5f + BedsideSizes.CAPTION_MM * BedsideSizes.LINE, BedsideSizes.demoResultLineMm(), 0.001f)
    }

    /** S7-7: a beep's or a send's words are bigger than other lines, but "Pakka" stays the largest result word. */
    @Test
    fun resultWordsAreLargerThanTheCaptionButSmallerThanPakka() {
        for (t in listOf("AC ne beep kiya", "Bheja hai", "TV ki awaaz badli", BedsideCopy.SENT, BedsideCopy.beeped(DeviceGlyph.FAN))) {
            val size = BedsideSizes.resultWordsMm(t, portraitW)
            assertTrue(size > BedsideSizes.CAPTION_MM && size <= BedsideSizes.RESULT_WORDS_MAX_MM, "$t: $size mm")
            assertTrue(size < BedsideSizes.PAKKA_MM)
            assertTrue(size * BedsideSizes.widthEm(t, semibold = true) <= portraitW + 0.01f, "$t fits one line")
            assertTrue(BedsideSizes.CAPTION_GAP_MM + BedsideSizes.captionHeightMm(size) <= BedsideSizes.resultLineMm(), "$t fits the kept line")
        }
        assertEquals(BedsideSizes.CAPTION_MM, BedsideSizes.resultWordsMm("a very long line of words that can never fit on one line", portraitW))
    }

    /** S7-7: the result's mark grows where the box allows it; the read-back's mark and every value keep their size. */
    @Test
    fun theResultMarkGrowsOnlyWhereThereIsRoom() {
        val yes = b(DockUiState.WaitingYes(bedtime))
        for (demo in listOf(false, true)) {
            val pill = if (demo) demoPill else 0f
            val readBack = portraitH - pill - BedsideSizes.SMALL_CLOCK_MM - 2f -
                (3f + BedsideSizes.chipsHeightMm(yes.chips, portraitW) + BedsideSizes.yesBlockMm())
            assertTrue(BedsideSizes.glyphMm("26°", portraitW, readBack) <= 13.01f, "the read-back's mark stays about 13 mm")
            val result = portraitH - pill - (if (demo) BedsideSizes.demoResultLineMm() else 0f) - BedsideSizes.SMALL_CLOCK_MM - 2f -
                BedsideSizes.resultLineMm() - BedsideSizes.RECEIPT_ROW_MM
            for (s in listOf(DockUiState.Sending(DeviceGlyph.AC, 26), DockUiState.Acknowledged(26), DockUiState.SentUnconfirmed(DeviceGlyph.AC, 26))) {
                val text = BedsideSizes.valueText(b(s).hero as Hero.Value)!!
                val glyph = BedsideSizes.glyphMm(text, portraitW, result)
                assertTrue(glyph >= 16f, "$s, demo $demo: the mark gets $glyph mm")
                val before = BedsideSizes.valueTextMm(text, portraitW, result, minOf(13f, result * 0.22f))
                assertEquals(before, BedsideSizes.valueTextMm(text, portraitW, result, glyph), 0.001f, "the value keeps its size")
            }
        }
    }

    // ---- S7-13: the gallery shows what the runner shows ---------------------------------------------------------

    @Test
    fun theGalleryCoversEveryResultTheRunnerShows() {
        fun key(s: DockUiState): Pair<String, DeviceGlyph?> = when (s) {
            is DockUiState.Sending -> "Sending" to s.device
            is DockUiState.Acknowledged -> "Acknowledged" to s.device
            is DockUiState.SentUnconfirmed -> "SentUnconfirmed" to s.device
            is DockUiState.Failed -> "Failed" to s.device
            else -> (s::class.simpleName ?: "?") to null
        }
        val shown = GalleryStates.all.map { key(it.second) }.toSet()
        val needed = listOf(
            "SentUnconfirmed" to DeviceGlyph.AC, "SentUnconfirmed" to DeviceGlyph.TV, "SentUnconfirmed" to DeviceGlyph.FAN,
            "SentUnconfirmed" to DeviceGlyph.AC_OFF, "Acknowledged" to DeviceGlyph.AC, "Acknowledged" to DeviceGlyph.TV,
            "Acknowledged" to DeviceGlyph.AC_OFF, "Sending" to DeviceGlyph.AC, "Sending" to DeviceGlyph.AC_OFF,
            "Sending" to DeviceGlyph.TV, "Sending" to DeviceGlyph.FAN, "Failed" to DeviceGlyph.AC, "Failed" to DeviceGlyph.AC_OFF,
        )
        for (k in needed) assertTrue(k in shown, "the gallery has $k")
        val verified = GalleryStates.all.filter { it.second is DockUiState.Verified }.map { it.third }.toSet()
        assertEquals(setOf(false, true), verified, "Verified by day and at night")
        assertTrue(GalleryStates.demo.any { DemoMode.resultLabel(it.second) != null }, "the demo list has a result")
    }

    @Test
    fun tvAndFanResultsShowNoPhoto() {
        for (s in listOf(DockUiState.Acknowledged(null, DeviceGlyph.TV), DockUiState.SentUnconfirmed(DeviceGlyph.FAN, 2), DockUiState.Sending(DeviceGlyph.TV, null))) {
            val r = GalleryStates.receiptFor(s)
            assertEquals(0, r.frames, "$s")
            assertTrue("0 photos deleted" in r.label, r.label)
        }
        assertEquals(1, GalleryStates.receiptFor(DockUiState.Verified(26)).frames)
        assertTrue("1 photo deleted" in GalleryStates.receiptFor(DockUiState.Acknowledged(null, DeviceGlyph.AC_OFF)).label)
    }

    @Test
    fun theDayClockCanHoldTheBedtimePlan() {
        val now = GalleryStates.nowMs(false)
        val local = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.of("Asia/Kolkata")).toLocalTime()
        assertTrue(local >= java.time.LocalTime.of(20, 0) && local < java.time.LocalTime.of(22, 0), "$local is in the evening offer's hours")
        val off = GalleryStates.bedtime.steps.filterIsInstance<Step.AcOffAt>().single().atEpochMs
        assertTrue(off > now && off - now < 10 * 3_600_000L, "the 4 am off-time is less than 10 h ahead")
    }

    /** The demo list fits like the rest: the value keeps its size from Sending to its result, upright and on its side. */
    @Test
    fun theDemoListKeepsItsValueBig() {
        for ((name, s, night) in GalleryStates.demo) {
            val v = b(s, night)
            val hero = v.hero as? Hero.Value ?: continue
            val text = BedsideSizes.valueText(hero) ?: continue
            val up = portraitH - demoPill - BedsideSizes.demoResultLineMm() - BedsideSizes.SMALL_CLOCK_MM - 2f -
                BedsideSizes.resultLineMm() - BedsideSizes.RECEIPT_ROW_MM
            val size = BedsideSizes.valueTextMm(text, portraitW, up, BedsideSizes.glyphMm(text, portraitW, up))
            assertTrue(size >= 20f, "$name upright: $size mm")
        }
    }
}
