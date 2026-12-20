package app.pakka.ui

import app.pakka.core.ir.Encoders
import app.pakka.setup.SetupCopy
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * G1: no developer word reaches a user screen. Reads the string literals of the files that hold user copy (not a
 * Compose test: the app has no UI test runner) and checks each against [BANNED] and the [TEMPLATE] rule. The Developer
 * screen (ui/debug) and the eval build (eval/) are exempt by path.
 */
class UserCopyTest {
    /** One string literal: [text] with each template replaced by '#', and the templates' code. */
    data class Literal(val line: Int, val text: String, val templates: List<String>)

    /**
     * A small comment-aware lexer: skips // and nested block comments and char literals, reads "…" and """…""" strings,
     * and returns string literals found inside a template (the "%.1f" in "${"%.1f".format(x)}") as literals of their own.
     * Not a full Kotlin parser; [commentsAndTemplateCodeAreNotCopy] checks the edges this test relies on.
     */
    private class Lexer(private val src: String) {
        val out = mutableListOf<Literal>()
        private var i = 0

        fun run(): List<Literal> {
            code(inTemplate = false)
            return out
        }

        private fun lineAt(p: Int) = src.take(p).count { it == '\n' } + 1

        private fun code(inTemplate: Boolean) {
            var depth = 0
            while (i < src.length) {
                val c = src[i]
                when {
                    src.startsWith("//", i) -> while (i < src.length && src[i] != '\n') i++
                    src.startsWith("/*", i) -> {
                        var d = 1
                        i += 2
                        while (i < src.length && d > 0) {
                            when {
                                src.startsWith("/*", i) -> { d++; i += 2 }
                                src.startsWith("*/", i) -> { d--; i += 2 }
                                else -> i++
                            }
                        }
                    }
                    src.startsWith("\"\"\"", i) -> { i += 3; string(raw = true) }
                    c == '"' -> { i++; string(raw = false) }
                    c == '\'' -> {
                        i++
                        if (i < src.length && src[i] == '\\') i += 2 else i++
                        while (i < src.length && src[i] != '\'') i++
                        i++
                    }
                    c == '{' -> { depth++; i++ }
                    c == '}' -> {
                        i++
                        if (inTemplate && depth == 0) return
                        depth--
                    }
                    else -> i++
                }
            }
        }

        private fun string(raw: Boolean) {
            val start = i
            val text = StringBuilder()
            val templates = mutableListOf<String>()
            val close = if (raw) "\"\"\"" else "\""
            while (i < src.length) {
                when {
                    src.startsWith(close, i) -> { i += close.length; break }
                    !raw && src[i] == '\\' -> {
                        if (i + 1 < src.length) text.append(if (src[i + 1] == 'n') '\n' else src[i + 1])
                        i += 2
                    }
                    src.startsWith("\${", i) -> {
                        val s = i + 2
                        i = s
                        code(inTemplate = true)
                        templates += src.substring(s, i - 1)
                        text.append('#')
                    }
                    src[i] == '$' && i + 1 < src.length && (src[i + 1].isLetter() || src[i + 1] == '_') -> {
                        val s = i + 1
                        i++
                        while (i < src.length && (src[i].isLetterOrDigit() || src[i] == '_')) i++
                        templates += src.substring(s, i)
                        text.append('#')
                    }
                    else -> { text.append(src[i]); i++ }
                }
            }
            out += Literal(lineAt(start), text.toString(), templates)
        }
    }

    private fun literals(src: String) = Lexer(src).run()

    private val banned = listOf(
        Regex("(?i)\\bfamil(y|ies)\\b"),
        Regex("\\bIR\\b"),
        Regex("(?i)\\bemitter\\b"),
        Regex("(?i)\\brelay\\b"),
        Regex("(?i)\\bcrop(s|ped)?\\b"),
        Regex("(?i)\\bframes?\\b"),
        Regex("(?i)\\bprob(e|es|ed|ing)\\b"),
        Regex("(?i)\\bthis build\\b"),
        Regex("(?i)\\btoken\\b"),
        Regex("\\d+\\.\\d+\\s*%|%\\.\\d+f|#\\s*%"),
        Regex("\\b(COOL|DRY|HEAT|AUTO)\\b"),
        Regex("(?i)display crop"),
        Regex("(?i)power-cut recovery"),
    )

