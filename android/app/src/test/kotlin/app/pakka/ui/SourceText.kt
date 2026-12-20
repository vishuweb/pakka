package app.pakka.ui

import java.io.File

/** The app's main sources, for the checks that read them (the tests run from the app module). */
internal val MAIN = File("src/main/kotlin/app/pakka")

/** Every .kt file under [dir] (relative to [MAIN]); empty if the folder doesn't exist yet. */
internal fun ktFiles(dir: String): List<File> =
    File(MAIN, dir).takeIf { it.isDirectory }?.walkTopDown()?.filter { it.extension == "kt" }?.toList().orEmpty()

/**
 * Kotlin source with its comments removed (line, block and nested block comments) and everything else kept, string
 * literals included. A "//" inside a string (a URL) is not a comment, and a char literal such as '"' opens no string.
 * Not a full lexer: strings inside a string template can flip the string state, which only matters if a comment
 * marker sits in that stretch. Line endings come out as "\n", so a checkout with CRLF files matches the same way.
 */
internal fun codeOnly(text: String): String {
    val src = text.replace("\r\n", "\n")
    val out = StringBuilder(src.length)
    var i = 0
    var depth = 0
    var quote: String? = null
    while (i < src.length) {
        val c = src[i]
        val q = quote
        when {
            depth > 0 -> when {
                src.startsWith("/*", i) -> { depth++; i += 2 }
                src.startsWith("*/", i) -> { depth--; i += 2 }
                else -> { if (c == '\n') out.append('\n'); i++ }
            }
            q != null -> when {
                q == "\"" && c == '\\' -> { out.append(src, i, minOf(i + 2, src.length)); i += 2 }
                src.startsWith(q, i) -> { out.append(q); i += q.length; quote = null }
                else -> { out.append(c); i++ }
            }
            src.startsWith("//", i) -> while (i < src.length && src[i] != '\n') i++
            src.startsWith("/*", i) -> { depth = 1; i += 2 }
            src.startsWith("\"\"\"", i) -> { quote = "\"\"\""; out.append(quote); i += 3 }
            c == '"' -> { quote = "\""; out.append(c); i++ }
            c == '\'' -> {
                val end = src.indexOf('\'', i + if (src.getOrNull(i + 1) == '\\') 3 else 2).let { if (it < 0) src.length - 1 else it }
                out.append(src, i, end + 1)
                i = end + 1
            }
            else -> { out.append(c); i++ }
        }
    }
    return out.toString()
}
