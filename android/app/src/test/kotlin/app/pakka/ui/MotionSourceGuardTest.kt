package app.pakka.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The motion rules a unit test can't see by running code (motion plan D-33): no buzz on the dock, one loop on the dock,
 * no experimental or bouncy motion APIs, and no timed sequences that would ignore the phone's Remove animations setting.
 * Reads the app's sources.
 */
class MotionSourceGuardTest {
    private val main = File("src/main/kotlin/app/pakka")

    private fun kt(dir: String) = File(main, dir).walkTopDown().filter { it.extension == "kt" }.toList()

    private fun all() = kt("")

    private fun offenders(files: List<File>, vararg words: String) =
        files.flatMap { f -> words.filter { f.readText().contains(it) }.map { "${f.relativeTo(main)}: $it" } }

    @Test
    fun theSourcesAreWhereTheGuardLooks() {
        assertTrue(File(main, "ui/dock/DockScreen.kt").isFile, "run from the app module")
        assertTrue(kt("ui/dock").size >= 8)
    }

    @Test
    fun nothingOnTheDockVibrates() {
        val dock = kt("ui/dock") + kt("dock")
        assertEquals(emptyList(), offenders(dock, "LocalHapticFeedback", "performHapticFeedback", "Vibrator", "VibrationEffect"))
        // combinedClickable buzzes on a long press unless told not to; the parent's hand resting on the screen is one.
        assertTrue(File(main, "ui/dock/DockScreen.kt").readText().contains("hapticFeedbackEnabled = false"))
    }

    @Test
    fun theMicRingIsTheDocksOnlyLoop() {
        val calls = kt("ui/dock").sumOf { Regex("""rememberInfiniteTransition\(""").findAll(it.readText()).count() }
        assertEquals(1, calls)
    }

    @Test
    fun noExperimentalOrBouncyMotion() {
        assertEquals(emptyList(), offenders(kt("ui/dock"), "LoadingIndicator", "WavyProgressIndicator", "MaterialShapes", "basicMarquee"))
        assertEquals(emptyList(), offenders(all(), "MaterialExpressiveTheme", "MotionScheme.expressive"))
    }

    /**
     * P1-12: setup motion is Material's standard scheme, made explicit (never expressive, which overshoots). The main,
     * tonal and text buttons morph their shape on a press, the progress bar fills, and a selected card eases into its
     * colours.
     */
    @Test
    fun setupUsesTheStandardMotionScheme() {
        assertTrue(File(main, "ui/theme/PakkaTheme.kt").readText().contains("motionScheme = MotionScheme.standard()"))
        val parts = File(main, "ui/theme/PakkaComponents.kt").readText()
        assertTrue(Regex("""ButtonDefaults\.shapes\(\)""").findAll(parts).count() >= 3, "the buttons morph on a press")
        assertTrue(parts.contains("animateFloatAsState"), "the progress bar fills")
        assertTrue(parts.contains("animateColorAsState"), "a selected card eases into its colours")
    }

    /**
     * P1-14: setup's real waits show one busy bar, PakkaBusy (an indeterminate wavy bar over a line saying what is being
     * waited for). Only PakkaComponents draws the wavy bar, and the experimental LoadingIndicator is used nowhere.
     */
    @Test
    fun setupWaitsUseTheOneBusyBar() {
        val wavy = all().filter { "LinearWavyProgressIndicator(" in it.readText() }.map { it.name }
        assertEquals(listOf("PakkaComponents.kt"), wavy)
        assertEquals(emptyList(), offenders(all(), "LoadingIndicator(", "CircularWavyProgressIndicator"))
        for (f in listOf("CropScreen.kt", "DrillScreen.kt", "PairingScreen.kt", "ConsentScreen.kt")) {
            assertTrue(File(main, "ui/setup/$f").readText().contains("PakkaBusy("), "$f shows its wait")
        }
        assertEquals(emptyList(), offenders(kt("ui/dock") + kt("dock"), "PakkaBusy"), "never on the dock")
    }

