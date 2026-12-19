package app.pakka.ui.setup

import app.pakka.core.ir.Encoders
import app.pakka.core.pairing.PairingResult
import app.pakka.core.verify.OutcomeLevel
import app.pakka.pairing.PairingOutcome
import app.pakka.pairing.PairingProgress
import app.pakka.pairing.PlacementResult
import app.pakka.setup.SetupCopy
import app.pakka.ui.MAIN
import app.pakka.ui.codeOnly
import app.pakka.ui.dock.StateGlyph
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** P1, P5, P2: the pairing result and progress in the child's words, with the tick and green only for a display reading. */
class PairingCopyTest {
    private val voltas = PairingResult.Paired("VOLTAS_122LZF", 0.996)
    private val stopped = PairingResult.Aborted("stopped")

    private fun outcome(
        result: PairingResult,
        confirm: OutcomeLevel? = OutcomeLevel.ACKNOWLEDGED,
        placement: PlacementResult? = PlacementResult(5),
        shownC: Int? = null,
    ) = PairingOutcome(result, 3, placement, emptyMap(), emptyList(), emptyList(), confirm, shownC)

    private fun strings(v: PairingResultView) =
        listOfNotNull(v.markLabel, v.title, v.line, v.gloss, v.placement?.words, v.placement?.english, v.placement?.note)

    /** Every result the screen can show, real and demo. */
    private fun allViews(): List<PairingResultView> {
        val outcomes = listOf(OutcomeLevel.VERIFIED, OutcomeLevel.ACKNOWLEDGED, OutcomeLevel.SENT, OutcomeLevel.FAILED, null)
            .flatMap { level ->
                listOf(null, 5, 4, 3, 2, 0).map { beeps ->
                    outcome(voltas, level, beeps?.let { PlacementResult(it) }, shownC = if (level == OutcomeLevel.VERIFIED) 25 else null)
                }
            } + outcome(PairingResult.Unsupported, null, null) + outcome(stopped, null, null)
        val rechecks = listOf(5, 4, 3, 2, 0).map { outcome(PairingResult.Paired("DAIKIN280", 1.0), null, PlacementResult(it)) } +
            outcome(stopped, null, null)
        return listOf(false, true).flatMap { demo ->
            outcomes.map { PairingCopy.result(it, demo) } + rechecks.map { PairingCopy.placementOnly(it, demo) }
        }
    }

    @Test
    fun aBeepPairingSaysMilGayaAndAcNeBeepKiyaWithNoTickNoGreenNoRawId() {
        val v = PairingCopy.result(outcome(voltas, OutcomeLevel.ACKNOWLEDGED, PlacementResult(5)), demo = false)
        assertEquals("Mil gaya: Voltas", v.title)
        assertEquals("AC ne beep kiya", v.line)
        assertEquals("Found it: Voltas. The AC beeped, so it received the code.", v.gloss)
        assertEquals(StateGlyph.SOUND_WAVE, v.mark)
        assertEquals("The AC beeped", v.markLabel)
        assertEquals(ResultTone.NORMAL, v.tone)
        assertEquals(ResultButton.NEXT, v.primary)
        assertNull(v.secondary)
    }

    @Test
    fun onlyADisplayReadingGetsTheTickAndGreen() {
        val levels = listOf(OutcomeLevel.VERIFIED, OutcomeLevel.ACKNOWLEDGED, OutcomeLevel.SENT, OutcomeLevel.FAILED, null)
        val cases = levels.flatMap { l -> listOf(25, null).map { shown -> outcome(voltas, l, shownC = shown) } } +
            outcome(PairingResult.Unsupported, null, null) + outcome(stopped, null, null)
        for (o in cases) for (demo in listOf(false, true)) {
            val v = PairingCopy.result(o, demo)
            val read = o.confirm == OutcomeLevel.VERIFIED && o.shownC != null
            assertEquals(read, v.mark == StateGlyph.DISPLAY_TICK, "$o")
            assertEquals(read, v.tone == ResultTone.SUCCESS, "$o")
        }
        val shown = PairingCopy.result(outcome(voltas, OutcomeLevel.VERIFIED, shownC = 25), demo = false)
        assertEquals("AC ke screen pe 25 aaya", shown.line)
        assertEquals("Found it: Voltas. The AC's display showed 25.", shown.gloss)
        assertEquals("The AC's display showed 25", shown.markLabel)
        for (v in allViews()) assertEquals(v.mark == StateGlyph.DISPLAY_TICK, v.tone == ResultTone.SUCCESS, "$v")
        // A placement check is judged by beeps only, so its result never has a mark or the green.
        for (beeps in listOf(5, 4, 3, 2, 0)) {
            val v = PairingCopy.placementOnly(outcome(voltas, OutcomeLevel.VERIFIED, PlacementResult(beeps), shownC = 25), demo = false)
            assertNull(v.mark)
            assertEquals(ResultTone.NORMAL, v.tone)
        }
    }

