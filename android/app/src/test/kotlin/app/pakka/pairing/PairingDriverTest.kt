package app.pakka.pairing

import app.pakka.audio.MicBeepSource
import app.pakka.core.audio.BeepEvent
import app.pakka.core.audio.BeepKind
import app.pakka.core.ir.Encoders
import app.pakka.core.model.AcState
import app.pakka.core.model.DisplayRead
import app.pakka.core.pairing.PairingResult
import app.pakka.core.verify.OutcomeLevel
import app.pakka.demo.DemoIrPort
import app.pakka.demo.VirtualAc
import app.pakka.dock.BeepSource
import app.pakka.dock.DisplaySource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A13 Step 4 against the virtual AC (A20): it answers one hidden family, 100–600 ms after the frame. */
@OptIn(ExperimentalCoroutinesApi::class)
class PairingDriverTest {
    /** [seen]: the progress at each announce; [announcedAtMs]: the virtual time of each announce. */
    private class Rig(
        val driver: PairingDriver, val ac: VirtualAc, val announced: MutableList<Int>,
        val seen: List<PairingProgress>, val announcedAtMs: List<Long>,
    )

    /**
     * P2: beeps heard the way the phone's mic hears them. [arm] waits for the recorder to start and the noise-floor
     * lead; [beeps] waits out the whole window and the detector's tail, even when a beep came early. While [missed]
     * is true a window's beeps are dropped, as beeps the mic didn't catch.
     */
    private class MicPaced(private val inner: BeepSource, private val clockNs: () -> Long, private val missed: () -> Boolean) : BeepSource {
        override suspend fun arm() = delay(PairingEta.MIC_START_STOP_MS + MicBeepSource.LEAD_MS)

        override suspend fun beeps(afterNs: Long, windowMs: Long): List<BeepEvent> {
            val heard = inner.beeps(afterNs, windowMs)
            val endMs = (afterNs + windowMs * 1_000_000L - clockNs() + 999_999) / 1_000_000L
            delay(endMs.coerceAtLeast(0) + MicBeepSource.TAIL_MS)
            return if (missed()) emptyList() else heard
        }
    }

