package app.pakka.ui.theme

import androidx.compose.ui.text.TextStyle
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** G4: one type scale on the setup side, the Material 3 roles set in Mukta. Screens name a role, never a size. */
class TypeScaleTest {
    private val main = File("src/main/kotlin/app/pakka")

    private val t = PakkaTypography

    private val roles: List<Pair<String, TextStyle>> = listOf(
        "displayLarge" to t.displayLarge, "displayMedium" to t.displayMedium, "displaySmall" to t.displaySmall,
        "headlineLarge" to t.headlineLarge, "headlineMedium" to t.headlineMedium, "headlineSmall" to t.headlineSmall,
        "titleLarge" to t.titleLarge, "titleMedium" to t.titleMedium, "titleSmall" to t.titleSmall,
        "bodyLarge" to t.bodyLarge, "bodyMedium" to t.bodyMedium, "bodySmall" to t.bodySmall,
        "labelLarge" to t.labelLarge, "labelMedium" to t.labelMedium, "labelSmall" to t.labelSmall,
    )

    /** Source check. Only Type.kt (and the dock, in millimetres) may set a text size. */
    @Test
    fun setupScreensNameARoleNeverASize() {
        val files = listOf("ui/setup", "ui/settings", "ui/debug").flatMap { d ->
            File(main, d).walkTopDown().filter { it.extension == "kt" }.toList()
        } + File(main, "eval/IrBenchScreen.kt") + File(main, "ui/theme/PakkaComponents.kt")
        assertTrue(files.all { it.isFile } && files.size >= 9, "run from the app module")
        val banned = listOf(Regex("""\d(\.\d+)?\.sp\b"""), Regex("""\bfontSize\s*="""), Regex("""\bTextStyle\("""))
        val hits = files.flatMap { f ->
            f.readLines().withIndex().flatMap { (i, line) ->
                banned.filter { it.containsMatchIn(line) }.map { "${f.relativeTo(main)}:${i + 1}: ${line.trim()}" }
            }
        }
        assertEquals(emptyList(), hits)
    }

    @Test
    fun everyRoleIsMukta() {
        for ((name, style) in roles) assertEquals(Mukta, style.fontFamily, name)
    }

    @Test
    fun bodyTextIsReadableAndRoomy() {
        for ((name, style) in roles) assertTrue(style.fontSize.value >= 13f, "$name is ${style.fontSize}")
        assertEquals(18f, t.bodyLarge.fontSize.value)
        for ((name, style) in roles) {
            val k = style.lineHeight.value / style.fontSize.value
            when {
                name.startsWith("body") -> assertTrue(k >= 1.4f, "$name line height is $k em")
                name.startsWith("title") || name.startsWith("headline") -> assertTrue(k >= 1.3f, "$name line height is $k em")
            }
        }
        for (group in roles.chunked(3)) {
            val (l, m, s) = group.map { it.second.fontSize.value }
            assertTrue(l > m && m > s, "${group.map { it.first }}: $l, $m, $s")
        }
    }
}