    @Test
    fun aPairingWithNoConfirmLevelSaysOnlyFoundIt() {
        val v = PairingCopy.result(outcome(voltas, OutcomeLevel.SENT), demo = false)
        assertNull(v.mark)
        assertNull(v.line)
        assertEquals("Found it: Voltas.", v.gloss)
        assertEquals(ResultTone.NORMAL, v.tone)
    }

    @Test
    fun noResultTextHasARawIdAPercentOrAProbability() {
        val banned = listOf("first", "zero-touch", "most ACs", "always valid", "DPDP", "proves", "all offline", "obeyed", "record", "safe")
        for (v in allViews()) for (s in strings(v)) {
            for (bad in listOf("_", "%", "0.9", "tries", "VOLTAS", "DAIKIN280", "beeps so far")) assertFalse(bad in s, "\"$s\" has \"$bad\"")
            assertFalse(s.contains("pakka", ignoreCase = true), s)
            for (b in banned) assertFalse(s.contains(b, ignoreCase = true), "\"$s\" has \"$b\"")
        }
    }

    @Test
    fun everyAcFamilyHasAPlainName() {
        for (id in Encoders.all.map { it.id }) {
            val name = SetupCopy.acName(id)
            assertFalse(name.any { it.isDigit() || it == '_' }, "$id reads as $name")
        }
    }

    @Test
    fun unsupportedAndStoppedOfferNextAndPairAgain() {
        val no = PairingCopy.result(outcome(PairingResult.Unsupported, null, null), demo = false)
        assertEquals("Yeh AC abhi supported nahi hai", no.title)
        assertEquals("This AC isn't supported yet. TV and fan still work.", no.gloss)
        assertEquals(ResultButton.NEXT to ResultButton.PAIR_AGAIN, no.primary to no.secondary)
        assertNull(no.mark)
        val stop = PairingCopy.result(outcome(stopped, null, null), demo = false)
        assertEquals("Pairing stopped", stop.title)
        assertEquals("The AC may not be as it was. Check it with its remote.", stop.gloss)
        assertEquals(ResultTone.FAULT, stop.tone)
        assertEquals(ResultButton.NEXT to ResultButton.PAIR_AGAIN, stop.primary to stop.secondary)
    }

    /** The virtual AC answers in demo mode, so every result there says it is simulated. */
    @Test
    fun everyDemoResultSaysSimulated() {
        val demo = allViews().takeLast(allViews().size / 2)
        assertTrue(demo.isNotEmpty())
        for (v in demo) assertTrue(strings(v).any { "simulated" in it }, "$v")
        assertEquals(
            "Found it: Voltas. The AC beeped, so it received the code. (virtual AC, simulated)",
            PairingCopy.result(outcome(voltas), demo = true).gloss,
        )
        for (v in allViews().take(allViews().size / 2)) assertTrue(strings(v).none { "simulated" in it }, "$v")
    }

    @Test
    fun resultOfShowsTheResultOnlyWhenPairingOrTheRecheckHasEnded() {
        assertNull(PairingCopy.resultOf(PairingProgress.Idle, false))
        assertNull(PairingCopy.resultOf(PairingProgress.Trying(1, null, 0.0, 15), false))
        assertNull(PairingCopy.resultOf(PairingProgress.Restoring, false))
        assertNull(PairingCopy.resultOf(PairingProgress.PlacementCheck(2, 1), false))
        assertEquals("Mil gaya: Voltas", PairingCopy.resultOf(PairingProgress.Finished(outcome(voltas)), false)?.title)
        assertEquals("Achhi jagah", PairingCopy.resultOf(PairingProgress.PlacementChecked(outcome(voltas)), false)?.title)
    }

