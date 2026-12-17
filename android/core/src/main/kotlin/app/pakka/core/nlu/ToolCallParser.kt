package app.pakka.core.nlu

/**
 * Parses model output into tool calls. Accepts a JSON array of calls, one call object, or {"tool_calls": [...]}.
 * A call is {"name": ..., "arguments" | "args" | "parameters": {...}} or {"function": {"name": ..., "arguments": ...}};
 * arguments may also be a JSON string holding an object. Anything else is null (malformed -> Clarify(VALUE)).
 */
object ToolCallParser {
    fun parse(json: String): List<ToolCall>? {
        val root = Json.parse(json) ?: return null
        val list: List<Any?> = when (root) {
            is List<*> -> root
            is Map<*, *> -> (root["tool_calls"] as? List<*>) ?: listOf(root)
            else -> return null
        }
        return list.map { toCall(it) ?: return null }
    }

    private fun toCall(o: Any?): ToolCall? {
        var obj = o as? Map<*, *> ?: return null
        (obj["function"] as? Map<*, *>)?.let { obj = it }
        val name = obj["name"] as? String ?: return null
        val rawArgs = obj["arguments"] ?: obj["args"] ?: obj["parameters"]
        val args: Map<*, *> = when (rawArgs) {
            null -> emptyMap<String, Any?>()
            is Map<*, *> -> rawArgs
            is String -> Json.parse(rawArgs) as? Map<*, *> ?: return null
            else -> return null
        }
        return ToolCall(name, args.entries.associate { (k, v) -> (k as String) to v })
    }
}

/** A small strict JSON reader (no library in :core). Objects -> Map, arrays -> List, whole numbers -> Long, others -> Double. */
internal object Json {
    private const val MAX_DEPTH = 32

    fun parse(s: String): Any? = try {
        val r = Reader(s)
        r.ws()
        val v = r.value(0)
        r.ws()
        if (r.i != s.length) null else v
    } catch (e: IllegalArgumentException) {
        null
    }

    private class Reader(val s: String) {
        var i = 0

        fun ws() { while (i < s.length && s[i] in " \t\r\n") i++ }
        fun fail(): Nothing = throw IllegalArgumentException("bad JSON at $i")
        fun expect(c: Char) { if (i >= s.length || s[i] != c) fail(); i++ }

        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH || i >= s.length) fail()
            return when (s[i]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> num()
            }
        }

        fun lit(word: String, v: Any?): Any? { if (!s.startsWith(word, i)) fail(); i += word.length; return v }

        fun obj(depth: Int): Map<String, Any?> {
            expect('{'); ws()
            val m = LinkedHashMap<String, Any?>()
            if (i < s.length && s[i] == '}') { i++; return m }
            while (true) {
                ws(); val k = str(); ws(); expect(':'); ws()
                m[k] = value(depth + 1); ws()
                if (i < s.length && s[i] == ',') { i++; continue }
                expect('}'); return m
            }
        }

        fun arr(depth: Int): List<Any?> {
            expect('['); ws()
            val l = ArrayList<Any?>()
            if (i < s.length && s[i] == ']') { i++; return l }
            while (true) {
                ws(); l += value(depth + 1); ws()
                if (i < s.length && s[i] == ',') { i++; continue }
                expect(']'); return l
            }
        }

        fun str(): String {
            expect('"')
            val b = StringBuilder()
            while (true) {
                if (i >= s.length) fail()
                when (val c = s[i++]) {
                    '"' -> return b.toString()
                    '\\' -> {
                        if (i >= s.length) fail()
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> b.append(e)
                            'b' -> b.append('\b'); 'f' -> b.append('\u000C'); 'n' -> b.append('\n')
                            'r' -> b.append('\r'); 't' -> b.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) fail()
                                b.append(s.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: fail()); i += 4
                            }
                            else -> fail()
                        }
                    }
                    else -> if (c < ' ') fail() else b.append(c)
                }
            }
        }

        fun num(): Any {
            val start = i
            if (i < s.length && s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            val t = s.substring(start, i)
            if (t.isEmpty() || t == "-") fail()
            val whole = t.none { it in ".eE" }
            return (if (whole) t.toLongOrNull() else null) ?: t.toDoubleOrNull() ?: fail()
        }
    }
}