    /** A template that shows a raw id or a raw enum name, unless it goes through a function that names it. */
    private val rawId = Regex("""(^|\.)id$|Id$|\.name$""")
    private val namers = listOf("SetupCopy.acName(", "SetupCopy.name(", "acName(", "labelName(")

    /** (file name, masked text) pairs that are stored, never shown. */
    private val allow = setOf("Setup.kt" to "v1;label=#")

    private fun problems(file: String, src: String): List<String> = literals(src).flatMap { l ->
        if ((file to l.text) in allow) return@flatMap emptyList()
        banned.filter { it.containsMatchIn(l.text) }.map { "$file:${l.line} \"${l.text}\" matches ${it.pattern}" } +
            l.templates.map { it.trim() }.filter { t -> rawId.containsMatchIn(t) && namers.none { t.startsWith(it) } }
                .map { "$file:${l.line} \"${l.text}\" shows a raw id or enum name: \${$it}" }
    }

    private fun userFiles(): List<File> =
        (ktFiles("ui/setup") + ktFiles("ui/settings") + ktFiles("ui/dock").filter { it.name != "StatesGallery.kt" }) +
            listOf("setup/Setup.kt", "setup/FirstRun.kt", "alerts/AlertsCopy.kt", "camera/CropSetup.kt", "demo/DemoMode.kt", "dock/DockService.kt")
                .map { File(MAIN, it) }

    @Test
    fun noDeveloperWordReachesAUserScreen() {
        val files = userFiles()
        for (f in files) assertTrue(f.isFile, "$f")
        val count = files.sumOf { literals(it.readText()).size }
        assertTrue(count >= 300, "only $count literals scanned: the scan is broken")
        assertEquals(emptyList(), files.flatMap { problems(it.name, it.readText()) })
    }

    @Test
    fun theCheckCatchesTheOldLines() {
        val old = listOf(
            "\"This phone has no IR emitter, so it can pair only the virtual AC in demo mode.\"",
            "\"Forget the crop (camera off for the display)\"",
            "\"\${r.id}, \${\"%.1f\".format(r.p * 100)}% after \${o.probes} tries\"",
            "\"\${ac.mode.name} · \${ac.fan.name}\"",
            "\" (not raised by this build yet)\"",
            "\"Each frame is read on this phone and deleted\"",
            "\"\${view.waiting} alert(s) waiting on the phone for the relay.\"",
        )
        for (src in old) assertTrue(problems("Old.kt", "val x = $src").isNotEmpty(), src)
    }

    @Test
    fun commentsAndTemplateCodeAreNotCopy() {
        assertEquals(emptyList(), problems("A.kt", "/** Sets the crop. */\nval a = 1 // the relay\n/* a /* nested crop */ frame */"))
        assertEquals(emptyList(), problems("A.kt", "val s = \"Try \${p.probe}\""), "template code is not shown text")
        assertEquals(listOf("\""), literals("val q = '\"'\nval s = \"\\\"\"").map { it.text }, "a char literal opens no string")
        assertTrue(literals("val s = \"\${\"%.1f\".format(x)}%\"").any { it.text == "%.1f" }, "the nested literal is found")
        assertEquals(listOf("https://x", "crop"), literals("val u = \"https://x\"; val c = \"crop\"").map { it.text }, "// in a string is no comment")
        assertEquals(listOf("a#b#"), literals("val s = \"a\$name b\${x + 1}\"").map { it.text.replace(" ", "") })
    }

    @Test
    fun acNamesNeverShowARawId() {
        for (id in Encoders.all.map { it.id } + Encoders.toggleOnly) {
            assertTrue(Regex("^(LG|[A-Z][a-z]+)$").matches(SetupCopy.acName(id)), "$id reads as \"${SetupCopy.acName(id)}\"")
        }
    }
}
