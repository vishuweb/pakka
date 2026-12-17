package app.pakka.core.ir

/**
 * Parses an IRremoteESP8266 `IRsendTest::outputStr()` string ("f38000d50m8500s4250..."):
 * adjacent marks or spaces are merged and the final gap is dropped, so the result starts and
 * ends with a mark.
 */
object GoldenTimings {
    private val head = Regex("""^f(\d+)d\d+""")
    private val entry = Regex("""([ms])(\d+)""")

    fun parse(outputStr: String): IrPattern {
        val h = requireNotNull(head.find(outputStr)) { "no carrier header" }
        val out = ArrayList<Int>()
        for (t in entry.findAll(outputStr.substring(h.value.length))) {
            val isMark = t.groupValues[1] == "m"
            val d = t.groupValues[2].toInt()
            when {
                out.isEmpty() -> if (isMark) out.add(d)
                (out.size % 2 == 1) == isMark -> out[out.size - 1] = out.last() + d
                else -> out.add(d)
            }
        }
        if (out.size % 2 == 0) out.removeAt(out.size - 1)
        return IrPattern(h.groupValues[1].toInt(), out.toIntArray())
    }
}
