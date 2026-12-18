package app.pakka

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Android's regex engine (ICU) rejects a `{` or `}` that isn't part of a `{n}`, `{n,}` or `{n,m}` quantifier; desktop
 * Java accepts it. So a regex can pass every unit test here and still crash the app on a phone, as the alert queue's
 * did at launch. This test reads every regex literal in the app and core sources and checks for that.
 */
class RegexSourceTest {
    private val literal = Regex(
        "Regex\\(\\s*\"\"\"(.*?)\"\"\"|Regex\\(\\s*\"([^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+)\"|\"\"\"(.*?)\"\"\"\\.toRegex|\"([^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+)\"\\.toRegex",
        RegexOption.DOT_MATCHES_ALL,
    )

    @Test
    fun noRegexHasABraceAndroidWouldReject() {
        val roots = listOf(File("src/main/kotlin"), File("../core/src/main/kotlin"))
        assertTrue(roots.all { it.isDirectory }, "run from the app module")
        var checked = 0
        val bad = mutableListOf<String>()
        for (f in roots.flatMap { r -> r.walkTopDown().filter { it.extension == "kt" } }) {
            for (m in literal.findAll(f.readText())) {
                val g = m.groupValues
                val rx = when {
                    g[1].isNotEmpty() -> g[1]
                    g[3].isNotEmpty() -> g[3]
                    else -> unescape(g[2].ifEmpty { g[4] })
                }
                checked++
                strayBrace(rx)?.let { bad += "${f.name}: '$it' in $rx" }
            }
        }
        assertTrue(checked >= 10, "found only $checked regex literals; is the scan broken?")
        assertEquals(emptyList(), bad)
    }

    @Test
    fun theCheckFindsTheBraceThatCrashedTheQueue() {
        assertEquals('}', strayBrace("""\{"attempt":(\d+)}"""))
        assertEquals('{', strayBrace("""a{b"""))
        assertEquals(null, strayBrace("""\{"attempt":(\d+)\}"""))
        assertEquals(null, strayBrace("""[{}]x{2}y{1,}z{1,3}"""))
    }

    /** The first `{` or `}` outside a character class that is neither escaped nor part of a quantifier. */
    private fun strayBrace(rx: String): Char? {
        var i = 0
        while (i < rx.length) {
            when (rx[i]) {
                '\\' -> { i += 2; continue }
                '[' -> {
                    var j = i + 1
                    if (j < rx.length && rx[j] == '^') j++
                    if (j < rx.length && rx[j] == ']') j++
                    while (j < rx.length && rx[j] != ']') j += if (rx[j] == '\\') 2 else 1
                    i = j + 1
                    continue
                }
                '{' -> {
                    val q = Regex("""\{\d+(,\d*)?\}""").matchAt(rx, i) ?: return '{'
                    i = q.range.last + 1
                    continue
                }
                '}' -> return '}'
            }
            i++
        }
        return null
    }

    /** A plain Kotlin string literal's escapes, as the regex engine sees the result. */
    private fun unescape(s: String): String = Regex("""\\(.)""").replace(s) { m ->
        when (val c = m.groupValues[1]) {
            "\\", "\"", "$", "'" -> c
            "n" -> "\n"
            "t" -> "\t"
            else -> "\\" + c
        }
    }
}
