package app.pakka.ui.dock

import app.pakka.core.model.AcMode
import app.pakka.core.model.AcState
import app.pakka.core.model.FanLevel
import app.pakka.core.model.Plan
import app.pakka.core.model.PlanSource
import app.pakka.core.model.Step
import java.time.LocalDateTime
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
        )) {
            assertFalse(b(s).caption.orEmpty().contains("pakka", ignoreCase = true), "$s")
            assertTrue(b(s).tone != Tone.SUCCESS, "$s")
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

    @Test
    fun sendingAnAcOffShowsTheAcAsOff() {
        assertEquals(Hero.Value(DeviceGlyph.AC, null, StateGlyph.IR_ARCS, off = true), b(DockUiState.Sending(DeviceGlyph.AC_OFF, null)).hero)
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
        val v = b(DockUiState.WaitingYes(bedtime))
        val fixed = BedsideSizes.SMALL_CLOCK_MM + 2f + 3f + BedsideSizes.chipsHeightMm(v.chips, portraitW) + BedsideSizes.GAP_MM +
            BedsideSizes.YES_PILL_MM + 3f + 2 * BedsideSizes.captionHeightMm()   // the hint may wrap to two lines
        val box = portraitH - demoPill - fixed
        val hero = v.hero as Hero.Value
        val text = BedsideSizes.valueText(hero)!!
        val glyph = BedsideSizes.glyphMm(text, portraitW, box)
        val size = BedsideSizes.valueTextMm(text, portraitW, box, glyph)
        assertTrue(box > 20f, "the value gets $box mm")
        assertTrue(glyph + 2f + size <= box + 0.01f)
        assertTrue(size >= 15f, "26° stays big: $size mm")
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
            val row = h - 3f - BedsideSizes.YES_PILL_MM   // "Haan" and its line run along the bottom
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
}
