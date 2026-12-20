package app.pakka.pairing

import app.pakka.core.audio.BeepEvent
import app.pakka.core.audio.BeepKind
import app.pakka.core.audio.dsp.BeepTemplate
import app.pakka.core.ir.AcEncoder
import app.pakka.core.ir.Encoders
import app.pakka.core.ir.IrPattern
import app.pakka.core.ir.IrPort
import app.pakka.core.ir.TxTiming
import app.pakka.core.model.AcState
import app.pakka.core.model.DisplayRead
import app.pakka.core.pairing.CandidateTable
import app.pakka.core.pairing.Observation
import app.pakka.core.pairing.PairingResult
import app.pakka.core.pairing.PairingSession
import app.pakka.core.pairing.PairingStep
import app.pakka.core.pairing.SweepScheduler
import app.pakka.core.pairing.Window
import app.pakka.core.verify.OutcomeLevel
import app.pakka.core.verify.VerifyWindow
import app.pakka.dock.BeepSource
import app.pakka.dock.DisplaySource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

enum class Placement { GOOD, TILT, MOVE }

/** FR-PAIR-9: beeps heard for 5 sends. 5/5 accept; 3–4 tilt the stand 30–45° up and send 2 copies; ≤ 2 move the dock. */
data class PlacementResult(val beeps: Int, val sends: Int = 5) {
    val verdict: Placement = when {
        beeps >= sends -> Placement.GOOD
        beeps >= 3 -> Placement.TILT
        else -> Placement.MOVE
    }
}

/**
 * What pairing ended with, for the screen, the store and the trace. Transmit times are monotonic ns. [shownC] is the
 * temperature the AC's display showed when the confirm was VERIFIED by a display reading, else null.
 */
data class PairingOutcome(
    val result: PairingResult,
    val probes: Int,
    val placement: PlacementResult?,
    val templates: Map<BeepKind, BeepTemplate>,
    val txStartNs: List<Long>,
    val txEndNs: List<Long>,
    val confirm: OutcomeLevel?,
    val shownC: Int? = null,
)

sealed interface PairingProgress {
    data object Idle : PairingProgress
    /** Try [probe] of at most [budget]. [bestId] is null during the sweep, before any guess. */
    data class Trying(val probe: Int, val bestId: String?, val bestP: Double, val budget: Int) : PairingProgress
    /** Confirm send [attempt] of [id] alone, after [probes] tries of at most [budget]: a missed beep goes back to tries. */
    data class Confirming(val id: String, val attempt: Int, val probes: Int, val budget: Int) : PairingProgress
    data object Restoring : PairingProgress
    data class PlacementCheck(val sent: Int, val beeps: Int) : PairingProgress
    data class Finished(val outcome: PairingOutcome) : PairingProgress
    data class PlacementChecked(val outcome: PairingOutcome) : PairingProgress
}

/**
 * A13 Step 2–3: runs a [PairingSession] on the IR port (FR-PAIR-2 to -9). Every frame goes in its own transmit, at
 * least 100 ms after the previous one ended, and its end time is logged; one mic window covers each sweep or burst.
 * Each probe is announced first (FR-PAIR-8; an earcon until a spoken clip is recorded). A winner is confirmed alone with
 * a one-degree change; then the AC is put back, the placement is checked with 5 sends, and the AC is put back again.
 *
 * **The earlier state:** with no display reading yet (A11), the child says whether the AC was on; "on" is put back as
 * the comfort state (26 °C, cool), "off" with the family's off frame.
 *
 * **Learned beeps (FR-PAIR-7):** SET from the remote's presses ([pair]'s `setTemplate`), else from the confirm and
 * placement beeps; START from a beep right after a frame that turned the AC on (the winner's sweep frame, the first
 * placement send); STOP from the beep after putting it back off.
 */
