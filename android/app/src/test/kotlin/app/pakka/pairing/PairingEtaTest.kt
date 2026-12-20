package app.pakka.pairing

import app.pakka.audio.MicBeepSource
import app.pakka.core.ir.Encoders
import app.pakka.core.pairing.PairingSession
import app.pakka.core.pairing.SweepScheduler
import app.pakka.core.pairing.Window
import app.pakka.core.verify.VerifyWindow
import app.pakka.ui.setup.PairingCopy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** P2: the time left is an upper bound built from the driver's own waits, so "under N minutes" stays true. */
class PairingEtaTest {
    private val frameMs = Encoders.all.maxOf { it.frameMs }.toLong()
    private val listenMs = Window().let { it.toMs + it.slackMs }.toLong()
    private val verifyMs = VerifyWindow().toMs.toLong()

    /** The mic's own waits around every window: the noise-floor lead before the send and the detector's tail after it. */
    private val micMs = MicBeepSource.LEAD_MS + MicBeepSource.TAIL_MS

    @Test
    fun fromTheSweepItIsUnderThreeMinutes() {
        val ms = assertNotNull(PairingEta.msLeft(PairingProgress.Trying(1, null, 0.0, 15)))
        assertEquals("under 3 minutes left", PairingCopy.timeLeft(ms), "$ms ms")
    }

    @Test
    fun theEstimateNeverGrowsAsPairingMovesOn() {
        val steps = listOf<PairingProgress>(PairingProgress.Trying(1, null, 0.0, 15)) +
            (2..9).map { PairingProgress.Trying(it, "LG", 0.5, 15) } +
            // A missed confirm beep sends pairing back to tries, then it confirms again.
            PairingProgress.Confirming("LG", 1, 9, 15) +
            (10..15).map { PairingProgress.Trying(it, "LG", 0.5, 15) } +
            PairingProgress.Confirming("LG", 2, 15, 15) + PairingProgress.Confirming("LG", 3, 15, 15) +
            (0..4).map { PairingProgress.PlacementCheck(it, 0) }
        val left = steps.map { assertNotNull(PairingEta.msLeft(it), "$it") }
        for (i in 1 until left.size) assertTrue(left[i] <= left[i - 1], "${steps[i]}: ${left[i]} after ${left[i - 1]}")
        for (p in listOf(PairingProgress.Idle, PairingProgress.Restoring)) assertNull(PairingEta.msLeft(p), "no time for $p")
    }

    /** A confirm counts the tries still left in the budget: a missed beep there sends pairing back to them. */
    @Test
    fun aConfirmCountsTheTriesStillLeft() {
        val early = assertNotNull(PairingEta.msLeft(PairingProgress.Confirming("LG", 1, 1, 15)))
        val late = assertNotNull(PairingEta.msLeft(PairingProgress.Confirming("LG", 1, 15, 15)))
        assertTrue(early - late >= 14 * PairingEta.GROUP_MS, "early $early, late $late")
        assertTrue(late >= 4 * PairingEta.CONFIRM_MS, "a beep missed after a heard one means two more confirms: $late")
    }

    @Test
    fun theLimitsCoverTheDriversOwnWaitsAndTheMics() {
        val ann = PairingEta.ANNOUNCE_MS
        assertTrue(PairingEta.GROUP_MS >= ann + micMs + PairingSession.GROUP_BUDGET_MS + listenMs)
        assertTrue(PairingEta.SWEEP_MS >= ann + micMs + Encoders.all.sumOf { it.frameMs + SweepScheduler.MIN_GAP_MS } + listenMs)
        assertTrue(PairingEta.CONFIRM_MS >= ann + micMs + frameMs + verifyMs)
        assertTrue(PairingEta.RESTORE_MS >= micMs + frameMs + verifyMs)
        // Send to send: at least the gap after the last frame, and at least that frame's window, the earcon and the mic's waits.
        assertTrue(PairingEta.PLACEMENT_SEND_MS >= PairingDriver.PLACEMENT_GAP_MS + frameMs)
        assertTrue(PairingEta.PLACEMENT_SEND_MS >= verifyMs + ann + micMs + frameMs)
        assertEquals(5, PairingDriver.PLACEMENT_SENDS)
        assertEquals(15, PairingSession(emptyList()).budgetBursts)
    }
}
