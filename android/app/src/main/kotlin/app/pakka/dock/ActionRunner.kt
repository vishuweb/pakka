package app.pakka.dock

import android.util.Log
import app.pakka.core.alerts.AlertQueue
import app.pakka.core.alerts.FaultType
import app.pakka.core.alerts.PendingAlert
import app.pakka.core.audio.BeepKind
import app.pakka.core.audio.dsp.BeepClassifier
import app.pakka.core.audio.dsp.BeepTemplate
import app.pakka.core.input.ConfirmWindow
import app.pakka.core.input.DockPhase
import app.pakka.core.input.MissCounter
import app.pakka.core.input.Pick
import app.pakka.core.input.TapAction
import app.pakka.core.input.TapOffer
import app.pakka.core.ir.AcEncoder
import app.pakka.core.ir.Encoders
import app.pakka.core.ir.IrPattern
import app.pakka.core.ir.IrPort
import app.pakka.core.ir.TxTiming
import app.pakka.core.ir.fan.FanEncoder
import app.pakka.core.ir.tv.TvKey
import app.pakka.core.model.AcField
import app.pakka.core.model.AcState
import app.pakka.core.model.CommandIntent
import app.pakka.core.model.DisplayRead
import app.pakka.core.model.Plan
import app.pakka.core.model.PlanSource
import app.pakka.core.model.Step
import app.pakka.core.night.NightPolicy
import app.pakka.core.nlu.ClarifyReason
import app.pakka.core.nlu.Clip
import app.pakka.core.nlu.IntentGrammar
import app.pakka.core.nlu.PlanBuilder
import app.pakka.core.nlu.PlanContext
import app.pakka.core.nlu.ReadBack
import app.pakka.core.nlu.Routine
import app.pakka.core.nlu.ToolCall
import app.pakka.core.nlu.Understood
import app.pakka.core.nlu.Validation
import app.pakka.core.nlu.Validator
import app.pakka.core.pairing.PairingResult
import app.pakka.core.power.RestoreAction
import app.pakka.core.privacy.Receipt
import app.pakka.core.safety.RateLimiter
import app.pakka.core.trace.TapTrace
import app.pakka.core.trace.TraceJson
import app.pakka.core.trace.TraceWriter
import app.pakka.core.verify.Channels
import app.pakka.core.verify.Evidence
import app.pakka.core.verify.OutcomeLevel
import app.pakka.core.verify.RetryPolicy
import app.pakka.core.verify.Verifier
import app.pakka.core.verify.VerifyWindow
import app.pakka.core.verify.expectedBeep
import app.pakka.fan.FanController
import app.pakka.pairing.PairedAc
import app.pakka.pairing.PairedAcStore
import app.pakka.pairing.PairingDriver
import app.pakka.pairing.Placement
import app.pakka.speech.ListenResult
import app.pakka.speech.Listener
import app.pakka.tts.Voice
import app.pakka.tts.VoiceLines
import app.pakka.tv.TvController
import app.pakka.tv.TvOutcome
import app.pakka.ui.dock.DeviceGlyph
import app.pakka.ui.dock.DockUiState
import app.pakka.ui.dock.ReceiptView
import app.pakka.ui.dock.bedtimeTileShown
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The hero path (spec A2): tap → listen → understand → read-back → yes → full-state IR → verify → spoken result
 * and receipt. Requests run one at a time from one queue, so an off-time alarm during a command runs after it.
 * Taps that belong to the running action (YES, END_SPEECH) arrive on [taps], never on the queue, so the runner can
 * wait for a yes without blocking itself. Every request writes one trace line (FR-TRACE-1). The idle screen follows
 * day and night once a minute, with no tap.
 *
 * [clock] is wall-clock epoch ms; IR and beep times are monotonic ns from the [IrPort].
 */
