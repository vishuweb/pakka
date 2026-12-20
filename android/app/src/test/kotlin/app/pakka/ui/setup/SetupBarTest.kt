package app.pakka.ui.setup

import app.pakka.core.pairing.PairingResult
import app.pakka.core.power.DrillCheck
import app.pakka.core.verify.OutcomeLevel
import app.pakka.pairing.PairingOutcome
import app.pakka.pairing.PairingProgress
import app.pakka.pairing.PlacementResult
import app.pakka.ui.MAIN
import app.pakka.ui.codeOnly
import app.pakka.ui.ktFiles
import app.pakka.ui.theme.PakkaAction
import app.pakka.ui.theme.gatedMain
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * G2: each setup screen has one filled main button, full width in the bar pinned at the bottom, and its other choices
 * as text buttons under it. Steps inside a page are tonal buttons.
 */
class SetupBarTest {
    private val paired = PairingResult.Paired("VOLTAS", 0.996)

    private fun outcome(result: PairingResult, placement: PlacementResult?) =
        PairingOutcome(result, 3, placement, emptyMap(), emptyList(), emptyList(), OutcomeLevel.ACKNOWLEDGED)

    /** The form's bar: "Start pairing", then only "Stop pairing" while it runs. The result is its own screen (P1). */
    @Test
    fun pairingOffersStartThenStopThenDone() {
        assertEquals(PairingBar.START, pairingBar(started = false, shown = PairingProgress.Idle))
        val running = listOf(
            PairingProgress.Idle, PairingProgress.Trying(2, "VOLTAS", 0.4, 15), PairingProgress.Confirming("VOLTAS", 1, 2, 15),
            PairingProgress.Restoring, PairingProgress.PlacementCheck(sent = 2, beeps = 1),
        )
        for (p in running) assertEquals(PairingBar.STOP, pairingBar(true, p), "$p")
        val ended = listOf(
            PairingProgress.Finished(outcome(paired, PlacementResult(5))), PairingProgress.Finished(outcome(paired, null)),
            PairingProgress.Finished(outcome(PairingResult.Unsupported, null)), PairingProgress.Finished(outcome(PairingResult.Aborted("stopped"), null)),
            PairingProgress.PlacementChecked(outcome(paired, PlacementResult(5))), PairingProgress.PlacementChecked(outcome(paired, null)),
        )
        for (p in ended) {
            assertEquals(PairingBar.NONE, pairingBar(true, p), "the result screen has its own bar: $p")
            assertEquals(ResultButton.NEXT, PairingCopy.resultOf(p, demo = false)?.primary, "$p")
        }
    }

    /** P5: a spot where the AC missed beeps makes "Check again" the main button; a tilt keeps "Next" first. */
    @Test
    fun aBadPlacementMakesCheckAgainTheMainButton() {
        for (beeps in listOf(4, 3, 2, 0)) {   // 3 or 4 of 5: tilt; 2 or fewer: move
            val o = outcome(paired, PlacementResult(beeps))
            val want = if (beeps >= 3) ResultButton.NEXT to ResultButton.CHECK_AGAIN else ResultButton.CHECK_AGAIN to ResultButton.NEXT
            for (p in listOf(PairingProgress.Finished(o), PairingProgress.PlacementChecked(o))) {
                val v = PairingCopy.resultOf(p, demo = false)!!
                assertEquals(want, v.primary to v.secondary, "$beeps beeps, $p")
            }
        }
    }

    @Test
    fun displayCheckMainButtonFollowsTheSteps() {
        val both = listOf(false, true)
        for (picture in both) for (value in both) for (saved in both) {
            assertEquals(CropMain.ALLOW_CAMERA, cropMain(false, picture, value, saved), "without the camera nothing else can happen")
            if (!saved) assertTrue(cropMain(true, picture, value, saved) != CropMain.DONE, "Done only after a save")
            else assertEquals(CropMain.DONE, cropMain(true, picture, value, saved))
        }
        assertEquals(CropMain.TAKE_PICTURE, cropMain(hasPermission = true, hasPicture = false, readsValue = false, saved = false))
        assertEquals(CropMain.CHECK, cropMain(hasPermission = true, hasPicture = true, readsValue = false, saved = false))
        assertEquals(CropMain.SAVE, cropMain(hasPermission = true, hasPicture = true, readsValue = true, saved = false))
    }

