package app.pakka.core.ir

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class GoldenTimingsTest {
    @Test
    fun mergesAdjacentEntriesAndDropsTheFinalGap() {
        val p = GoldenTimings.parse("f38000d50m8500s4250m550s550s100m550m10s50300")
        assertEquals(38_000, p.carrierHz)
        assertContentEquals(intArrayOf(8500, 4250, 550, 650, 560), p.timingsUs)
    }
}