class ActionRunner(
    private val scope: CoroutineScope,
    private val ir: IrPort,
    private val voice: Voice,
    private val listener: Listener,
    private val grammar: IntentGrammar,
    private val planner: Planner?,
    private val beeps: BeepSource,
    private val display: DisplaySource?,
    private val alerts: AlertQueue,
    private val trace: TraceWriter,
    private val night: NightPolicy,
    private val clock: () -> Long,
    private val zone: ZoneId,
    private val home: () -> Home,
    private val templates: () -> Map<BeepKind, BeepTemplate>,
    private val offTimer: OffTimer,
    private val listenMs: Long = 4_000,
    private val simulated: Boolean = false,
    /** When a press with no words starts offering the bedtime routine (D-26), and the bedtime tile shows (D11). */
    val eveningFrom: LocalTime = LocalTime.of(20, 0),
    private val rate: RateLimiter = RateLimiter(),
    private val resultHoldMs: Long = 30_000,
    /** How long the receipt line shows after a result (D12); the result itself stays for [resultHoldMs]. */
    private val receiptShowMs: Long = 10_000,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val idleTickMs: Long = 60_000,
    private val pairing: PairingDriver? = null,
    private val paired: PairedAcStore? = null,
    private val nowNs: () -> Long = System::nanoTime,
    /** Monotonic ms for the yes window (D2), so a wall-clock step can neither refuse a yes nor stretch the window. */
    private val elapsedMs: () -> Long = { nowNs() / 1_000_000L },
    private val sendAlert: (suspend (PendingAlert) -> Boolean)? = null,
    /** The room's sound over a mic window in dBFS, for the TV checks (FR-TV-2, -3); null with no mic. */
    private val soundLevel: suspend (Long) -> Double? = { null },
    /** Chup (FR-PRIV-4): the phone is face down, so the mic and camera are off. */
    private val chup: () -> Boolean = { false },
    /** D11: the bedtime tile is switched on in Settings (off by default). */
    private val bedtimeTile: () -> Boolean = { false },
) {
    private val requests = Channel<ActionRequest>(Channel.UNLIMITED)

    /** YES and END_SPEECH taps for the running action. */
    val taps = MutableSharedFlow<TapAction>(extraBufferCapacity = 8)

    private val _phase = MutableStateFlow(DockPhase.IDLE)
    val phase: StateFlow<DockPhase> = _phase.asStateFlow()

    private val _typed = MutableStateFlow(false)
    /** True while a typed command (A12 Step 4b) runs, so the dock can label it as typed. */
    val typed: StateFlow<Boolean> = _typed.asStateFlow()

    @Volatile
    private var lastConfirmed: AcState? = null
    private var lastSent: AcState? = null

    /** The off-time the last plan scheduled, until it runs: power-cut recovery re-arms it (FR-PWR-4). */
    private var scheduledOffMs: Long? = null

    /** The state power-cut recovery last resent; its Final confirms it. */
    private var restoring: AcState? = null

    /** The fan speed last sent: "pankha chalao" sends it again (FR-FAN-1). */
    private var fanLevel = FanController.DEFAULT_LEVEL

    /** The AC state last confirmed by a beep or the display, for power-cut recovery (C12's lastConfirmed). */
    fun confirmedAc(): AcState? = lastConfirmed
    /**
     * The AC state the idle dock may show (D-31): the last AC command's target once the AC confirmed it by its beep or
     * display. Null after a send nobody confirmed, and after pairing; a failed send leaves it as it was.
     */
    private var acShown: AcState? = null

    private val _ui = MutableStateFlow(idleState())
    val ui: StateFlow<DockUiState> = _ui.asStateFlow()

    private val _night = MutableStateFlow(isNight())
    val nightNow: StateFlow<Boolean> = _night.asStateFlow()

    private val _receipt = MutableStateFlow<ReceiptView?>(null)
    val receipt: StateFlow<ReceiptView?> = _receipt.asStateFlow()

    /** The receipt of the running action; the mic and camera add to it. */
    @Volatile
    var currentReceipt = Receipt()
        private set

    /** When the yes came, in [elapsedMs]; set only while the dock asks (D2). */
    private val yesAt = MutableStateFlow<Long?>(null)

    /** When Back (or 'Phir boliye') came during the read-back or the yes wait: say it again instead. */
    private val backAt = MutableStateFlow<Long?>(null)

    /** Back while listening: what was heard is dropped and the dock goes back to the clock. */
    @Volatile
    private var dropListen = false

    /**
     * Back or the swipe-back gesture on the dock, and the 'Phir boliye' pill. During the read-back or the yes wait the
     * plan is dropped unsent and the dock listens again at once; while listening, the words are dropped and the clock
     * comes back; on a result or the pictures, the clock comes back now. Elsewhere (sending, thinking) Back does
     * nothing, so a command on its way is never cut in half. Returns whether it did something. Main thread.
     */
    fun back(): Boolean = when (_phase.value) {
        DockPhase.READBACK, DockPhase.ASKING -> {
            backAt.value = elapsedMs()
            true
        }
        DockPhase.LISTENING -> {
            dropListen = true
            listener.endOfSpeech()
            true
        }
        DockPhase.PICKING -> picked.compareAndSet(null, PickAnswer.Back)
        DockPhase.RESULT -> synchronized(screenLock) {
            if (_phase.value == DockPhase.RESULT) {
                hold?.cancel()
                toIdle()
            }
            true
        }
        else -> false
    }
    private var hold: Job? = null
    private var receiptFade: Job? = null

    /**
     * Guards each check-then-write of the screen (phase, state, night, receipt). The runner's scope has several threads,
     * the activity refreshes from the main thread, and a timer that has already woken can't be cancelled; so a timer or
     * a refresh only acts if the screen is still the one it was meant for.
     */
    private val screenLock = Any()

    /** Counts results and receipt lines (under [screenLock]), so a woken timer can tell whether it is out of date. */
    private var resultGen = 0L
    private var receiptGen = 0L

    init {
        scope.launch {
            for (r in requests) {
                try {
                    run(r)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Never let one request stop the queue.
                    runCatching { toIdle() }
                }
            }
        }
        scope.launch { taps.collect { onTap(it) } }
        scope.launch {
            while (true) {
                delay(idleTickMs)
                updateIdle()
            }
        }
    }

    fun submit(r: ActionRequest) {
        // D5: a press while the pictures are up closes them; the press itself is then queued, so it listens again.
        if (r == ActionRequest.Tap && _phase.value == DockPhase.PICKING) picked.compareAndSet(null, PickAnswer.Press)
        requests.trySend(r)
    }

    /** D5: a picture tapped while the pictures are up; the first answer counts. Called from the main thread. */
    fun pick(p: Pick) {
        if (_phase.value == DockPhase.PICKING) picked.compareAndSet(null, PickAnswer.Chose(p))
    }

    /**
     * The idle dock again now, after pairing, device setup or the settings closed, without waiting for the minute tick.
     * Called from the main thread.
     */
    fun refreshIdle() = updateIdle()

    /** Idle only: the day or night palette and the idle state for now; a request that has begun is left alone. */
    private fun updateIdle() = synchronized(screenLock) {
        if (_phase.value == DockPhase.IDLE) {
            val n = isNight()
            if (_night.value != n) _night.value = n
            val s = idleState()
            if (_ui.value != s) _ui.value = s
        }
    }

    private fun onTap(a: TapAction) {
        when (a) {
            // D2: only once the read-back has been said (ASKING is set when it ends); a press during it is no yes.
            TapAction.YES -> if (_phase.value == DockPhase.ASKING) yesAt.value = elapsedMs()
            TapAction.END_SPEECH -> if (_phase.value == DockPhase.LISTENING) listener.endOfSpeech()
            else -> Unit
        }
    }

    /** This request started the display camera; asking for a yes keeps it ready (it stops 15 s after a prepare). */
    private var cameraThisRequest = false

    /**
     * D6: the AC step that just failed, for 'Phir se'. Set as its Failed screen shows; the next request takes it, and
     * going idle clears it, so 'Phir se' works only while that screen is up. The result hold's timer clears it too, so
     * it is taken under [screenLock].
     */
    @Volatile
    private var again: Plan? = null

    /** D5: misses in a row; the second shows the pictures. Only the request queue touches it. */
    private val misses = MissCounter()

    /** D5: the answer to the pictures: a picture, or a press that closes them. Null until one comes. */
    private val picked = MutableStateFlow<PickAnswer?>(null)

    private sealed interface PickAnswer {
        data class Chose(val p: Pick) : PickAnswer
        data object Press : PickAnswer

        /** Back over the pictures: the clock again, with nothing said. */
        data object Back : PickAnswer
    }

    private suspend fun run(r: ActionRequest) {
        // A held result's timer is not stopped here: it only ever returns its own result to idle (showResult), so a
        // request that changes nothing on screen, such as a restore log line, can't leave the result up for good.
        currentReceipt = Receipt()
        val t = TraceLine(clock())
        val retry = synchronized(screenLock) { again.also { again = null } }
        // The camera settles while the parent speaks; with nothing set up a press opens neither the mic nor the camera (D9).
        cameraThisRequest = ((r == ActionRequest.Tap || r == ActionRequest.Retry || r == ActionRequest.Bedtime) && !nothingSetUp()) ||
            r == ActionRequest.OffTime
        if (cameraThisRequest) display?.prepare()
        try {
            when (r) {
                ActionRequest.Tap -> tap(t)
                // D6: the failed AC step again, through the same read-back, yes, send and verify; with nothing failed
                // (its screen has gone), a plain press.
                ActionRequest.Retry -> if (retry != null) {
                    t.path = "retry"
                    confirmAndRun(Validation.Ok(retry), null, t)
                } else {
                    tap(t)
                }
                // With the Failed screen gone there is nothing to agree with; a second tap leaves the screen as it is.
                ActionRequest.Seen -> if (retry != null) seen(retry, t) else t.path = "seen:none"
                ActionRequest.Bedtime -> bedtime(t)
                ActionRequest.OffTime -> offTime(t)
                is ActionRequest.Typed -> typed(r, t)
                is ActionRequest.Pairing -> pair(r, t)
                is ActionRequest.ForceFamily -> force(r, t)
                is ActionRequest.CheckPlacement -> checkPlacement(r, t)
                is ActionRequest.Restore -> restore(r, t)
                is ActionRequest.DeviceTest -> deviceTest(r, t)
                is ActionRequest.Chup -> {
                    // V18: the parent turned the phone over themself, so it is said by night too.
                    t.path = if (r.on) "chup_on" else "chup_off"
                    voice.say(VoiceLines.v18(r.on))
                    toIdle()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "action failed", e)
            t.error = e.javaClass.simpleName
            toIdle()
        }
        countFrames()   // the camera stops with the action, whatever the result
        t.forced = runCatching { home().forced }.getOrDefault(false)
        trace.write(TraceJson.encode(t.build(clock(), simulated)))
    }

    // ---- the tap -------------------------------------------------------------------------------------------------

    private suspend fun tap(t: TraceLine) {
        // D9: nothing could be controlled, so no earcon and no mic; only the setup line.
        if (nothingSetUp()) return setupNeeded(t)
        if (chup()) return chupTap(t)
        dropListen = false
        show(DockPhase.LISTENING, DockUiState.Listening(4))
        voice.say(VoiceLines.earcon())
        // D3: the words heard so far, in Latin script, shown while listening. They arrive on the audio thread, and are
        // only shown, never stored or traced.
        val shown = AtomicReference<String?>(null)
        val heard = try {
            listener.listen(listenMs) { deva ->
                grammar.latinLine(deva).ifEmpty { null }?.let { w ->
                    shown.set(w)
                    if (_phase.value == DockPhase.LISTENING) _ui.value = DockUiState.Listening(4, w)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The mic could not start (a phone call, for example): like silence, nothing is sent.
            Log.w(TAG, "listen failed", e)
            ListenResult.Silence
        }
        // The mic is closed: the dock stops saying "Boliye" while the request is worked out (D-31). The words heard stay
        // until the read-back replaces them.
        if (dropListen) {
            // Back while listening: nothing heard is used, nothing is said, and it is not a miss.
            dropListen = false
            t.path = "back"
            toIdle()
            return
        }
        val words = (heard as? ListenResult.Heard)?.let { grammar.latinLine(it.text).ifEmpty { null } } ?: shown.get()
        _ui.value = DockUiState.Listening(0, words)

        var v: Validation? = null
        if (heard is ListenResult.Heard) {
            when (val m = grammar.match(heard.text)) {
                is Understood.Matched -> {
                    t.path = "grammar"
                    v = PlanBuilder.fromIntent(m, context())
                }
                Understood.NoMatch -> v = askModel(t, "model") { p, state -> p.planAudio(heard.pcm, state) }
            }
        }

        // D5: words that gave no plan are a miss; the second in a row brings up the pictures. Words that gave a plan
        // start the count again; silence leaves it alone.
        if (heard is ListenResult.Heard) {
            if (MissCounter.isMiss(v)) {
                if (misses.add(clock()) >= 2) return pick(t)
            } else {
                misses.reset()
            }
        }

        var question: List<Clip>? = null
        if (v == null) {
            // Nothing heard (FR-IN-3), or not understood and no model (V05, then the same offer).
            if (heard is ListenResult.Heard) voice.say(VoiceLines.v05())
            t.path = t.path ?: "offer"
            val ctx = context()
            val m = TapOffer.matchFor(ctx.local, eveningFrom)
            v = PlanBuilder.fromIntent(m, ctx)
            question = (v as? Validation.Ok)?.let { offerQuestion(m, it.plan) }
        }
        confirmAndRun(v, question, t)
    }

    /**
     * D5, the second miss in a row: the devices set up, as pictures to tap. A picture only chooses which one question
     * is asked; the read-back and the yes still follow, so a tap sends nothing. With one device set up its question is
     * asked at once; with none, V05 as before. A press closes the pictures and listens again; with no answer in
     * [PICK_MS], V04 by day (as for an unanswered question), nothing at night, then idle.
     */
    private suspend fun pick(t: TraceLine) {
        t.path = "pick"
        val h = home()
        val choices = buildList {
            if (h.ac != null) add(Pick.AC)
            if (h.fan != null) add(Pick.FAN)
            if (h.tv != null) add(Pick.TV)
        }
        val answer: PickAnswer? = when (choices.size) {
            0 -> {
                voice.say(VoiceLines.v05())
                toIdle()
                return
            }
            1 -> {
                voice.say(VoiceLines.v05())
                PickAnswer.Chose(choices.single())
            }
            else -> {
                picked.value = null
                show(DockPhase.PICKING, DockUiState.Picking(choices))
                // A picture tapped while the line is still playing counts.
                voice.say(VoiceLines.v05() + VoiceLines.pick())
                withTimeoutOrNull(PICK_MS) { picked.first { it != null } }
            }
        }
        when (answer) {
            null -> {
                if (!isNight()) voice.say(VoiceLines.v04())
                toIdle()
            }
            PickAnswer.Press, PickAnswer.Back -> toIdle()
            is PickAnswer.Chose -> {
                if (choices.size > 1) {
                    misses.reset()
                    t.path = "pick_" + answer.p.name.lowercase()
                }
                val m = TapOffer.forPick(answer.p, isNight())
                val v = PlanBuilder.fromIntent(m, context())
                val question = if (answer.p == Pick.AC) (v as? Validation.Ok)?.let { offerQuestion(m, it.plan) } else null
                confirmAndRun(v, question, t)
            }
        }
    }

    /**
     * D11, the bedtime tile: the bedtime routine for the devices set up, read back in full (what "so raha hoon" gives,
     * so the parent hears each step that will be sent), then the same yes. No mic opens, and nothing is sent without
     * the yes.
     */
    private suspend fun bedtime(t: TraceLine) {
        t.path = "bedtime_tile"
        if (nothingSetUp()) return setupNeeded(t)
        confirmAndRun(PlanBuilder.fromRoutine(Routine.SLEEP, context()), null, t)
    }

    /**
     * V20, a press in chup: nothing can be heard, so it says the mic is off and asks the press-only offer; after the
     * yes press it sends, and the result is SENT ("Mic band hai, isliye pakka nahi").
     */
    private suspend fun chupTap(t: TraceLine) {
        t.path = "chup"
        voice.say(VoiceLines.micOff())
        val ctx = context()
        val m = TapOffer.matchFor(ctx.local, eveningFrom)
        val v = PlanBuilder.fromIntent(m, ctx)
        confirmAndRun(v, (v as? Validation.Ok)?.let { offerQuestion(m, it.plan) }, t)
    }

    /** A12 Step 4b: typed words go to the model only (no mic), then the same validator, read-back and yes. */
    private suspend fun typed(r: ActionRequest.Typed, t: TraceLine) {
        t.path = "typed"
        _typed.value = true
        try {
            val v = askModel(t, "typed") { p, state -> p.planText(r.text, state) }
            if (v == null) {
                voice.say(VoiceLines.v05())
                toIdle()
                return
            }
            confirmAndRun(v, null, t)
        } finally {
            _typed.value = false
        }
    }

    /**
     * The read-back ([question], else the plan's), the yes window, then the send. Nothing is sent without the yes. When
     * a device was left out for not being set up and more than the AC is left, the read-back is the plan's own, so it
     * names what will really be sent.
     */
    private suspend fun confirmAndRun(v: Validation, question: List<Clip>?, t: TraceLine) {
        val asked = (v as? Validation.Ok)?.plan
        val plan = asked?.let { forHome(it) }
        if (plan == null) {
            t.valid = false
            // D9: the parent's own AC request with no AC set up says setup is needed, not that Pakka can't do it.
            // Pakka's own offer ([question]) is not the parent's request, so it says what the dock can do, as before.
            if (question == null && asked != null && home().ac == null && asked.steps.any(::forAc)) return setupNeeded(t)
            voice.say(ReadBack.forClarify(v as? Validation.Clarify ?: Validation.Clarify(ClarifyReason.NOT_SUPPORTED)))
            toIdle()
            return
        }
        t.valid = true
        val ctx = context()
        // The offer's question (V02, V02d) names only the AC's setting, so it stays only when the plan is AC settings
        // alone. Any other step (TV, fan, an off-time) makes the read-back the plan's own: the parent hears every step
        // that will be sent before saying yes.
        val asAsked = plan.steps.all { it is Step.AcSet }
        val readBack = question?.takeIf { asAsked } ?: ReadBack.forPlan(plan, ctx)
        t.readback = readBack.joinToString(" ") { clipName(it) }

        yesAt.value = null
        backAt.value = null
        show(DockPhase.READBACK, DockUiState.ReadBack(plan))
        voice.say(readBack)
        if (backAt.value != null) return sayAgain(t)
        val window = ConfirmWindow(elapsedMs())
        show(DockPhase.ASKING, DockUiState.WaitingYes(plan))
        if (cameraThisRequest) display?.prepare()   // a yes late in the 10 s window still finds the camera settled
        withTimeoutOrNull((window.deadlineMs - elapsedMs()).coerceAtLeast(0) + 1) {
            combine(yesAt, backAt) { y, b -> y != null || b != null }.first { it }
        }
        if (yesAt.value == null && backAt.value != null) return sayAgain(t)
        val yes = window.answer(yesAt.value, elapsedMs()) == true
        t.confirm = yes
        if (!yes) {
            // The window has closed: stop asking before "nahi kiya" plays, so a late press is ignored, not half a yes.
            // The pill goes too, so nothing on screen says a press would still count.
            show(DockPhase.READBACK, DockUiState.ReadBack(plan))
            if (!isNight()) voice.say(VoiceLines.v04())
            toIdle()
            return
        }
        execute(plan, t)
    }

    /**
     * Back or 'Phir boliye' instead of a yes: nothing is sent and nothing is said; the next request listens again at
     * once (its earcon says the mic is open). A press can't count as a yes in between, since thinking ignores taps.
     */
    private fun sayAgain(t: TraceLine) {
        t.confirm = false
        t.path = "back"
        show(DockPhase.THINKING, DockUiState.Listening(0))
        requests.trySend(ActionRequest.Tap)
    }

    private suspend fun askModel(t: TraceLine, path: String, ask: suspend (Planner, String) -> List<ToolCall>?): Validation? {
        val p = planner?.takeIf { it.ready() } ?: return null
        show(DockPhase.THINKING, _ui.value)
        val ctx = context()
        val calls = try {
            ask(p, stateLine(ctx))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "model failed", e)
            null
        }
        val stats = p.lastStats()
        stats?.let {
            t.backend = it.backend
            t.audioMs = it.audioMs
            t.llmMs = it.llmMs
            t.thermal = it.thermalHeadroom
        }
        if (calls == null) {
            stats?.let { t.rawCalls = "none (${it.outcome})" }
            return null
        }
        t.path = path
        t.rawCalls = calls.joinToString("; ") { "${it.name}${it.args}" }
        return Validator.validate(calls, ctx)
    }

    /** V02 (with any note, such as "this AC has no sleep mode") or V02d. The question is the read-back. */
    private fun offerQuestion(m: Understood.Matched, plan: Plan): List<Clip> =
        if (m.intent == CommandIntent.ROUTINE_SLEEP) {
            val q = VoiceLines.v02()
            q.dropLast(1) + plan.notes.map { Clip.Phrase(it) } + q.last()
        } else {
            VoiceLines.v02d(m.slots["temp"] ?: AcState.COMFORT.tempC)
        }

    /**
     * Only steps for paired devices. TV and fan steps wait for A14 (TV power also needs the sound check, FR-SAFE-5).
     * The notes (V26, V27) are about the AC, so they go with its steps.
     */
    private fun forHome(p: Plan): Plan? {
        val h = home()
        val steps = p.steps.filter {
            when (it) {
                is Step.AcSet, is Step.AcOffAt -> h.ac != null
                is Step.TvPower, is Step.TvVolume, Step.TvFix -> h.tv != null
                is Step.TvFav -> h.stb != null && h.favourites[it.slot] != null
                is Step.FanSpeed, is Step.FanPower -> h.fan != null
            }
        }
        val notes = p.notes.takeIf { steps.any(::forAc) }.orEmpty()
        return if (steps.isEmpty()) null else p.copy(steps = steps, notes = notes)
    }

    private fun forAc(s: Step) = s is Step.AcSet || s is Step.AcOffAt

    /** D9: no AC, TV, set-top box or fan set up, so nothing could be controlled. */
    private fun nothingSetUp() = runCatching { home().let { it.ac == null && it.tv == null && it.stb == null && it.fan == null } }.getOrDefault(false)

    /**
     * D9: "Abhi setup baaki hai" on the screen and V22. A press asked for it, so V22 also plays at night (FR-NIGHT-1);
     * the screen shows for the result hold, then the idle dock returns.
     */
    private suspend fun setupNeeded(t: TraceLine) {
        t.path = "setup_needed"
        showResult(DockUiState.SetupNeeded())
        voice.say(VoiceLines.v22())
    }

    /** A TV or fan step's result: said only when the plan has no AC step (the AC's line ends a mixed plan). */
    private sealed interface Other {
        /** Whether this step's frame went out. */
        val wentOut: Boolean

        data class Tv(val step: Step, val outcome: TvOutcome) : Other {
            override val wentOut get() = outcome is TvOutcome.Sent
        }

        /** [level]: the speed sent, null for off. */
        data class Fan(val level: Int?, val sent: Boolean) : Other {
            override val wentOut get() = sent
        }
    }

    /** The steps in the plan's order (TV, fan, then the AC), each sent as it comes. */
    private suspend fun execute(plan: Plan, t: TraceLine) {
        val h = home()
        var ac: Pair<Step.AcSet, OutcomeLevel?>? = null
        var offAt: Long? = null
        val others = mutableListOf<Other>()
        val acquire = { rate.tryAcquire(clock()).also { if (!it) t.rateLimited = true } }
        val tv = TvController(acquire, transmit = { sendFrame(it, t) }, level = soundLevel)
        val fan = FanController(acquire, transmit = { sendFrame(it, t) })
        for (s in plan.steps) when (s) {
            is Step.AcSet -> h.ac?.let { enc ->
                show(DockPhase.SENDING, DockUiState.Sending(if (s.target.power) DeviceGlyph.AC else DeviceGlyph.AC_OFF, s.target.tempC.takeIf { s.target.power }))
                val level = send(enc, s, enc.encode(s.target), t)
                ac = s to level
                // The AC beeped off: a pending off-time would only send a second off later, to an AC the parent may
                // have switched on again by then. Only sent: the off-time stays as a backup, and the idle chip shows it.
                val heardOff = level == OutcomeLevel.ACKNOWLEDGED || level == OutcomeLevel.VERIFIED
                if (!s.target.power && heardOff && plan.steps.none { it is Step.AcOffAt }) {
                    offTimer.cancel()
                    scheduledOffMs = null
                }
            }
            is Step.AcOffAt -> {
                offTimer.schedule(s.atEpochMs)
                scheduledOffMs = s.atEpochMs
                offAt = s.atEpochMs
            }
            is Step.TvPower, is Step.TvVolume, is Step.TvFav, Step.TvFix -> {
                show(DockPhase.SENDING, DockUiState.Sending(DeviceGlyph.TV, null))
                val o = tvStep(s, h, tv)
                (o as? TvOutcome.Sent)?.let { t.verify = it.level }
                others += Other.Tv(s, o)
            }
            is Step.FanSpeed -> others += fanStep(s.level) { f -> fan.speed(f, s.level) }
            is Step.FanPower -> others += fanStep(if (s.on) fanLevel else null) { f -> fan.power(f, s.on, fanLevel) }
        }
        val hour = offAt?.let { hourOf(it) }
        val result = ac
        when {
            result == null && hour != null -> {
                voice.say(VoiceLines.offAt(hour))
                toIdle()
            }
            result == null && others.isNotEmpty() -> announceOthers(others)
            result == null -> toIdle()
            else -> announce(result.first.target, result.second, hour, t, Plan(listOf(result.first), plan.source))
        }
    }

    private suspend fun tvStep(s: Step, h: Home, c: TvController): TvOutcome {
        // A favourite goes through the set-top box alone: it needs no TV picked.
        if (s is Step.TvFav) {
            val stb = h.stb ?: return TvOutcome.NotSent
            return c.favourite(stb, h.favourites[s.slot] ?: return TvOutcome.NotSent)
        }
        val tv = h.tv ?: return TvOutcome.NotSent
        return when (s) {
            is Step.TvPower -> c.power(tv, s.on)
            is Step.TvVolume -> c.volume(tv, s.up, s.steps)
            else -> c.rescue(tv)
        }
    }

    /** [level]: the speed this sends, null for off; remembered once it went out. */
    private suspend fun fanStep(level: Int?, send: suspend (FanEncoder) -> Boolean): Other {
        val f = home().fan ?: return Other.Fan(level, sent = false)
        show(DockPhase.SENDING, DockUiState.Sending(DeviceGlyph.FAN, null))
        val sent = send(f)
        if (sent && level != null) fanLevel = level
        return Other.Fan(level, sent)
    }

    /**
     * A plan with no AC step: each TV and fan step's result in the plan's order, so none is lost. A step that went out
     * shows its result (the last one holds); V04 ("kuch nahi badla") plays only when no step went out at all.
     */
    private suspend fun announceOthers(list: List<Other>) {
        val anyOut = list.any { it.wentOut }
        var shown = false
        for (o in list) if (announceOther(o, anyOut)) shown = true
        if (!shown) toIdle()
    }

    /**
     * One TV or fan step's result (V09, V10 and the A14 lines). Returns whether it showed a result. A step that didn't
     * go out says V04 only when [anyOut] is false: after another step went out, "nothing changed" would be false.
     */
    private suspend fun announceOther(o: Other, anyOut: Boolean): Boolean {
        val nothing = if (anyOut) emptyList() else VoiceLines.v04()
        when (o) {
            is Other.Fan -> {
                if (!o.sent) {
                    voice.say(nothing)
                    return false
                }
                showResult(DockUiState.SentUnconfirmed(DeviceGlyph.FAN, o.level))
                voice.say(o.level?.let { VoiceLines.v09(it) } ?: VoiceLines.fanOff())
            }
            is Other.Tv -> when (val r = o.outcome) {
                TvOutcome.NotSent -> {
                    voice.say(nothing)
                    return false
                }
                is TvOutcome.NotNeeded -> {
                    voice.say(
                        when (r.soundOn) {
                            true -> VoiceLines.v10(soundOn = true)
                            false -> VoiceLines.tvNoSound()
                            null -> nothing
                        },
                    )
                    return false
                }
                is TvOutcome.Sent -> {
                    val step = o.step
                    if (r.level == OutcomeLevel.ACKNOWLEDGED) {
                        showResult(DockUiState.Acknowledged(null, DeviceGlyph.TV))
                        when (step) {
                            is Step.TvPower -> voice.say(VoiceLines.v10(soundOn = step.on))
                            Step.TvFix -> voice.say(VoiceLines.v10(soundOn = true))
                            else -> Unit   // a volume change speaks for itself
                        }
                    } else {
                        showResult(DockUiState.SentUnconfirmed(DeviceGlyph.TV, null))
                        voice.say(
                            when (step) {
                                is Step.TvFav -> VoiceLines.channelSent(step.slot)
                                Step.TvFix -> VoiceLines.tvNoSound()
                                else -> VoiceLines.tvSent()
                            },
                        )
                    }
                }
            }
        }
        return true
    }

    /**
     * Wizard step 8: one safe key, so the child can see the TV or fan react, and says whether it did. Like pairing it
     * is the child's setup, so there is no read-back; it still takes a rate-limit slot.
     */
    private suspend fun deviceTest(r: ActionRequest.DeviceTest, t: TraceLine) {
        t.path = "device_test"
        val h = home()
        val acquire = { rate.tryAcquire(clock()).also { if (!it) t.rateLimited = true } }
        val sent = when (r.device) {
            TestDevice.TV -> h.tv?.let { tv ->
                show(DockPhase.SENDING, DockUiState.Sending(DeviceGlyph.TV, null))
                acquire() && sendFrame(tv.key(TvKey.VOL_UP), t)
            }
            TestDevice.STB -> h.stb?.let { box ->
                show(DockPhase.SENDING, DockUiState.Sending(DeviceGlyph.TV, null))
                acquire() && sendFrame(box.key(TvKey.VOL_UP), t)
            }
            TestDevice.FAN -> h.fan?.let { fan ->
                show(DockPhase.SENDING, DockUiState.Sending(DeviceGlyph.FAN, null))
                FanController(acquire) { sendFrame(it, t) }.speed(fan, TEST_FAN_LEVEL).also { if (it) fanLevel = TEST_FAN_LEVEL }
            }
        }
        if (sent == true) t.verify = OutcomeLevel.SENT
        toIdle()
    }

    /** One TV or fan frame, its timing on the trace; false when it didn't go out. */
    private suspend fun sendFrame(p: IrPattern, t: TraceLine): Boolean {
        val tx = transmit(p) ?: return false
        if (!tx.ok) return false
        t.txStartMs += tx.startNs / 1_000_000
        t.txEndMs += tx.endNs / 1_000_000
        return true
    }

    /**
     * 'AC badal gaya' (owner, 20 Dec): the parent saw the AC take the failed step, though no beep was heard. Nothing
     * is sent. The dock now takes that state as the AC's, so the next command expects the right beep, and shows it as
     * the parent's word ("Aapne dekh liya"): never the beep's wave, never the tick or "pakka".
     */
    private suspend fun seen(failed: Plan, t: TraceLine) {
        t.path = "seen"
        val target = failed.steps.filterIsInstance<Step.AcSet>().lastOrNull()?.target ?: return toIdle()
        lastSent = target
        lastConfirmed = target
        showResult(
            DockUiState.SentUnconfirmed(
                if (target.power) DeviceGlyph.AC else DeviceGlyph.AC_OFF,
                target.tempC.takeIf { target.power },
                seen = true,
            ),
        )
        voice.say(VoiceLines.seen())
    }

    /** [failed]: what 'Phir se' sends again if this AC step failed (D6). */
    private suspend fun announce(target: AcState, level: OutcomeLevel?, hour: Clip.Hour?, t: TraceLine, failed: Plan) {
        val temp = target.tempC
        if (level == null) {
            // Refused by the rate limit (FR-SAFE-4): nothing was sent, so say so; the AC is not at fault.
            voice.say(VoiceLines.v04())
            toIdle()
            return
        }
        if (level == OutcomeLevel.FAILED) {
            val alert = alerts.raise(FaultType.AC_NOT_RESPONDING, clock())
            again = failed
            showResult(DockUiState.Failed(if (target.power) DeviceGlyph.AC else DeviceGlyph.AC_OFF))
            val state = alertState(alert)
            voice.say(
                when {
                    !target.power -> VoiceLines.offFailed(state, isNight())
                    isNight() -> VoiceLines.v13(alert != null)
                    else -> VoiceLines.v12(temp, state)
                },
            )
            return
        }
        if (!target.power) {
            // An off ends on its result and receipt like every other command; the result's hold returns to idle.
            // An off is never VERIFIED (a lit display after an off is a failure), so a heard beep is the best it gets.
            val tail = if (chup()) VoiceLines.chupTail() else emptyList()
            if (level == OutcomeLevel.ACKNOWLEDGED || level == OutcomeLevel.VERIFIED) {
                showResult(DockUiState.Acknowledged(null, DeviceGlyph.AC_OFF))
                voice.say(VoiceLines.offAcknowledged() + tail)
            } else {
                showResult(DockUiState.SentUnconfirmed(DeviceGlyph.AC_OFF, null))
                voice.say(VoiceLines.offSent() + tail)
            }
            return
        }
        when (level) {
            OutcomeLevel.VERIFIED -> { showResult(DockUiState.Verified(temp)); voice.say(VoiceLines.v07(temp, hour)) }
            OutcomeLevel.ACKNOWLEDGED -> { showResult(DockUiState.Acknowledged(temp)); voice.say(VoiceLines.v08(temp, hour)) }
            else -> {
                showResult(DockUiState.SentUnconfirmed(DeviceGlyph.AC, temp))
                voice.say(VoiceLines.sent(temp, hour) + if (chup()) VoiceLines.chupTail() else emptyList())
            }
        }
    }

    // ---- the off-time alarm --------------------------------------------------------------------------------------

    /** The AC's discrete off at the off-time (FR-AC-3). Silent at night (FR-NIGHT-1): nobody tapped. */
    private suspend fun offTime(t: TraceLine) {
        t.path = "offtime"
        scheduledOffMs = null
        val enc = home().ac ?: return
        val target = (lastSent ?: lastConfirmed ?: AcState.COMFORT).copy(power = false)
        val frame = enc.discreteOff ?: enc.encode(target)
        show(DockPhase.SENDING, DockUiState.Sending(DeviceGlyph.AC_OFF, null))
        val level = send(enc, Step.AcSet(target), frame, t) ?: return toIdle()   // rate limit: the off is not sent
        val speak = night.mayAnnounce(local(), causedByTap = false)
        if (level == OutcomeLevel.FAILED) {
            val alert = alerts.raise(FaultType.AC_NOT_RESPONDING, clock())
            again = Plan(listOf(Step.AcSet(target)), PlanSource.ROUTINE)
            showResult(DockUiState.Failed(DeviceGlyph.AC_OFF))
            val state = alertState(alert)
            if (speak) voice.say(VoiceLines.offFailed(state, night = false))
            return
        }
        if (speak && level == OutcomeLevel.ACKNOWLEDGED) voice.say(VoiceLines.offAcknowledged())
        toIdle()
    }

    // ---- power-cut recovery (A10 Step 2) -------------------------------------------------------------------------

    /**
     * One step from the restore machine (C12). Nobody tapped, so it speaks only by day (FR-PWR-5, FR-NIGHT-1) and
     * needs no yes (the restore was approved at setup). The beep after a resend is heard by the restore's own window,
     * which sends Final; so the resend has no verify window or retry of its own (the machine retries at 6:00).
     */
    private suspend fun restore(r: ActionRequest.Restore, t: TraceLine) {
        val a = r.a
        if (r.micMs > 0) {
            currentReceipt.micMs(r.micMs)
            setReceipt(ReceiptView.of(currentReceipt))
        }
        t.path = "restore:" + when (a) {
            is RestoreAction.LogOnly -> a.why.name.lowercase()
            else -> requireNotNull(a::class.simpleName).lowercase()
        }
        val speak = night.mayAnnounce(local(), causedByTap = false)
        when (a) {
            is RestoreAction.Announce -> {
                val temp = lastConfirmed?.takeIf { it.power }?.tempC ?: return
                // D10: the dock says the power is back and the AC will run again, and counts down to the resend; a press
                // now only stops it (RESTORE means CANCEL). It ends by itself a little after the resend was due, in case
                // no resend comes (the power went again, for example). Only a screen still in RESTORE goes idle.
                if (a.resendAtMs > clock()) synchronized(screenLock) {
                    hold?.cancel()
                    show(DockPhase.RESTORE, DockUiState.PowerBack(temp, clock(), a.resendAtMs))
                    hold = scope.launch {
                        delay(a.resendAtMs - clock() + RESTORE_GRACE_MS)
                        synchronized(screenLock) { if (_phase.value == DockPhase.RESTORE) toIdle() }
                    }
                }
                if (speak) voice.say(VoiceLines.restoreAnnounce(temp))
            }
            is RestoreAction.Resend -> {
                val enc = home().ac ?: return
                show(DockPhase.SENDING, DockUiState.Sending(DeviceGlyph.AC, a.state.tempC))
                if (!rate.tryAcquire(clock())) {
                    t.rateLimited = true
                    return toIdle()
                }
                val tx = transmitCopies(enc.encode(a.state), home().acCopies, t)
                if (tx == null || !tx.ok) t.error = "transmit"
                t.irMs = t.txEndMs.lastOrNull()?.let { end -> t.txStartMs.firstOrNull()?.let { end - it } }
                lastSent = a.state
                restoring = a.state
                acShown = null   // a resend means no restart beep was heard: the AC is presumed off until it confirms
                toIdle()
            }
            RestoreAction.RescheduleOff -> scheduledOffMs?.takeIf { it > clock() }?.let(offTimer::schedule)
            is RestoreAction.Final -> {
                val s = restoring ?: return
                t.verify = a.level
                if (a.level == OutcomeLevel.VERIFIED || a.level == OutcomeLevel.ACKNOWLEDGED) {
                    lastConfirmed = s
                    acShown = s
                    showResult(DockUiState.Acknowledged(s.tempC))
                    if (speak) voice.say(VoiceLines.v08(s.tempC, null))
                } else {
                    val alert = alerts.raise(FaultType.POWER_RESTORE_FAILED, clock())
                    again = Plan(listOf(Step.AcSet(s)), PlanSource.RESTORE)
                    showResult(DockUiState.Failed(DeviceGlyph.AC))
                    val state = alertState(alert)
                    if (speak) voice.say(VoiceLines.v12(s.tempC, state))
                }
                restoring = null
            }
            is RestoreAction.LogOnly -> when {
                // D10: a press stopped the resend. Nothing was sent, so "nothing changed" (a press asked, so it may be
                // said), and the AC chip no longer claims the setting from before the cut.
                a.why == RestoreAction.LogOnly.Why.CANCELLED -> {
                    acShown = null
                    voice.say(VoiceLines.v04())
                    toIdle()
                }
                else -> {
                    if (a.why == RestoreAction.LogOnly.Why.RESTARTED_BY_ITSELF && speak) voice.say(VoiceLines.v16())
                    if (_phase.value == DockPhase.RESTORE) toIdle()
                }
            }
            // The restore coordinator opens and closes the mic itself.
            RestoreAction.StartListen, RestoreAction.StopListen -> Unit
        }
    }

    /**
     * The alert bracket of V12/V13 (UI-UX §5.2): DELIVERED only if the relay took the alert within [ALERT_WAIT_MS];
     * QUEUED if it is still on its way (it keeps trying in the background) or waits for 06:00; OFF without consent.
     */
    private suspend fun alertState(alert: PendingAlert?): VoiceLines.Alert {
        if (alert == null) return VoiceLines.Alert.OFF
        val send = sendAlert ?: return VoiceLines.Alert.QUEUED
        if (alert.dueMs > clock()) return VoiceLines.Alert.QUEUED
        val job = scope.async(io) { runCatching { send(alert) }.getOrDefault(false) }
        val ok = withTimeoutOrNull(ALERT_WAIT_MS) { job.await() } == true
        return if (ok) VoiceLines.Alert.DELIVERED else VoiceLines.Alert.QUEUED
    }

    // ---- one AC command, verified, with at most one retry --------------------------------------------------------

    /** The outcome after at most one retry; null if the rate limit refused the first send (nothing was sent). */
    private suspend fun send(enc: AcEncoder, step: Step.AcSet, frame: IrPattern, t: TraceLine): OutcomeLevel? {
        val expected = expectedBeep(step, lastSent ?: lastConfirmed)
        val classifier = BeepClassifier(templates())
        // The window opens [EARLY_MS] before the first copy's transmit call returns and runs [LATE_BEEP_MS] after it.
        // Raw audio of 9 sends to the LG (20 Dec) had its beep in every one, starting 0-50 ms after the call returned
        // (the IR itself ends about 20 ms before that); FR-VER-1's 80 ms floor threw 7 of the 9 away. A late answer
        // came up to 1.43 s after a send.
        val verify = VerifyWindow(fromMs = -EARLY_MS, toMs = LATE_BEEP_MS + if (home().acCopies > 1) COPIES_EXTRA_MS else 0)
        var attempt = 0
        var level: OutcomeLevel
        while (true) {
            attempt++
            if (!rate.tryAcquire(clock())) {
                t.rateLimited = true
                if (attempt == 1) return null
                level = OutcomeLevel.FAILED   // the retry was refused: the first send's FAILED stands
                break
            }
            val quiet = chup()
            if (!quiet) beeps.arm()
            val tx = transmitCopies(frame, home().acCopies, t)
            val ev: Evidence
            if (tx == null || !tx.ok) {
                ev = Evidence(beep = null, errorBeep = false, display = null, soundChange = null)
                level = OutcomeLevel.FAILED
            } else if (quiet) {
                // Chup: no mic and no camera, so nothing can confirm it. SENT, never a retry or an alert (V20).
                ev = Evidence(beep = null, errorBeep = false, display = null, soundChange = null)
                level = OutcomeLevel.SENT
            } else {
                val opens = tx.endNs - EARLY_MS * 1_000_000L
                val heard = beeps.beeps(opens, (verify.toMs + EARLY_MS).toLong()).filter { verify.contains(tx.endNs, it.onsetNs) }
                heard.forEach { t.beepDelayMs += ((it.onsetNs - tx.endNs) / 1_000_000).toInt() }
                val kinds = heard.mapNotNull { classifier.classify(it, expected) }
                val kind = if (expected != null && expected in kinds) expected else kinds.firstOrNull()
                t.beepKind = kind
                // Field tuning: each beep heard after the send, against the learned templates (no audio, no words).
                Log.i(TAG, "beeps after send: " + heard.joinToString { e ->
                    "+${(e.onsetNs - tx.endNs) / 1_000_000} ms ${e.freqHz} Hz ${e.durationMs} ms x${e.count} -> ${classifier.classify(e, expected)}"
                } + "; expected $expected; templates ${templates()}")
                val shown = display?.read(tx.endNs + DISPLAY_AFTER_NS)
                t.display(shown)
                ev = Evidence(beep = kind, errorBeep = false, display = shown, soundChange = null)
                level = Verifier.decide(step, ev, Channels(hasDisplay = shown != null, hasBeep = templates().isNotEmpty(), hasSound = false))
            }
            if (RetryPolicy.shouldRetry(level, ev, attempt, isNight(), enc.isToggle)) {
                t.retries++
                continue
            }
            break
        }
        t.verify = level
        t.irMs = t.txEndMs.lastOrNull()?.let { end -> t.txStartMs.firstOrNull()?.let { end - it } }
        lastSent = step.target
        if (level == OutcomeLevel.VERIFIED || level == OutcomeLevel.ACKNOWLEDGED) lastConfirmed = step.target
        when (level) {
            OutcomeLevel.VERIFIED, OutcomeLevel.ACKNOWLEDGED -> acShown = step.target
            OutcomeLevel.SENT -> acShown = null
            OutcomeLevel.FAILED -> Unit
        }
        return level
    }

    /**
     * The frame [copies] times (FR-PAIR-9: 2 after a 3–4/5 placement check), each copy ≥ [COPY_GAP_MS] after the last
     * ended. Returns the last copy's timing (verification counts from its end), or null if none went out.
     */
    /**
     * Sends [copies] of the frame [COPY_GAP_MS] apart. Returns the first copy's timing (the AC may answer that one, so
     * the beep window starts at its end), or the failure if the first one failed.
     */
    private suspend fun transmitCopies(p: IrPattern, copies: Int, t: TraceLine): TxTiming? {
        var first: TxTiming? = null
        var last: TxTiming? = null
        for (i in 0 until copies.coerceIn(1, 2)) {
            last?.let { prev ->
                val waitMs = (prev.endNs + COPY_GAP_MS * 1_000_000L - nowNs() + 999_999) / 1_000_000L
                if (waitMs > 0) delay(waitMs)
            }
            val tx = transmit(p)
            if (tx == null || !tx.ok) return first ?: tx
            t.txStartMs += tx.startNs / 1_000_000
            t.txEndMs += tx.endNs / 1_000_000
            if (first == null) first = tx
            last = tx
        }
        return first
    }

    // ---- pairing (A13) -------------------------------------------------------------------------------------------

    /**
     * FR-PAIR-2 to -9, on the queue so no command interleaves with the probes; taps are ignored meanwhile. Pairing's
     * frames don't count against the rate limit (FR-SAFE-4 is about commands; a sweep alone is ~10 frames). A found
     * family is saved with the learned beeps, and 2 copies after a 3–4/5 placement check.
     */
    private suspend fun pair(r: ActionRequest.Pairing, t: TraceLine) {
        t.path = "pairing"
        val d = pairing ?: return toIdle()
        show(DockPhase.SETUP_NEEDED, DockUiState.Sending(DeviceGlyph.AC, null))
        val o = d.pair(r.brandHint, r.acWasOn, r.setTemplate)
        o.txStartNs.forEach { t.txStartMs += it / 1_000_000 }
        o.txEndNs.forEach { t.txEndMs += it / 1_000_000 }
        t.verify = o.confirm
        val res = o.result
        t.pairing = when (res) {
            is PairingResult.Paired -> {
                val copies = if (o.placement?.verdict == Placement.TILT) 2 else 1
                paired?.save(PairedAc(res.id, forced = false, templates = o.templates, copies = copies))
                lastConfirmed = null
                lastSent = null
                acShown = null
                "paired ${res.id} p=${"%.3f".format(Locale.ROOT, res.p)} probes=${o.probes}" +
                    (o.placement?.let { " placement=${it.beeps}/${it.sends}" } ?: "") + " copies=$copies"
            }
            PairingResult.Unsupported -> "unsupported probes=${o.probes}"
            is PairingResult.Aborted -> "aborted ${res.reason} probes=${o.probes}"
        }
        toIdle()
    }

    /** A13 Step 3b: a family picked by hand (debug overlay). The trace says `forced_family` from now on. */
    private fun force(r: ActionRequest.ForceFamily, t: TraceLine) {
        t.path = "forced_family"
        val store = paired ?: return
        val id = r.id
        if (id == null) {
            store.clear()
            t.pairing = "forgotten"
        } else {
            Encoders.byId(id)   // an unknown id fails here, before anything is saved
            val old = store.load()
            store.save(PairedAc(id, forced = true, templates = old?.templates.orEmpty(), copies = old?.copies ?: 1))
            t.pairing = "forced $id"
        }
        lastConfirmed = null
        lastSent = null
        acShown = null
    }

    /** FR-PAIR-9 again, after the dock was tilted or moved: 5/5 sends one copy, 3–4/5 two, ≤ 2/5 leaves it as it was. */
    private suspend fun checkPlacement(r: ActionRequest.CheckPlacement, t: TraceLine) {
        t.path = "placement"
        val d = pairing ?: return toIdle()
        val store = paired ?: return toIdle()
        val p = store.load() ?: return toIdle()
        show(DockPhase.SETUP_NEEDED, DockUiState.Sending(DeviceGlyph.AC, null))
        val o = d.checkPlacement(p.id, r.acWasOn)
        o.txStartNs.forEach { t.txStartMs += it / 1_000_000 }
        o.txEndNs.forEach { t.txEndMs += it / 1_000_000 }
        val copies = when (o.placement?.verdict) {
            Placement.GOOD -> 1
            Placement.TILT -> 2
            else -> p.copies
        }
        if (copies != p.copies) store.save(p.copy(copies = copies))
        t.pairing = "placement " + (o.placement?.let { "${it.beeps}/${it.sends}" } ?: "stopped") + " copies=$copies"
        lastConfirmed = null
        lastSent = null
        acShown = null
        toIdle()
    }

    /** FR-AC-5: one call per frame; the documented exceptions are a failed send, never a crash. */
    private suspend fun transmit(p: IrPattern): TxTiming? = try {
        withContext(io) { ir.transmit(p) }
    } catch (e: IllegalArgumentException) {
        null
    } catch (e: IllegalStateException) {
        null
    } catch (e: UnsupportedOperationException) {
        null
    }

    // ---- state ---------------------------------------------------------------------------------------------------

    private fun show(p: DockPhase, s: DockUiState) = synchronized(screenLock) {
        _night.value = isNight()
        _ui.value = s
        _phase.value = p
    }

    private fun countFrames() {
        display?.finish()?.let { currentReceipt.frames(it.read, it.saved) }
    }

    /**
     * A result: its receipt line for [receiptShowMs] (D12), the result itself for [resultHoldMs], then idle. Each timer
     * acts only if its result or line is still the newest one, since one that has already woken can't be cancelled.
     */
    private fun showResult(s: DockUiState) {
        countFrames()
        val line = setReceipt(ReceiptView.of(currentReceipt))
        receiptFade = scope.launch {
            delay(receiptShowMs)
            synchronized(screenLock) { if (receiptGen == line) _receipt.value = _receipt.value?.copy(shown = false) }
        }
        val result = synchronized(screenLock) {
            hold?.cancel()
            show(DockPhase.RESULT, s)
            ++resultGen
        }
        hold = scope.launch {
            delay(resultHoldMs)
            synchronized(screenLock) { if (resultGen == result && _phase.value == DockPhase.RESULT) toIdle() }
        }
    }

    /**
     * The one way a new receipt reaches the screen: an older result's fade is stopped first and can no longer act, so it
     * never hides a newer line (D12). Only [showResult] starts a new fade. Returns the line's number for its fade.
     */
    private fun setReceipt(r: ReceiptView): Long = synchronized(screenLock) {
        receiptFade?.cancel()
        receiptFade = null
        _receipt.value = r
        ++receiptGen
    }

    private fun toIdle() {
        again = null
        show(DockPhase.IDLE, idleState())
    }

    /**
     * Idle shows only what the AC confirmed, and the off-time still pending (from the store, so it survives a restart).
     * With nothing set up it says so by day; at night the plain clock stays (D-31: no words at night idle).
     */
    private fun idleState(): DockUiState {
        if (nothingSetUp() && !isNight()) return DockUiState.SetupNeeded()
        val ac = acShown
        val setpoint = ac?.takeIf { it.power }?.tempC
        val acOff = ac?.power == false
        val offAt = offTimer.pendingAt()?.takeIf { it > clock() }
        if (isNight()) return DockUiState.IdleNight(setpoint, acOff, offAt)
        // D11: the tile only when the bedtime routine has something set up to run (it never uses the set-top box).
        val canRun = runCatching { home().let { it.ac != null || it.tv != null || it.fan != null } }.getOrDefault(false)
        val tile = bedtimeTileShown(bedtimeTile(), canRun, night = false, local(), eveningFrom)
        return DockUiState.IdleDay(setpoint, offAt, acOff, bedtime = tile)
    }

    private fun local(): LocalTime = Instant.ofEpochMilli(clock()).atZone(zone).toLocalTime()

    private fun isNight() = night.isNight(local())

    private fun context() = PlanContext(
        base = null,   // FR-AC-1's display read before a change: not built (A11 reads only after a send)
        lastConfirmed = lastConfirmed,
        nowMs = clock(),
        local = local(),
        night = isNight(),
        // With no AC set up, a request is understood as for any AC: forHome() then leaves its steps out, and
        // confirmAndRun() says setup is needed (D9) instead of that the AC can't do it.
        acSupports = home().ac?.supports ?: AcField.entries.toSet(),
    )

    /** The one-line STATE for the model (FR-NLU-2). */
    private fun stateLine(ctx: PlanContext): String {
        val ac = lastConfirmed?.let { if (it.power) "on ${it.mode} ${it.tempC}" else "off" } ?: "unknown"
        return "ac=$ac; time=${ctx.local.withSecond(0).withNano(0)}; night=${ctx.night}"
    }

    /** "4 baje" for an off-time on the hour; null otherwise (the read-back already said "in N hours"). */
    private fun hourOf(atMs: Long): Clip.Hour? {
        val t = Instant.ofEpochMilli(atMs).atZone(zone).toLocalTime()
        return if (t.minute == 0) ReadBack.hourClip(t.hour) else null
    }

    private fun clipName(c: Clip): String = when (c) {
        is Clip.Phrase -> c.id
        is Clip.Num -> "n${c.n}"
        is Clip.Hour -> "h_${c.part.name.lowercase()}_${c.h}"
    }

    /** One trace line, filled in as the action runs. */
    private class TraceLine(val tapTs: Long) {
        var path: String? = null
        var backend: String? = null
        var audioMs: Long? = null
        var llmMs: Long? = null
        var thermal: Float? = null
        var rawCalls: String? = null
        var valid = false
        var readback = ""
        var confirm: Boolean? = null
        var irMs: Long? = null
        var verify: OutcomeLevel? = null
        val txStartMs = ArrayList<Long>()
        val txEndMs = ArrayList<Long>()
        val beepDelayMs = ArrayList<Int>()
        var beepKind: BeepKind? = null
        var display: String? = null
        var displayMargin: Float? = null
        var retries = 0
        var rateLimited = false
        var error: String? = null
        var pairing: String? = null
        var forced = false

        fun display(d: DisplayRead?) {
            display = when (d) {
                is DisplayRead.Value -> d.tempC.toString()
                DisplayRead.Dark -> "dark"
                DisplayRead.Invalid -> "invalid"
                null -> null
            }
            displayMargin = (d as? DisplayRead.Value)?.margin
        }

        fun build(nowMs: Long, simulated: Boolean) = TapTrace(
            tapTs = tapTs, path = path ?: error?.let { "error" } ?: "none", backend = backend, initMs = null, audioMs = audioMs,
            prefillTokens = null, ttftMs = null, decodeTokens = null, llmMs = llmMs, rawCalls = rawCalls, valid = valid,
            readback = readback, confirm = confirm, irMs = irMs, verify = verify, totalMs = nowMs - tapTs,
            txStartMs = txStartMs, txEndMs = txEndMs, beepDelayMs = beepDelayMs, beepKind = beepKind,
            display = display, displayMargin = displayMargin, retries = retries, thermalHeadroom = thermal, simulated = simulated,
            forcedFamily = forced, pairing = pairing, rateLimited = rateLimited,
        )
    }

    private companion object {
        const val TAG = "Runner"
        const val DISPLAY_AFTER_NS = 500_000_000L   // FR-VER-2: 0.5–3 s after the transmit
        const val COPY_GAP_MS = 100L

        /** The second copy ends about this much after the first: [COPY_GAP_MS] plus an LG frame, rounded up. */
        const val COPIES_EXTRA_MS = 250

        /** How long after a send a beep still counts (FR-VER-1 said 1.2 s; the first real AC needed more). */
        const val LATE_BEEP_MS = 2_000

        /**
         * How long before the transmit call returns a beep may start: the call returns about 20 ms after the IR ends,
         * and the LG answers at once (FR-VER-1's 80 ms floor was too late for it). Never before the frame was sent.
         */
        const val EARLY_MS = VerifyWindow.EARLY_MS
        const val ALERT_WAIT_MS = 5_000L
        const val TEST_FAN_LEVEL = 2

        /** D10: how long after the resend was due the power-back screen waits for it before going idle by itself. */
        const val RESTORE_GRACE_MS = 5_000L

        /** D5: how long the pictures wait for a tap once their line has been said. */
        const val PICK_MS = 10_000L
    }
}
