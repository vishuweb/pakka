package app.pakka.core.power

import app.pakka.core.power.RestoreEvent.Back
import app.pakka.core.power.RestoreEvent.Lost
import app.pakka.core.power.RestoreEvent.Tick
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A10 Step 2 (FR-PWR-1) and Step 3 (FR-PWR-6). */
class PlugEdgesTest {
    @Test
    fun twoSourcesReportingTheSameChangeGiveOneEdge() {
        val e = PlugEdges()
        assertNull(e.sample(true, 0), "plugged at start: nothing happened")
        assertEquals(Lost(1_000), e.sample(false, 1_000))
        assertNull(e.sample(false, 1_400), "the poll saw the same cut")
        assertEquals(Back(61_000), e.sample(true, 61_000))
        assertNull(e.sample(true, 62_000))
    }

    @Test
    fun startingOnBatteryCountsAsACutFromNow() {
        val e = PlugEdges()
        assertEquals(Lost(5_000), e.sample(false, 5_000))
        assertEquals(Back(70_000), e.sample(true, 70_000))
    }

    @Test
    fun theDrillPassesWhenTheDockSeesACutLongerThan10s() {
        val d = DrillCheck(startedAt = 0)
        assertEquals(DrillCheck.Result.WAITING, d.on(Tick(30_000)))
        assertEquals(DrillCheck.Result.CUT_SEEN, d.on(Lost(40_000)))
        assertEquals(DrillCheck.Result.CUT_SEEN, d.on(Tick(400_000)), "no time limit while the power is off")
        assertEquals(DrillCheck.Result.PASSED, d.on(Back(100_000)))
        assertEquals(DrillCheck.Result.PASSED, d.on(Tick(900_000)), "a result stays")
    }

    @Test
    fun aBlipDoesNotPassAndNoCutIn3MinutesFails() {
        val d = DrillCheck(startedAt = 0)
        d.on(Lost(10_000))
        assertEquals(DrillCheck.Result.WAITING, d.on(Back(15_000)), "5 s is a blip, not the drill")
        assertEquals(DrillCheck.Result.WAITING, d.on(Tick(179_999)))
        assertEquals(DrillCheck.Result.FAILED, d.on(Tick(180_000)))
        assertEquals(DrillCheck.Result.FAILED, d.on(Lost(200_000)), "a result stays")
    }

    @Test
    fun aCutBeforeTheDrillStartedDoesNotCount() {
        val d = DrillCheck(startedAt = 50_000)
        assertEquals(DrillCheck.Result.WAITING, d.on(Back(60_000)), "power back from a cut that began before the drill")
    }
}
