package app.pakka.ui.dock

import app.pakka.ui.theme.DockDimens

/** Seven-segment layout: A top, B upper right, C lower right, D bottom, E lower left, F upper left, G middle. */
enum class Segment { A, B, C, D, E, F, G }

/** UI-UX §3.2 digit rules: a 6 has its top, a 9 its bottom, a 7 three segments; no ghost segments. */
object Segments {
    /** Segment thickness as a share of the digit height. */
    const val THICKNESS = 0.14f

    /** Digit width as a share of the digit height. */
    const val WIDTH = DockDimens.DIGIT_WIDTH

    private val table: List<Set<Segment>> = listOf(
        "ABCDEF", "BC", "ABGED", "ABGCD", "FGBC", "AFGCD", "AFGEDC", "ABC", "ABCDEFG", "ABCDFG",
    ).map { s -> s.map { Segment.valueOf(it.toString()) }.toSet() }

    fun of(digit: Int): Set<Segment> {
        require(digit in 0..9) { "not a digit: $digit" }
        return table[digit]
    }
}
