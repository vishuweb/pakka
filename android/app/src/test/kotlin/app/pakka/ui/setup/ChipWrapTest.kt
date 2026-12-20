package app.pakka.ui.setup

import app.pakka.ui.MAIN
import app.pakka.ui.codeOnly
import app.pakka.ui.ktFiles
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** G8: at a large font, chips wrap onto more lines instead of running off the side of the screen. */
class ChipWrapTest {
    private val components = File(MAIN, "ui/theme/PakkaComponents.kt")

    /** Source check, comments left out. */
    @Test
    fun noChipRowScrollsSideways() {
        val files = ktFiles("ui/setup") + ktFiles("ui/settings") + components
        assertTrue(files.size >= 7 && files.all { it.isFile }, "run from the app module")
        val hits = files.filter { "horizontalScroll" in codeOnly(it.readText()) }.map { it.name }
        assertEquals(emptyList(), hits)
        val row = codeOnly(components.readText()).substringAfter("fun PakkaChipRow(").substringBefore("@Composable")
        assertTrue("FlowRow(" in row, "PakkaChipRow wraps its chips with a FlowRow")
    }
}