    /** Rule 4: a loop has a designed still form. With animations off the busy bar is left out and its line stays. */
    @Test
    fun theBusyBarHasAStillForm() {
        val parts = codeOnly(File(main, "ui/theme/PakkaComponents.kt").readText())
        val busy = parts.substringAfter("fun PakkaBusy(").substringBefore("\n@Composable")
        assertTrue(busy.contains("LocalAnimationsOn.current"), busy)
        assertTrue(Regex("""if \(\w+\) LinearWavyProgressIndicator\(""").containsMatchIn(busy), busy)
    }

    /** P1-15: setup haptics go through one helper; nothing else in the app buzzes the phone. */
    @Test
    fun setupHapticsGoThroughOneHelper() {
        val buzz = all().filter { f -> listOf("LocalHapticFeedback", "performHapticFeedback", "Vibrator", "VibrationEffect").any { it in f.readText() } }
        assertEquals(listOf("SetupHaptics.kt"), buzz.map { it.name })
        for (f in listOf("CropScreen.kt", "DrillScreen.kt", "AlertTypesScreen.kt", "PairingScreen.kt")) {
            assertTrue(File(main, "ui/setup/$f").readText().contains("rememberSetupHaptics("), "$f gives its feedback")
        }
        assertTrue(!File(main, "ui/dock/DockScreen.kt").readText().contains("rememberSetupHaptics"))
    }

    /**
     * P2-10: the new dock states keep the calm vocabulary. The pictures (D5) fade in on the stagger token, with no
     * bounce; the power-back ring (D10) is still, stepped by the clock, never animated; 'Phir se' (D6) never pulses; the
     * bedtime tile (D11) and the pictures move only by the press token under the finger.
     */
    @Test
    fun theNewDockStatesKeepTheCalmVocabulary() {
        val dock = codeOnly(File(main, "ui/dock/BedsideDock.kt").readText())
        fun body(name: String): String {
            assertTrue("fun $name(" in dock, name)
            return dock.substringAfter("fun $name(").substringBefore("\n}\n")
        }
        assertTrue("PakkaMotion.reveal(staggerDelay(i))" in body("PickTile"), body("PickTile"))
        val ring = body("CountdownRing")
        for (w in listOf("animate", "Animatable", "Transition", "tween", "spring", "Infinite")) assertFalse(w in ring, "the countdown ring: $w")
        for (f in listOf("PickTiles", "PickTile", "RetryIn", "RetryPill", "BedtimeTileIn", "BedtimeTile")) {
            for (w in listOf("spring(", "scaleIn", "settle(", "Infinite", "infinite")) assertFalse(w in body(f), "$f: $w")
        }
        for (f in listOf("PickTile", "RetryPill", "BedtimeTile")) assertTrue("PakkaMotion.press()" in body(f), "$f dips with the press token")
    }

    /** A sequence timed by a coroutine or a frame loop ignores Remove animations; tweens and their delays don't. */
    @Test
    fun motionIsTimedByAnimationSpecsOnly() {
        val delays = kt("ui/dock").filter { it.readText().contains("delay(") }.map { it.name }.toSet()
        assertTrue(delays.all { it == "DockScreen.kt" || it == "StatesGallery.kt" }, "$delays")
        // The one frame loop is the settings hold ring (O2). It shows how long a top corner has been held, which is
        // time information and stays on the real clock (motion plan rule 3), and it runs only while a corner is held.
        val frameLoops = kt("ui").filter { Regex("withFrame(Nanos|Millis)").containsMatchIn(it.readText()) }.map { it.name }
        assertEquals(listOf("DockScreen.kt"), frameLoops)
        val dock = File(main, "ui/dock/DockScreen.kt").readText()
        assertTrue(Regex("""LaunchedEffect\(holdAt\)""").containsMatchIn(dock), "the ring's loop starts only with a held corner")
        assertEquals(emptyList(), offenders(all(), "ValueAnimator"))
        for (f in listOf("dock/ActionRunner.kt", "dock/DockViewModel.kt")) {
            assertTrue(!File(main, f).readText().contains("import androidx.compose.animation"), f)
        }
    }
}