    /** "Take it again" keeps the old picture until the new one arrives, so the main button is Check while a picture is taken. */
    @Test
    fun displayCheckButtonsSayOnlyWhatIsHappening() {
        assertEquals("Check", cropLabel(CropMain.CHECK, CropBusy.TAKING), "nothing is being checked while a picture is taken")
        assertEquals("Checking…", cropLabel(CropMain.CHECK, CropBusy.CHECKING))
        assertEquals("Check", cropLabel(CropMain.CHECK, null))
        assertEquals("Taking…", cropLabel(CropMain.TAKE_PICTURE, CropBusy.TAKING))
        assertEquals("Take a picture", cropLabel(CropMain.TAKE_PICTURE, null))
        assertEquals("Allow the camera", cropLabel(CropMain.ALLOW_CAMERA, null))
        assertEquals("Yes, save", cropLabel(CropMain.SAVE, null))
        assertEquals("Done", cropLabel(CropMain.DONE, null))
        assertEquals("Taking…", retakeLabel(CropBusy.TAKING))
        assertEquals("Take it again", retakeLabel(CropBusy.CHECKING), "no picture is being taken while the box is checked")
        assertEquals("Take it again", retakeLabel(null))
    }

    /** The consent lines: their main button waits until the page has been scrolled to its end, and says why. */
    @Test
    fun aPageToReadUnlocksItsMainButtonAtTheEnd() {
        val go = PakkaAction("We read it together: continue") {}
        val waiting = gatedMain(go, readFirst = "Read to the end", readAll = false)
        assertEquals(false, waiting?.enabled)
        assertEquals("Read to the end", waiting?.hint)
        assertEquals(go.label, waiting?.label)
        assertEquals(go, gatedMain(go, readFirst = "Read to the end", readAll = true))
        assertEquals(go, gatedMain(go, readFirst = null, readAll = false), "other pages are never held back")
        assertEquals(null, gatedMain(null, readFirst = "Read to the end", readAll = false))
        val about = codeOnly(File(MAIN, "ui/setup/SetupWizard.kt").readText())
            .substringAfter("SetupStep.ABOUT ->").substringBefore("SetupStep.MIC ->")
        assertTrue("readFirst =" in about, "the consent page asks to be read to the end")
    }

    @Test
    fun powerCutCheckHasNoMainButtonWhileWaiting() {
        assertEquals(Pair(DrillMain.START, null), drillBar(null))
        assertEquals(Pair(null, null), drillBar(DrillCheck.Result.WAITING))
        assertEquals(Pair(null, null), drillBar(DrillCheck.Result.CUT_SEEN))
        assertEquals(Pair(DrillMain.DONE, DrillMain.CHECK_AGAIN), drillBar(DrillCheck.Result.PASSED))
        assertEquals(Pair(DrillMain.CHECK_AGAIN, DrillMain.DONE), drillBar(DrillCheck.Result.FAILED))
    }

    /**
     * Source check, comments left out: no screen in any folder (setup, settings, the developer screens, the IR bench, the
     * dock, and folders added later) can draw its own Material button, filled or not. Only PakkaComponents.kt may.
     */
    @Test
    fun onlyThePinnedBarHasAFilledButton() {
        val screens = ktFiles("").filter { it.name != "PakkaComponents.kt" }
        assertTrue(screens.size >= 30, "run from the app module")
        val imports = Regex("""import androidx\.compose\.material3\.(\*|(Button|OutlinedButton|TextButton|FilledTonalButton|ElevatedButton)\b)""")
        val calls = Regex("""\b(Button|OutlinedButton|TextButton|FilledTonalButton|ElevatedButton)\(""")
        val hits = screens.flatMap { f ->
            val code = codeOnly(f.readText())
            (imports.findAll(code) + calls.findAll(code)).map { "${f.name}: ${it.value}" }.toList()
        }
        assertEquals(emptyList(), hits)
        val parts = codeOnly(File(MAIN, "ui/theme/PakkaComponents.kt").readText())
        assertEquals(1, Regex("""\bButton\(""").findAll(parts).count(), "the bar's main button is the only filled Button")
        val primary = ktFiles("").filter { "PakkaPrimary" in it.readText() }.map { it.name }
        assertEquals(emptyList(), primary, "PakkaPrimary is gone, so a screen can't put a filled button inline")
    }
}