class PairingDriver(
    private val ir: IrPort,
    private val beeps: BeepSource,
    private val display: DisplaySource? = null,
    private val announce: suspend () -> Unit = {},
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::nanoTime,
    private val encoders: List<AcEncoder> = Encoders.sweepable(Long.MAX_VALUE),
    private val placementGapMs: Long = PLACEMENT_GAP_MS,
    private val window: Window = Window(),
) {
    private val _progress = MutableStateFlow<PairingProgress>(PairingProgress.Idle)
    val progress: StateFlow<PairingProgress> = _progress.asStateFlow()

    @Volatile
    private var stopped = false

    /**
     * Stops a running pairing after the frame being sent; the result is Aborted. The AC is not put back (its family is
     * unknown). A stop while the request still waits in the runner's queue ends it before its first frame.
     */
    fun stop() {
        stopped = true
    }

    private class Log {
        val starts = ArrayList<Long>()
        val ends = ArrayList<Long>()
        val lastEnd: Long? get() = ends.lastOrNull()
    }

    private class Heard(val endsNs: Map<String, Long>, val beeps: List<BeepEvent>)

    suspend fun pair(brandHint: String?, acWasOn: Boolean, setTemplate: BeepTemplate? = null): PairingOutcome =
        try {
            runPairing(brandHint, acWasOn, setTemplate)
        } finally {
            stopped = false
        }

    private suspend fun runPairing(brandHint: String?, acWasOn: Boolean, setTemplate: BeepTemplate?): PairingOutcome {
        val log = Log()
        val ranges = ir.carrierRanges()
        val table = CandidateTable.build(encoders.filter { e -> ranges.any { e.carrierHz in it } }, brandHint)
        val byId = table.associate { it.id to it.encoder }
        val session = PairingSession(table, window = window)
        val start = ArrayList<BeepEvent>()
        val set = ArrayList<BeepEvent>()
        val stop = ArrayList<BeepEvent>()
        var sweep: Heard? = null
        var confirm: OutcomeLevel? = null
        var confirmTemp = AcState.COMFORT.tempC
        var shownC: Int? = null
        var attempt = 0

        val result: PairingResult
        while (true) {
            if (stopped) {
                result = PairingResult.Aborted("stopped")
                break
            }
            val step = session.next()
            if (step is PairingStep.Done) {
                result = step.result
                break
            }
            val (bestId, bestP) = session.posterior.best()
            when (step) {
                is PairingStep.Sweep -> {
                    _progress.value = PairingProgress.Trying(session.probes, null, 0.0, session.budgetBursts)
                    announce()
                    val h = burst(step.ids.map { byId.getValue(it) }, log)
                    sweep = h
                    session.observe(Observation.SweepDone(h.endsNs, h.beeps.map { it.onsetNs }))
                }
                is PairingStep.Group -> {
                    _progress.value = PairingProgress.Trying(session.probes, bestId, bestP, session.budgetBursts)
                    announce()
                    val h = burst(step.ids.map { byId.getValue(it) }, log)
                    val beeped = h.endsNs.isNotEmpty() && h.beeps.any {
                        it.onsetNs - h.endsNs.values.min() >= lowNs() && it.onsetNs - h.endsNs.values.max() <= highNs()
                    }
                    session.observe(Observation.GroupDone(beeped))
                }
                is PairingStep.ConfirmAlone -> {
                    attempt++
                    _progress.value = PairingProgress.Confirming(step.id, attempt, session.probes, session.budgetBursts)
                    announce()
                    confirmTemp = if (confirmTemp == AcState.COMFORT.tempC) AcState.COMFORT.tempC - 1 else AcState.COMFORT.tempC
                    val (end, heard) = sendOne(byId.getValue(step.id).encode(AcState.COMFORT.copy(tempC = confirmTemp)), log)
                    val acked = if (end == null) emptyList() else heard.filter { inPairingWindow(it.onsetNs, end) }
                    val shown = if (end == null) null else display?.read(end + DISPLAY_AFTER_NS)
                    val level = when {
                        shown is DisplayRead.Value && shown.tempC == confirmTemp -> OutcomeLevel.VERIFIED
                        acked.isNotEmpty() -> OutcomeLevel.ACKNOWLEDGED
                        else -> OutcomeLevel.FAILED
                    }
                    if (level != OutcomeLevel.FAILED) set += acked.take(1)
                    if (level == OutcomeLevel.VERIFIED) shownC = confirmTemp
                    confirm = level
                    session.observe(Observation.ConfirmDone(level))
                }
                is PairingStep.Done -> Unit
            }
        }

        var placement: PlacementResult? = null
        var templates: Map<BeepKind, BeepTemplate> = emptyMap()
        if (result is PairingResult.Paired) {
            val enc = byId.getValue(result.id)
            val s = sweep
            if (!acWasOn && s != null) {
                val end = s.endsNs[result.id]
                if (end != null) start += s.beeps.filter { inPairingWindow(it.onsetNs, end) }.take(1)
            }
            putBack(enc, acWasOn, log, stop)
            placement = placementCheck(enc, acWasOn, log, start, set)
            putBack(enc, acWasOn, log, stop)
            templates = buildMap {
                (setTemplate ?: BeepTemplate.learn(set))?.let { put(BeepKind.SET, it) }
                BeepTemplate.learn(start)?.let { put(BeepKind.START, it) }
                BeepTemplate.learn(stop)?.let { put(BeepKind.STOP, it) }
            }
        }
        val outcome = PairingOutcome(result, session.probes, placement, templates, log.starts.toList(), log.ends.toList(), confirm, shownC)
        _progress.value = PairingProgress.Finished(outcome)
        return outcome
    }

    /**
     * FR-PAIR-9 alone, for the family [id] already paired (after a tilt or a move): 5 sends, then the AC put back.
     * The outcome's result is Paired(id, 1.0), or Aborted if stopped; [PairingOutcome.placement] is null if stopped.
     */
    suspend fun checkPlacement(id: String, acWasOn: Boolean): PairingOutcome = try {
        recheck(id, acWasOn)
    } finally {
        stopped = false
    }

    private suspend fun recheck(id: String, acWasOn: Boolean): PairingOutcome {
        val log = Log()
        val enc = encoders.firstOrNull { it.id == id } ?: Encoders.byId(id)
        val unused = ArrayList<BeepEvent>()
        val placement = placementCheck(enc, acWasOn, log, unused, unused)
        if (placement != null) putBack(enc, acWasOn, log, unused)
        val result = if (placement == null) PairingResult.Aborted("stopped") else PairingResult.Paired(id, 1.0)
        val outcome = PairingOutcome(result, 0, placement, emptyMap(), log.starts.toList(), log.ends.toList(), null)
        _progress.value = PairingProgress.PlacementChecked(outcome)
        return outcome
    }

    /** Each frame in its own transmit, ≥ 100 ms apart; one mic window from the first frame to 640 ms after the last. */
    private suspend fun burst(encs: List<AcEncoder>, log: Log): Heard {
        beeps.arm()
        val first = now()
        val ends = LinkedHashMap<String, Long>()
        for (e in encs) {
            if (stopped) break
            val tx = transmit(e.encode(AcState.COMFORT), log, SweepScheduler.MIN_GAP_MS.toLong()) ?: continue
            ends[e.id] = tx.endNs
        }
        val last = ends.values.maxOrNull() ?: now()
        val heard = beeps.beeps(first, (last - first) / 1_000_000L + window.toMs + window.slackMs + 1)
        return Heard(ends, heard)
    }

    /** One frame and the beeps in [verify] after it (-50 to 1200 ms, which covers the pairing window). */
    private suspend fun sendOne(p: IrPattern, log: Log, gapMs: Long = SweepScheduler.MIN_GAP_MS.toLong()): Pair<Long?, List<BeepEvent>> {
        beeps.arm()
        val tx = transmit(p, log, gapMs) ?: return null to beeps.beeps(now(), 0)
        val opens = tx.endNs + verify.fromMs * 1_000_000L
        return tx.endNs to beeps.beeps(opens, (verify.toMs - verify.fromMs).toLong())
    }

    private suspend fun transmit(p: IrPattern, log: Log, gapMs: Long): TxTiming? {
        log.lastEnd?.let { last ->
            val waitMs = (last + gapMs * 1_000_000L - now() + 999_999) / 1_000_000L
            if (waitMs > 0) delay(waitMs)
        }
        val tx = try {
            withContext(io) { ir.transmit(p) }
        } catch (e: IllegalArgumentException) {
            null
        }
        if (tx == null || !tx.ok) return null
        log.starts += tx.startNs
        log.ends += tx.endNs
        return tx
    }

    /** FR-PAIR-8: the AC back as it was. */
    private suspend fun putBack(enc: AcEncoder, acWasOn: Boolean, log: Log, stop: MutableList<BeepEvent>) {
        _progress.value = PairingProgress.Restoring
        val frame = if (acWasOn) enc.encode(AcState.COMFORT) else enc.discreteOff ?: enc.encode(AcState.COMFORT.copy(power = false))
        val (end, heard) = sendOne(frame, log)
        if (!acWasOn && end != null) stop += heard.filter { verify.contains(end, it.onsetNs) }.take(1)
    }

    /** FR-PAIR-9: 5 sends of the paired state, 25 and 26 °C in turn, ≥ [placementGapMs] apart. */
    private suspend fun placementCheck(
        enc: AcEncoder, acWasOn: Boolean, log: Log, start: MutableList<BeepEvent>, set: MutableList<BeepEvent>,
    ): PlacementResult? {
        var heard = 0
        var on = acWasOn
        for (i in 0 until PLACEMENT_SENDS) {
            if (stopped) return null
            _progress.value = PairingProgress.PlacementCheck(i, heard)
            announce()
            val temp = if (i % 2 == 0) AcState.COMFORT.tempC - 1 else AcState.COMFORT.tempC
            val (end, beepsHeard) = sendOne(enc.encode(AcState.COMFORT.copy(tempC = temp)), log, placementGapMs)
            val acked = if (end == null) emptyList() else beepsHeard.filter { verify.contains(end, it.onsetNs) }
            if (acked.isNotEmpty()) {
                heard++
                (if (on) set else start) += acked.first()
            }
            if (end != null) on = true
        }
        return PlacementResult(heard, PLACEMENT_SENDS)
    }

    /** A beep after a single send: from 50 ms before the transmit call returns (a real LG beeps that soon). */
    private val verify = VerifyWindow(fromMs = -VerifyWindow.EARLY_MS)

    private fun lowNs() = (window.fromMs - window.slackMs) * 1_000_000L
    private fun highNs() = (window.toMs + window.slackMs) * 1_000_000L
    private fun inPairingWindow(onsetNs: Long, endNs: Long) = onsetNs - endNs in lowNs()..highNs()

    /** Public so the time shown on the pairing screen ([PairingEta]) is built from the same numbers. */
    companion object {
        const val PLACEMENT_SENDS = 5
        const val PLACEMENT_GAP_MS = 3_000L
        private const val DISPLAY_AFTER_NS = 500_000_000L
    }
}