    /**
     * [paced]: the earcon takes its time and the beeps come through [MicPaced], as on the phone. [missConfirms]: the
     * confirm sends (counted from 1) whose beep the mic misses.
     */
    private fun TestScope.rig(
        seed: Int, hidden: VirtualAc.Hidden, display: ((VirtualAc) -> DisplaySource)? = null,
        paced: Boolean = false, missConfirms: Set<Int> = emptySet(), delayMs: LongRange = 100L..600L,
    ): Rig {
        val clockNs = { testScheduler.currentTime * 1_000_000L }
        val ac = VirtualAc(Encoders.byId("LG"), backgroundScope, clock = clockNs, rng = Random(seed), hiddenDelayMs = delayMs)
        ac.hide(hidden)
        val port = DemoIrPort(ac, clock = clockNs, pause = {})
        val announced = ArrayList<Int>()
        val seen = ArrayList<PairingProgress>()
        val at = ArrayList<Long>()
        lateinit var driver: PairingDriver
        val beeps = if (!paced) port else MicPaced(port, clockNs) {
            (driver.progress.value as? PairingProgress.Confirming)?.attempt in missConfirms
        }
        driver = PairingDriver(
            ir = port, beeps = beeps, display = display?.invoke(ac), io = StandardTestDispatcher(testScheduler), now = clockNs,
            announce = {
                announced += 1
                seen += driver.progress.value
                at += testScheduler.currentTime
                if (paced) delay(PairingEta.ANNOUNCE_MS)
            },
        )
        return Rig(driver, ac, announced, seen, at)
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

    /** The LG (20 Dec, raw audio) beeps 0-50 ms after the transmit call returns: pairing has to hear that beep. */
    @Test
    fun anAcThatBeepsAtOnceIsPairedAndPassesThePlacementCheck() = runTest {
        repeat(5) { seed ->
            val r = rig(seed, VirtualAc.Hidden.Random, paced = true, delayMs = 5L..30L)
            val o = r.driver.pair(brandHint = null, acWasOn = false)
            val paired = assertIs<PairingResult.Paired>(o.result, "run $seed: ${o.result}")
            assertEquals(r.ac.answering!!.id, paired.id, "run $seed")
            assertEquals(OutcomeLevel.ACKNOWLEDGED, o.confirm, "run $seed")
            assertEquals(PlacementResult(5, 5), o.placement, "run $seed")
            for (k in listOf(BeepKind.SET, BeepKind.START, BeepKind.STOP)) {
                assertEquals(VirtualAc.TEMPLATES.getValue(k).freqHz, o.templates[k]?.freqHz, "run $seed: $k learned from the AC's beep")
            }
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
        val o1 = off.driver.pair(brandHint = null, acWasOn = false)
        assertEquals(false, off.ac.state.value.power)
        val on = rig(2, VirtualAc.Hidden.Protocol("GREE"))
        val o2 = on.driver.pair(brandHint = null, acWasOn = true)
        assertEquals(AcState.COMFORT, on.ac.state.value)
        assertEquals(null, o1.shownC, "beep only: no display value")
        assertEquals(null, o2.shownC, "beep only: no display value")
    }

    /** P1: a pairing confirmed by the display keeps the number the display showed, for the result screen. */
    @Test
    fun aDisplayReadingKeepsTheValueItShowed() = runTest {
        val r = rig(10, VirtualAc.Hidden.Protocol("VOLTAS"), display = { ac ->
            object : DisplaySource {
                override suspend fun read(notBeforeNs: Long): DisplayRead = DisplayRead.Value(ac.state.value.tempC, 1f)
            }
        })
        val o = r.driver.pair(brandHint = null, acWasOn = false)
        assertEquals(r.ac.answering!!.id, assertIs<PairingResult.Paired>(o.result).id)
        assertEquals(OutcomeLevel.VERIFIED, o.confirm)
        assertEquals(25, o.shownC)
        val again = r.driver.checkPlacement(r.ac.answering!!.id, acWasOn = false)
        assertEquals(null, again.shownC, "a placement check reads no display")
    }

    /** P2: each try carries the real budget, and the sweep (no best guess yet) comes first. */
    @Test
    fun everyTryCarriesTheBudgetAndTheSweepComesFirst() = runTest {
        val r = rig(11, VirtualAc.Hidden.Random)
        r.driver.pair(brandHint = null, acWasOn = false)
        assertEquals(PairingProgress.Trying(1, null, 0.0, 15), r.seen.first())
        val tries = r.seen.filterIsInstance<PairingProgress.Trying>()
        assertTrue(tries.isNotEmpty())
        assertTrue(tries.all { it.budget == 15 }, "$tries")
        assertTrue(tries.drop(1).all { it.bestId != null }, "only the sweep has no best guess: $tries")
        val confirms = r.seen.filterIsInstance<PairingProgress.Confirming>()
        assertTrue(confirms.isNotEmpty())
        assertTrue(confirms.all { it.budget == 15 && it.probes in 1..15 }, "a confirm carries the tries made and the budget: $confirms")
    }

    /** P2: the time shown at the first try is an upper bound on the whole run, put-backs and placement check included. */
    @Test
    fun pairingEndsWithinTheTimeItShowed() = runTest {
        repeat(10) { seed ->
            val r = rig(20 + seed, VirtualAc.Hidden.Random)
            r.driver.pair(brandHint = null, acWasOn = seed % 2 == 0)
            val shown = PairingEta.msLeft(r.seen.first())!!
            val took = testScheduler.currentTime - r.announcedAtMs.first()
            assertTrue(took <= shown, "run $seed took $took ms, showed $shown ms")
        }
    }

    /**
     * P2: every time the screen shows covers the rest of the run on the phone: the earcon, the mic's start and lead
     * before each send and its tail after each window. Also when a confirm beep is missed: at send 1 (pairing goes
     * back to tries) or at send 2 (the code is confirmed twice more). A placement check alone too.
     */
    @Test
    fun everyTimeShownCoversTheRestOfTheRunWithTheMicsOwnWaits() = runTest {
        for (missed in listOf(emptySet(), setOf(1), setOf(2))) repeat(5) { seed ->
            val r = rig(40 + seed, VirtualAc.Hidden.Random, paced = true, missConfirms = missed)
            val o = r.driver.pair(brandHint = null, acWasOn = seed % 2 == 0)
            assertIs<PairingResult.Paired>(o.result, "missed $missed, run $seed")
            val end = testScheduler.currentTime
            r.seen.zip(r.announcedAtMs).forEach { (p, at) ->
                PairingEta.msLeft(p)?.let { shown ->
                    assertTrue(end - at <= shown, "missed $missed, run $seed: $p showed $shown ms, took ${end - at} ms")
                }
            }
        }
        val again = rig(50, VirtualAc.Hidden.Protocol("MIDEA"), paced = true)
        val start = testScheduler.currentTime
        again.driver.checkPlacement("MIDEA", acWasOn = false)
        val shown = assertNotNull(PairingEta.msLeft(again.seen.first()))
        assertTrue(testScheduler.currentTime - start <= shown, "a recheck took ${testScheduler.currentTime - start} ms, showed $shown")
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
