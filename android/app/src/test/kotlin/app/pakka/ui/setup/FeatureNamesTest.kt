package app.pakka.ui.setup

import app.pakka.ui.MAIN
import app.pakka.ui.codeOnly
import app.pakka.ui.ktFiles
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** G7: one name per feature, "Display check" and "Power-cut check", on every screen that shows it. Source check, comments left out. */
class FeatureNamesTest {
    @Test
    fun screensUseTheOneName() {
        assertTrue("PakkaScreen(\"Display check\"" in codeOnly(File(MAIN, "ui/setup/CropScreen.kt").readText()))
        assertTrue("PakkaScreen(\"Power-cut check\"" in codeOnly(File(MAIN, "ui/setup/DrillScreen.kt").readText()))
        val files = ktFiles("ui/setup") + ktFiles("ui/debug") + ktFiles("ui/settings") + ktFiles("settings") + File(MAIN, "setup/Setup.kt")
        assertTrue(files.size >= 10 && files.all { it.isFile }, "run from the app module")
        val old = Regex("(?i)display crop|power-cut recovery|the crop")
        val hits = files.flatMap { f -> old.findAll(codeOnly(f.readText())).map { "${f.name}: ${it.value}" }.toList() }
        assertEquals(emptyList(), hits)
    }
}
