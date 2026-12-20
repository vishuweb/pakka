package app.pakka.pairing

import app.pakka.audio.MicBeepSource
import app.pakka.core.ir.Encoders
import app.pakka.core.pairing.PairingSession
import app.pakka.core.pairing.SweepScheduler
import app.pakka.core.pairing.Window
import app.pakka.core.verify.VerifyWindow

/**
 * P2: the most time pairing can still take, from the driver's own waits and the phone mic's (nothing here is
 * measured). Each stage is counted at its longest: the longest frame, every try left in the budget, the confirm
 * sends, both put-backs and the five placement sends. Every mic window also costs the mic's lead before the send and
 * the beep detector's tail after it ([MicBeepSource]). The screen says "under N minutes", so this has to stay an
 * upper bound. No display source is passed to pairing yet, so a display read adds no wait here.
 */
object PairingEta {
    /** The earcon before each probe: p_earcon_listen.wav is 1.2 s, plus the player's start. */
    const val ANNOUNCE_MS = 1_500L

    /** The recorder starting and stopping around each window, and its last 20 ms frame. A margin, not measured. */
    const val MIC_START_STOP_MS = 300L

    /** What every mic window adds to the listening itself: the start and stop, the noise-floor lead and the tail. */
    const val MIC_MS = MIC_START_STOP_MS + MicBeepSource.LEAD_MS + MicBeepSource.TAIL_MS

    /**
     * Confirm sends counted: two heard in a row pair the code; a beep missed after a heard one keeps the code on top,
     * so it is confirmed twice more. A beep missed before any was heard sends pairing back to tries instead, which the
     * tries left in the budget cover.
     */
    private const val CONFIRM_SENDS = 4

    private val frameMs = Encoders.all.maxOf { it.frameMs }.toLong()
    private val listenMs = Window().let { it.toMs + it.slackMs }.toLong()
    private val verifyMs = (VerifyWindow().toMs + VerifyWindow.EARLY_MS).toLong()

    /** Every family's frame once, each after a gap, then the beep window after the last. */
    val SWEEP_MS = ANNOUNCE_MS + MIC_MS + Encoders.all.size * (frameMs + SweepScheduler.MIN_GAP_MS) + listenMs
    val GROUP_MS = ANNOUNCE_MS + MIC_MS + PairingSession.GROUP_BUDGET_MS + listenMs
    val CONFIRM_MS = ANNOUNCE_MS + MIC_MS + frameMs + verifyMs
    val RESTORE_MS = MIC_MS + frameMs + verifyMs

    /**
     * One placement send, from the end of the last frame to the end of this one: the gap the driver keeps, or, when
     * they take longer, the last frame's beep window, the earcon and the mic's waits, which all run inside that gap.
     */
    val PLACEMENT_SEND_MS = maxOf(PairingDriver.PLACEMENT_GAP_MS, verifyMs + ANNOUNCE_MS + MIC_MS) + frameMs

    private val afterSearch = CONFIRM_SENDS * CONFIRM_MS + 2 * RESTORE_MS + PairingDriver.PLACEMENT_SENDS * PLACEMENT_SEND_MS

    /** The most milliseconds left from [p]; null where no time is shown (getting ready, putting the AC back, the end). */
    fun msLeft(p: PairingProgress): Long? = when (p) {
        is PairingProgress.Trying ->
            (if (p.bestId == null) SWEEP_MS else GROUP_MS) + (p.budget - p.probe).coerceAtLeast(0) * GROUP_MS + afterSearch
        // A missed confirm beep lowers the code and pairing goes back to tries, up to the budget.
        is PairingProgress.Confirming -> (p.budget - p.probes).coerceAtLeast(0) * GROUP_MS + afterSearch
        is PairingProgress.PlacementCheck -> (PairingDriver.PLACEMENT_SENDS - p.sent) * PLACEMENT_SEND_MS + RESTORE_MS
        PairingProgress.Idle, PairingProgress.Restoring, is PairingProgress.Finished, is PairingProgress.PlacementChecked -> null
    }
}