    /** The calibration line before pairing: what was heard, never in the pass green (a beep is not a display reading). */
    @Test
    fun theCalibrationLineSaysWhatWasHeard() {
        assertEquals("Heard 3 beeps. The AC's beep is learned.", PairingCopy.calibration(3, learned = true))
        assertEquals("Heard 1 beep. Pairing will learn it instead.", PairingCopy.calibration(1, learned = false))
        assertEquals("Heard 0 beeps. Pairing will learn it instead.", PairingCopy.calibration(0, learned = false))
        val src = codeOnly(File(MAIN, "ui/setup/PairingScreen.kt").readText())
        val passLines = src.lines().filter { ".pass" in it }
        assertTrue(passLines.all { "ResultTone.SUCCESS" in it }, "the pass green only for a display reading: $passLines")
    }

    // P5: the placement in words.

    @Test
    fun placementInWordsHidesTheBeepCount() {
        assertEquals("Achhi jagah", PairingCopy.placement(PlacementResult(5)).words)
        assertEquals("Good spot: the AC beeped every time.", PairingCopy.placement(PlacementResult(5)).english)
        assertNull(PairingCopy.placement(PlacementResult(5)).note)
        for (b in listOf(4, 3)) {
            assertEquals("Stand ko AC ki taraf jhukaiye", PairingCopy.placement(PlacementResult(b)).words)
            assertEquals("Tilt the stand up, towards the AC, then check again.", PairingCopy.placement(PlacementResult(b)).english)
        }
        for (b in listOf(2, 0)) {
            assertEquals("Jagah badliye: phone ki peeth AC ki taraf", PairingCopy.placement(PlacementResult(b)).words)
            assertEquals("Move the phone so its back faces the AC, then check again.", PairingCopy.placement(PlacementResult(b)).english)
            assertNull(PairingCopy.placement(PlacementResult(b)).note)
        }
        for (b in listOf(5, 4, 3, 2, 0)) {
            val p = PairingCopy.placement(PlacementResult(b))
            for (s in listOfNotNull(p.words, p.english, p.note)) {
                assertFalse(s.any { it.isDigit() }, s)
                assertFalse("beeps so far" in s, s)
            }
        }
    }

    @Test
    fun aBadSpotMakesCheckAgainTheMainButton() {
        fun buttons(beeps: Int) = PairingCopy.result(outcome(voltas, placement = PlacementResult(beeps)), false).let { it.primary to it.secondary }
        fun again(beeps: Int) = PairingCopy.placementOnly(outcome(voltas, null, PlacementResult(beeps)), false).let { it.primary to it.secondary }
        for (f in listOf(::buttons, ::again)) {
            assertEquals(ResultButton.NEXT to null, f(5))
            assertEquals(ResultButton.NEXT to ResultButton.CHECK_AGAIN, f(4))
            assertEquals(ResultButton.NEXT to ResultButton.CHECK_AGAIN, f(3))
            assertEquals(ResultButton.CHECK_AGAIN to ResultButton.NEXT, f(2))
            assertEquals(ResultButton.CHECK_AGAIN to ResultButton.NEXT, f(0))
        }
        val none = PairingCopy.result(outcome(voltas, placement = null), false)
        assertEquals(ResultButton.NEXT to null, none.primary to none.secondary)
        assertNull(none.placement)
    }

    @Test
    fun aTiltSaysCommandsGoTwiceBecauseTheRunnerSavesTwoCopies() {
        val note = assertNotNull(PairingCopy.placement(PlacementResult(4)).note)
        assertEquals("Until then, each AC command is sent twice.", note)
        assertTrue("twice" in note)
    }

