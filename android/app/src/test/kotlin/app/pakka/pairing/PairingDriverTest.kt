package app.pakka.pairing

import app.pakka.core.audio.BeepKind
import app.pakka.core.ir.Encoders
import app.pakka.core.model.AcState
import app.pakka.core.pairing.PairingResult
import app.pakka.demo.DemoIrPort
import app.pakka.demo.VirtualAc
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A13 Step 4 against the virtual AC (A20): it answers one hidden family, 100–600 ms after the frame. */
@OptIn(ExperimentalCoroutinesApi::class)
class PairingDriverTest {
    private class Rig(val driver: PairingDriver, val ac: VirtualAc, val announced: MutableList<Int>)

    private fun TestScope.rig(seed: Int, hidden: VirtualAc.Hidden): Rig {
        val clockNs = { testScheduler.currentTime * 1_000_000L }
        val ac = VirtualAc(Encoders.byId("LG"), backgroundScope, clock = clockNs, rng = Random(seed))
        ac.hide(hidden)
        val port = DemoIrPort(ac, clock = clockNs, pause = {})
        val announced = ArrayList<Int>()
        val driver = PairingDriver(
            ir = port, beeps = port, io = StandardTestDispatcher(testScheduler), now = clockNs,
            announce = { announced += 1 },
        )
        return Rig(driver, ac, announced)
    }

    @Test
    fun aRandomHiddenFamilyIsPairedRightTenTimesOutOfTen() = runTest {
        repeat(10) { seed ->
            val r = rig(seed, VirtualAc.Hidden.Random)
            val o = r.driver.pair(brandHint = null, acWasOn = false)
            val paired = assertIs<PairingResult.Paired>(o.result, "run $seed: ${o.result}")
            assertEquals(r.ac.answering!!.id, paired.id, "run $seed")
        }
    }

    @Test
    fun anAcThatAnswersNoFamilyIsNotSupportedThreeTimesOutOfThree() = runTest {
        repeat(3) { seed ->
            val o = rig(seed, VirtualAc.Hidden.None).driver.pair(brandHint = null, acWasOn = false)
            assertEquals(PairingResult.Unsupported, o.result, "run $seed")
            assertTrue(o.probes <= 15)
            assertEquals(null, o.placement)
        }
    }

    @Test
    fun theAcIsPutBackAsItWas() = runTest {
        val off = rig(1, VirtualAc.Hidden.Protocol("VOLTAS"))
        off.driver.pair(brandHint = null, acWasOn = false)
        assertEquals(false, off.ac.state.value.power)
        val on = rig(2, VirtualAc.Hidden.Protocol("GREE"))
        on.driver.pair(brandHint = null, acWasOn = true)
        assertEquals(AcState.COMFORT, on.ac.state.value)
    }

    @Test
    fun framesAreAtLeastHundredMsApartAndEveryProbeIsAnnounced() = runTest {
        val r = rig(3, VirtualAc.Hidden.Protocol("DAIKIN280"))
        val o = r.driver.pair(brandHint = null, acWasOn = false)
        assertTrue(o.txStartNs.size >= Encoders.sweepable(Long.MAX_VALUE).size)
        for (i in 1 until o.txStartNs.size) {
            assertTrue(o.txStartNs[i] - o.txEndNs[i - 1] >= 100_000_000L, "frame $i starts ${(o.txStartNs[i] - o.txEndNs[i - 1]) / 1e6} ms after the last")
        }
        assertTrue(r.announced.size >= o.probes + 1, "announced ${r.announced.size}, probes ${o.probes}")
    }

    @Test
    fun thePlacementCheckHearsFiveOfFiveAndTheBeepsAreLearned() = runTest {
        val o = rig(4, VirtualAc.Hidden.Protocol("MIDEA")).driver.pair(brandHint = null, acWasOn = false)
        assertEquals(5, o.placement!!.beeps)
        assertEquals(Placement.GOOD, o.placement!!.verdict)
        assertEquals(VirtualAc.TEMPLATES, o.templates)
    }

    @Test
    fun aBeepTemplateFromTheRemoteIsKeptForSet() = runTest {
        val fromRemote = app.pakka.core.audio.dsp.BeepTemplate(3_100, 80, 1)
        val o = rig(5, VirtualAc.Hidden.Protocol("LG")).driver.pair(brandHint = "LG", acWasOn = false, setTemplate = fromRemote)
        assertEquals(fromRemote, o.templates[BeepKind.SET])
    }

    @Test
    fun stoppingEndsPairingAsAborted() = runTest {
        val r = rig(6, VirtualAc.Hidden.Random)
        val job = async { r.driver.pair(brandHint = null, acWasOn = false) }
        runCurrent()
        r.driver.stop()
        assertIs<PairingResult.Aborted>(job.await().result)
    }

    @Test
    fun checkingPlacementAgainSendsFiveAndPutsTheAcBack() = runTest {
        val r = rig(7, VirtualAc.Hidden.Protocol("SAMSUNG_AC"))
        val o = r.driver.checkPlacement("SAMSUNG_AC", acWasOn = false)
        assertEquals(PlacementResult(5), o.placement)
        assertEquals(6, o.txStartNs.size)   // 5 sends and the off frame
        assertEquals(false, r.ac.state.value.power)
        assertIs<PairingProgress.PlacementChecked>(r.driver.progress.value)
        val none = rig(8, VirtualAc.Hidden.None).driver.checkPlacement("SAMSUNG_AC", acWasOn = true)
        assertEquals(Placement.MOVE, none.placement!!.verdict)
    }

    @Test
    fun aStopWhileStillQueuedEndsBeforeTheFirstFrameAndTheNextRunIsNormal() = runTest {
        val r = rig(9, VirtualAc.Hidden.Random)
        r.driver.stop()
        val o = r.driver.pair(brandHint = null, acWasOn = false)
        assertIs<PairingResult.Aborted>(o.result)
        assertEquals(0, o.txStartNs.size)
        assertIs<PairingResult.Paired>(r.driver.pair(brandHint = null, acWasOn = false).result)
    }

    @Test
    fun placementVerdicts() {
        assertEquals(Placement.GOOD, PlacementResult(5).verdict)
        assertEquals(Placement.TILT, PlacementResult(4).verdict)
        assertEquals(Placement.TILT, PlacementResult(3).verdict)
        assertEquals(Placement.MOVE, PlacementResult(2).verdict)
        assertEquals(Placement.MOVE, PlacementResult(0).verdict)
    }
}
