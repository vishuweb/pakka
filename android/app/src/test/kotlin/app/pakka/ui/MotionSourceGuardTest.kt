package app.pakka.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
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

    /** A sequence timed by a coroutine or a frame loop ignores Remove animations; tweens and their delays don't. */
    @Test
    fun motionIsTimedByAnimationSpecsOnly() {
        val delays = kt("ui/dock").filter { it.readText().contains("delay(") }.map { it.name }.toSet()
        assertTrue(delays.all { it == "DockScreen.kt" || it == "StatesGallery.kt" }, "$delays")
        assertEquals(emptyList(), offenders(kt("ui"), "withFrameNanos", "withFrameMillis"))
        assertEquals(emptyList(), offenders(all(), "ValueAnimator"))
        for (f in listOf("dock/ActionRunner.kt", "dock/DockViewModel.kt")) {
            assertTrue(!File(main, f).readText().contains("import androidx.compose.animation"), f)
        }
    }
}
