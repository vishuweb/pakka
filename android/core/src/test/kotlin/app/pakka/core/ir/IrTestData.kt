package app.pakka.core.ir

/** Test data and helpers shared by the encoder tests. */
object IrTestData {
    /** First non-comment line of a test resource. The first line of each file names its upstream source. */
    fun resource(path: String): String =
        checkNotNull(javaClass.getResourceAsStream(path)) { "missing $path" }
            .bufferedReader().readLines().first { it.isNotBlank() && !it.startsWith("#") }.trim()

    fun golden(name: String): IrPattern = GoldenTimings.parse(resource("/golden/$name"))

    fun capture(name: String): IntArray = resource("/raw/$name").split(',').map { it.trim().toInt() }.toIntArray()

    /**
     * Indexes where a real capture falls outside the upstream matcher's window around our frame:
     * ±25% (`kTolerance`), marks compared against our mark + 50 µs and spaces against our space
     * − 50 µs (`kMarkExcess`). Index -1 means the lengths differ.
     */
    fun outsideTolerance(ours: IntArray, capture: IntArray): List<Int> {
        val bad = ArrayList<Int>()
        if (ours.size != capture.size) bad += -1
        for (i in 0 until minOf(ours.size, capture.size)) {
            val want = if (i % 2 == 0) ours[i] + 50 else ours[i] - 50
            if (capture[i] < want * 0.75 || capture[i] > want * 1.25) bad += i
        }
        return bad
    }

    /** Data bits from (mark, space) pairs, the first mark at [start]; a space longer than [splitUs] is a 1. */
    fun bits(t: IntArray, start: Int, n: Int, splitUs: Int): List<Int> =
        (0 until n).map { if (t[start + 2 * it + 1] > splitUs) 1 else 0 }

    fun msbValue(bits: List<Int>): Long = bits.fold(0L) { acc, b -> (acc shl 1) or b.toLong() }

    fun msbBytes(bits: List<Int>): List<Int> = bits.chunked(8).map { msbValue(it).toInt() }

    fun lsbBytes(bits: List<Int>): List<Int> =
        bits.chunked(8).map { c -> c.foldIndexed(0) { i, acc, b -> acc or (b shl i) } }
}
