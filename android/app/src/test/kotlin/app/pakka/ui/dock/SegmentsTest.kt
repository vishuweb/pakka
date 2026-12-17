package app.pakka.ui.dock

import app.pakka.ui.dock.Segment.A
import app.pakka.ui.dock.Segment.B
import app.pakka.ui.dock.Segment.C
import app.pakka.ui.dock.Segment.D
import app.pakka.ui.dock.Segment.E
import app.pakka.ui.dock.Segment.F
import app.pakka.ui.dock.Segment.G
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** UI-UX §3.2 digit rules. */
class SegmentsTest {
    @Test
    fun digitRules() {
        assertEquals(setOf(A, F, G, E, D, C), Segments.of(6), "a 6 has its top segment")
        assertEquals(setOf(A, B, C, D, F, G), Segments.of(9), "a 9 has its bottom segment")
        assertEquals(setOf(A, B, C), Segments.of(7), "a 7 has three segments")
        assertEquals(setOf(B, C), Segments.of(1))
        assertEquals(Segment.entries.toSet(), Segments.of(8))
        assertEquals(setOf(A, B, G, E, D), Segments.of(2))
    }

    @Test
    fun allTenDigitsDiffer() {
        assertEquals(10, (0..9).map { Segments.of(it) }.toSet().size)
        assertFailsWith<IllegalArgumentException> { Segments.of(10) }
    }

    @Test
    fun proportions() {
        assertEquals(0.14f, Segments.THICKNESS)
        assertEquals(0.56f, Segments.WIDTH)
    }
}