    /** A stopped recheck may leave the AC on at 25 or 26 (it isn't put back), so it warns as a stopped pairing does. */
    @Test
    fun aStoppedRecheckSaysCheckStopped() {
        val v = PairingCopy.placementOnly(outcome(stopped, null, null), demo = false)
        assertEquals("Check stopped", v.title)
        assertEquals("The AC may not be as it was. Check it with its remote.", v.gloss)
        assertEquals(ResultTone.FAULT, v.tone)
        assertEquals(ResultButton.NEXT to null, v.primary to v.secondary)
        assertNull(v.mark)
        assertEquals(
            "The AC may not be as it was. Check it with its remote. (virtual AC, simulated)",
            PairingCopy.placementOnly(outcome(stopped, null, null), demo = true).gloss,
        )
        val tilt = PairingCopy.placementOnly(outcome(voltas, null, PlacementResult(3)), demo = false)
        assertEquals("Stand ko AC ki taraf jhukaiye", tilt.title)
        assertEquals("Tilt the stand up, towards the AC, then check again. Until then, each AC command is sent twice.", tilt.gloss)
        assertNull(tilt.mark)
        assertEquals(ResultTone.NORMAL, tilt.tone)
    }

    // P2: pairing progress.

    @Test
    fun progressCountsTriesAgainstTheBudgetAndHidesTheGuess() {
        val v = assertNotNull(PairingCopy.progress(PairingProgress.Trying(4, "VOLTAS", 0.82, 15), acWasOn = false))
        assertEquals("Finding the AC's code", v.title)
        assertTrue(v.count!!.startsWith("Try 4 of 15 at most · under "), v.count)
        assertEquals("Sending a few likely codes and listening for the AC's beep.", v.doing)
        for (s in listOfNotNull(v.title, v.count, v.doing)) {
            for (bad in listOf("Voltas", "VOLTAS", "82", "%", "Best")) assertFalse(bad in s, "\"$s\" has \"$bad\"")
        }
        val sweep = assertNotNull(PairingCopy.progress(PairingProgress.Trying(1, null, 0.0, 15), acWasOn = false))
        assertEquals("Try 1 of 15 at most · under 3 minutes left", sweep.count)
        assertEquals("Sending each AC code once and listening for the AC's beep.", sweep.doing)
        val ready = assertNotNull(PairingCopy.progress(PairingProgress.Idle, acWasOn = false))
        assertEquals("Getting ready", ready.title)
        assertNull(ready.count)
        assertEquals("Keep the back of the phone towards the AC.", ready.doing)
        val confirm = assertNotNull(PairingCopy.progress(PairingProgress.Confirming("VOLTAS_122LZF", 1, 2, 15), acWasOn = false))
        assertEquals("Checking the code", confirm.title)
        assertTrue(confirm.count!!.startsWith("Under "), confirm.count)
        assertEquals("Sending only the Voltas code: one degree cooler, then back.", confirm.doing)
        assertNull(PairingCopy.progress(PairingProgress.Finished(outcome(voltas)), acWasOn = false))
    }

    @Test
    fun timeLeftRoundsUpToWholeMinutes() {
        assertEquals("under a minute left", PairingCopy.timeLeft(59_999))
        assertEquals("under 2 minutes left", PairingCopy.timeLeft(60_000))
        assertEquals("under 2 minutes left", PairingCopy.timeLeft(119_999))
        assertEquals("under 3 minutes left", PairingCopy.timeLeft(120_000))
    }

    @Test
    fun puttingTheAcBackSaysWhatIsSent() {
        val on = assertNotNull(PairingCopy.progress(PairingProgress.Restoring, acWasOn = true))
        val off = assertNotNull(PairingCopy.progress(PairingProgress.Restoring, acWasOn = false))
        assertEquals("Putting the AC back", on.title)
        assertNull(on.count)
        assertEquals("Setting the AC to 26 again.", on.doing)
        assertTrue("26" in on.doing)
        assertEquals("Turning the AC off again.", off.doing)
        assertTrue("off" in off.doing)
        assertFalse("as it was" in on.doing + off.doing)
    }

    @Test
    fun placementProgressHidesTheBeepCount() {
        val v = assertNotNull(PairingCopy.progress(PairingProgress.PlacementCheck(sent = 2, beeps = 1), acWasOn = false))
        assertEquals("Checking where the phone stands", v.title)
        assertTrue(v.count!!.startsWith("Check 3 of 5 · "), v.count)
        assertEquals("Sending a command every few seconds and listening for each beep.", v.doing)
        for (s in listOfNotNull(v.title, v.count, v.doing)) assertFalse("beeps so far" in s || "1 of" in s, s)
    }
}
