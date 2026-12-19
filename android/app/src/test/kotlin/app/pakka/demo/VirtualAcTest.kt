package app.pakka.demo

import app.pakka.core.audio.BeepKind
import app.pakka.core.audio.dsp.BeepClassifier
import app.pakka.core.ir.Encoders
import app.pakka.core.ir.IrPattern
import app.pakka.core.model.AcMode
import app.pakka.core.model.AcState
import app.pakka.core.model.FanLevel
import app.pakka.core.verify.VerifyWindow
import app.pakka.ui.dock.DeviceGlyph
import app.pakka.ui.dock.DockUiState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class VirtualAcTest {
    private val lg = Encoders.byId("LG")
    private val classifier = BeepClassifier(VirtualAc.TEMPLATES)

    /** Background work (the scheduled beep) isn't run by advanceUntilIdle, so step the clock past it. */
    private fun TestScope.settle() {
        testScheduler.advanceTimeBy(2_000)
        testScheduler.runCurrent()
    }

    private fun TestScope.ns() = testScheduler.currentTime * 1_000_000L

    private fun TestScope.ac(played: MutableList<Long>? = null, seed: Int = 7) =
        VirtualAc(lg, backgroundScope, clock = { ns() }, rng = Random(seed), play = { played?.add(ns()) })

    @Test
    fun aFrameFromItsGridSetsTheStateAndBeepsAfter300Ms() = runTest {
        val ac = ac()
        val target = AcState.COMFORT.copy(tempC = 24, fan = FanLevel.HIGH)
        val end = ns() + lg.frameMs * 1_000_000L
        assertTrue(ac.receive(lg.encode(target), end))
        assertEquals(target, ac.state.value)
        val heard = ac.beeps(afterNs = end, windowMs = 1_200)
        assertEquals(1, heard.size)
        assertEquals(end + 300_000_000L, heard[0].onsetNs)
        assertTrue(VerifyWindow().contains(end, heard[0].onsetNs))
        assertEquals(BeepKind.START, classifier.classify(heard[0]), "on from off is the start beep")
    }

    @Test
    fun everyComfortRangeStateOfEveryFamilyRoundTrips() = runTest {
        for (enc in Encoders.all) {
            val ac = VirtualAc(enc, backgroundScope, clock = { ns() })
            for (t in 18..30) {
                val s = AcState.COMFORT.copy(tempC = t)
                assertTrue(ac.receive(enc.encode(s), ns()), "${enc.id} at $t")
                assertEquals(s, ac.state.value, "${enc.id} at $t")
            }
            val dry = AcState.COMFORT.copy(mode = AcMode.DRY, tempC = 25, fan = FanLevel.LOW)
            assertTrue(ac.receive(enc.encode(dry), ns()), "${enc.id} dry")
            assertEquals(AcMode.DRY, ac.state.value.mode)
        }
    }

    @Test
    fun anUnknownPatternIsIgnored() = runTest {
        val ac = ac()
        val before = ac.state.value
        assertFalse(ac.receive(IrPattern(38_000, intArrayOf(9000, 4500, 560)), ns()))
        assertFalse(ac.receive(Encoders.byId("GREE").encode(AcState.COMFORT), ns()), "another family's frame")
        assertEquals(before, ac.state.value)
        assertEquals(emptyList(), ac.beeps(ns(), 1_200))
    }

    @Test
    fun offGivesTheStopBeepAndAChangeWhileOnTheSetBeep() = runTest {
        val ac = ac()
        ac.receive(lg.encode(AcState.COMFORT), ns())
        settle()
        val t1 = ns()
        ac.receive(lg.encode(AcState.COMFORT.copy(tempC = 25)), t1)
        assertEquals(BeepKind.SET, classifier.classify(ac.beeps(t1, 1_200).single()))
        val t2 = ns()
        ac.receive(requireNotNull(lg.discreteOff), t2)
        assertFalse(ac.state.value.power)
        assertEquals(25, ac.state.value.tempC, "off keeps the rest of the state")
        assertEquals(BeepKind.STOP, classifier.classify(ac.beeps(t2, 1_200).single()))
    }

    @Test
    fun beepsWaitsForTheBeepAndOnlyReturnsBeepsInTheWindow() = runTest {
        val ac = ac()
        val end = ns()
        ac.receive(lg.encode(AcState.COMFORT), end)
        assertEquals(emptyList(), ac.beeps(afterNs = end + 400_000_000L, windowMs = 1_000), "the beep came before the window")
        val t = ns()
        ac.receive(lg.encode(AcState.COMFORT.copy(tempC = 22)), t)
        val heard = ac.beeps(t, 1_200)
        assertEquals(1, heard.size)
        assertTrue(ns() >= heard[0].onsetNs, "returns only once the beep has sounded")
        val quiet = ns()
        assertEquals(emptyList(), ac.beeps(quiet, 1_200))
        assertEquals(quiet + 1_200_000_000L, ns(), "nothing heard: waits the whole window")
    }

    @Test
    fun theBeepIsPlayedAtItsOnset() = runTest {
        val played = mutableListOf<Long>()
        val ac = ac(played)
        val end = ns() + 50_000_000L
        ac.receive(lg.encode(AcState.COMFORT), end)
        settle()
        assertEquals(listOf(end + 300_000_000L), played)
    }

    @Test
    fun aHiddenProtocolAnswersOnlyItsFramesAfter100To600Ms() = runTest {
        val ac = ac()
        ac.hide(VirtualAc.Hidden.Protocol("GREE"))
        assertEquals("GREE", ac.answering?.id)
        val t = ns()
        assertFalse(ac.receive(lg.encode(AcState.COMFORT), t))
        assertTrue(ac.receive(Encoders.byId("GREE").encode(AcState.COMFORT), t))
        val d = ac.beeps(t, 1_200).single().onsetNs - t
        assertTrue(d in 100_000_000L..600_000_000L, "delay $d")
    }

    @Test
    fun aRandomHiddenProtocolIsOneSweepableFamilyAndAnswersOnlyThatFamily() = runTest {
        val seen = mutableSetOf<String>()
        for (seed in 1..12) {
            val ac = ac(seed = seed)
            ac.hide(VirtualAc.Hidden.Random)
            val id = requireNotNull(ac.answering).id
            seen += id
            val answered = Encoders.all.filter { ac.receive(it.encode(AcState.COMFORT), ns()) }.map { it.id }
            assertEquals(listOf(id), answered)
        }
        assertTrue(seen.size > 1, "different seeds hide different families: $seen")
    }

    @Test
    fun hiddenNoneNeverAnswers() = runTest {
        val ac = ac()
        ac.hide(VirtualAc.Hidden.None)
        assertNull(ac.answering)
        for (e in Encoders.all) assertFalse(ac.receive(e.encode(AcState.COMFORT), ns()))
    }

    @Test
    fun unpluggedItIgnoresEveryFrameAndPluggedBackInItAnswersTheSameFrame() = runTest {
        val played = mutableListOf<Long>()
        val ac = ac(played)
        assertFalse(ac.unplugged.value, "plugged in by default")
        val frame = lg.encode(AcState.COMFORT.copy(tempC = 24))
        ac.unplug(true)
        assertTrue(ac.unplugged.value)
        val before = ac.state.value
        val t = ns()
        assertFalse(ac.receive(frame, t))
        assertFalse(ac.receive(requireNotNull(lg.discreteOff), t), "not even the off frame")
        assertEquals(before, ac.state.value)
        assertEquals(emptyList(), ac.beeps(t, 1_200))
        settle()
        assertEquals(emptyList(), played, "no beep scheduled")

        ac.unplug(false)
        assertFalse(ac.unplugged.value)
        val t2 = ns()
        assertTrue(ac.receive(frame, t2))
        assertEquals(AcState.COMFORT.copy(tempC = 24), ac.state.value)
        assertEquals(t2 + 300_000_000L, ac.beeps(t2, 1_200).single().onsetNs)
    }

    @Test
    fun theDemoPortGetsNoBeepFromAnUnpluggedAc() = runTest {
        val ac = ac()
        ac.unplug(true)
        val port = DemoIrPort(ac, clock = { ns() }, pause = {})
        val tx = port.transmit(lg.encode(AcState.COMFORT))
        assertTrue(tx.ok, "the IR left the phone; only the AC didn't answer")
        assertEquals(VirtualAc.INITIAL, ac.state.value)
        assertEquals(emptyList(), port.beeps(tx.endNs, 1_200))
    }

    @Test
    fun theDemoPortSendsToTheVirtualAcAndHearsItsBeeps() = runTest {
        val ac = ac()
        val port = DemoIrPort(ac, clock = { ns() }, pause = {})
        assertTrue(port.carrierRanges().any { 38_000 in it })
        val p = lg.encode(AcState.COMFORT)
        val tx = port.transmit(p)
        assertTrue(tx.ok)
        assertEquals(p.durationUs * 1_000L, tx.endNs - tx.startNs)
        assertEquals(AcState.COMFORT, ac.state.value)
        assertEquals(tx.endNs + 300_000_000L, port.beeps(tx.endNs, 1_200).single().onsetNs)
    }

    @Test
    fun demoModeStartsWithoutAnIrEmitterOrWhenSwitchedOn() {
        assertTrue(DemoMode.on(hasIrEmitter = false, switchedOn = false))
        assertTrue(DemoMode.on(hasIrEmitter = true, switchedOn = true))
        assertFalse(DemoMode.on(hasIrEmitter = true, switchedOn = false))
    }

    @Test
    fun resultStatesCarryTheSimulatedLabel() {
        assertEquals("Demo", DemoMode.DEMO)   // the dock's demo pill (D-19)
        assertEquals("virtual AC", DemoMode.VIRTUAL_AC)
        assertEquals("Simulated result", DemoMode.resultLabel(DockUiState.Acknowledged(26)))
        assertEquals("Simulated result", DemoMode.resultLabel(DockUiState.Failed(DeviceGlyph.AC)))
        assertNull(DemoMode.resultLabel(DockUiState.IdleDay(26)))
    }
}
