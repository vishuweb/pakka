package app.pakka.llm

import app.pakka.camera.HotGatedDisplay
import app.pakka.core.model.DisplayRead
import app.pakka.dock.DisplaySource
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ThermalGateTest {
    @Test
    fun headroomIsReadAtMostEvery10Seconds() {
        var now = 0L
        var reads = 0
        val g = ThermalGate({ reads++; 0.5f }, { now })
        g.hot(); now = 5_000; g.hot()
        assertEquals(1, reads)
        now = 10_000; g.hot()
        assertEquals(2, reads)
    }

    @Test
    fun hotMeansAbove085() {
        var v: Float? = 0.85f
        var now = 0L
        val g = ThermalGate({ v }, { now })
        assertFalse(g.hot())
        v = 0.86f; now += 10_000
        assertTrue(g.hot())
        v = null; now += 10_000
        assertFalse(g.hot(), "not reported is not hot")
        v = Float.NaN; now += 10_000
        assertFalse(g.hot())
    }

    @Test
    fun aHotPhoneTakesNoCameraBurst() = runTest {
        var prepared = 0
        var reads = 0
        val inner = object : DisplaySource {
            override fun prepare() { prepared++ }
            override suspend fun read(notBeforeNs: Long): DisplayRead? { reads++; return DisplayRead.Value(26, 0.9f) }
        }
        var hot = true
        val d = HotGatedDisplay(inner) { hot }
        d.prepare()
        assertNull(d.read(0))
        assertEquals(0 to 0, prepared to reads)
        hot = false
        d.prepare()
        assertEquals(DisplayRead.Value(26, 0.9f), d.read(0))
        assertEquals(1 to 1, prepared to reads)
    }
}
