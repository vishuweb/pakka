package app.pakka.dock

import android.util.Log
import app.pakka.core.alerts.AlertQueue
import app.pakka.core.alerts.FaultType
import app.pakka.core.audio.BeepKind
import app.pakka.core.audio.dsp.BeepClassifier
import app.pakka.core.audio.dsp.BeepTemplate
import app.pakka.core.input.ConfirmWindow
import app.pakka.core.input.DockPhase
import app.pakka.core.input.TapAction
import app.pakka.core.input.TapOffer
import app.pakka.core.ir.AcEncoder
import app.pakka.core.ir.IrPattern
import app.pakka.core.ir.IrPort
import app.pakka.core.ir.TxTiming
import app.pakka.core.model.AcState
import app.pakka.core.model.CommandIntent
import app.pakka.core.model.DisplayRead
import app.pakka.core.model.Plan
import app.pakka.core.model.Step
import app.pakka.core.night.NightPolicy
import app.pakka.core.nlu.ClarifyReason
import app.pakka.core.nlu.Clip
import app.pakka.core.nlu.IntentGrammar
import app.pakka.core.nlu.PlanBuilder
import app.pakka.core.nlu.PlanContext
import app.pakka.core.nlu.ReadBack
import app.pakka.core.nlu.Understood
import app.pakka.core.nlu.Validation
import app.pakka.core.nlu.Validator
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
import app.pakka.speech.ListenResult
import app.pakka.speech.Listener
import app.pakka.tts.Voice
import app.pakka.tts.VoiceLines
import app.pakka.ui.dock.DeviceGlyph
import app.pakka.ui.dock.DockUiState
import app.pakka.ui.dock.ReceiptView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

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
    private val eveningFrom: LocalTime = LocalTime.of(20, 0),
    private val rate: RateLimiter = RateLimiter(),
    private val resultHoldMs: Long = 30_000,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val idleTickMs: Long = 60_000,
) {
    private val requests = Channel<ActionRequest>(Channel.UNLIMITED)

    /** YES and END_SPEECH taps for the running action. */
    val taps = MutableSharedFlow<TapAction>(extraBufferCapacity = 8)

    private val _phase = MutableStateFlow(DockPhase.IDLE)
    val phase: StateFlow<DockPhase> = _phase.asStateFlow()

    private var lastConfirmed: AcState? = null
    private var lastSent: AcState? = null
    private var acOff = false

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

    private val yesAt = MutableStateFlow<Long?>(null)
    private var hold: Job? = null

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
                if (_phase.value == DockPhase.IDLE) {
                    val n = isNight()
                    if (_night.value != n) _night.value = n
                    val s = idleState()
                    if (_ui.value != s) _ui.value = s
                }
            }
        }
    }

    fun submit(r: ActionRequest) {
        requests.trySend(r)
    }

    private fun onTap(a: TapAction) {
        when (a) {
            TapAction.YES -> if (_phase.value == DockPhase.READBACK || _phase.value == DockPhase.ASKING) yesAt.value = clock()
            TapAction.END_SPEECH -> if (_phase.value == DockPhase.LISTENING) listener.endOfSpeech()
            else -> Unit
        }
    }

    private suspend fun run(r: ActionRequest) {
        hold?.cancel()
        currentReceipt = Receipt()
        val t = TraceLine(clock())
        try {
            when (r) {
                ActionRequest.Tap -> tap(t)
                ActionRequest.OffTime -> offTime(t)
                is ActionRequest.Pairing -> t.path = "pairing"   // A13
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "action failed", e)
            t.error = e.javaClass.simpleName
            toIdle()
        }
        trace.write(TraceJson.encode(t.build(clock(), simulated)))
    }

    // ---- the tap -------------------------------------------------------------------------------------------------

    private suspend fun tap(t: TraceLine) {
        show(DockPhase.LISTENING, DockUiState.Listening(4))
        voice.say(VoiceLines.earcon())
        val heard = try {
            listener.listen(listenMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The mic could not start (a phone call, for example): like silence, nothing is sent.
            Log.w(TAG, "listen failed", e)
            ListenResult.Silence
        }

        var v: Validation? = null
        if (heard is ListenResult.Heard) {
            when (val m = grammar.match(heard.text)) {
                is Understood.Matched -> {
                    t.path = "grammar"
                    v = PlanBuilder.fromIntent(m, context())
                }
                Understood.NoMatch -> v = askModel(heard, t)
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

        val plan = (v as? Validation.Ok)?.plan?.let { forHome(it) }
        if (plan == null) {
            t.valid = false
            voice.say(ReadBack.forClarify(v as? Validation.Clarify ?: Validation.Clarify(ClarifyReason.NOT_SUPPORTED)))
            toIdle()
            return
        }
        t.valid = true
        val ctx = context()
        val readBack = question ?: ReadBack.forPlan(plan, ctx)
        t.readback = readBack.joinToString(" ") { clipName(it) }

        yesAt.value = null
        show(DockPhase.READBACK, DockUiState.ReadBack(plan))
        voice.say(readBack)
        val window = ConfirmWindow(clock())
        show(DockPhase.ASKING, DockUiState.WaitingYes(plan))
        withTimeoutOrNull((window.deadlineMs - clock()).coerceAtLeast(0) + 1) { yesAt.first { it != null } }
        val yes = window.answer(yesAt.value, clock()) == true
        t.confirm = yes
        if (!yes) {
            if (!isNight()) voice.say(VoiceLines.v04())
            toIdle()
            return
        }
        execute(plan, t)
    }

    private suspend fun askModel(heard: ListenResult.Heard, t: TraceLine): Validation? {
        val p = planner ?: return null
        show(DockPhase.THINKING, _ui.value)
        val ctx = context()
        val calls = try {
            p.planAudio(heard.pcm, stateLine(ctx))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "model failed", e)
            null
        } ?: return null
        t.path = "model"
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

    /** Only steps for paired devices. TV and fan steps wait for A14 (TV power also needs the sound check, FR-SAFE-5). */
    private fun forHome(p: Plan): Plan? {
        val h = home()
        val steps = p.steps.filter {
            when (it) {
                is Step.AcSet, is Step.AcOffAt -> h.ac != null
                else -> false
            }
        }
        return if (steps.isEmpty()) null else p.copy(steps = steps)
    }

    private suspend fun execute(plan: Plan, t: TraceLine) {
        val enc = home().ac ?: return toIdle()
        var ac: Pair<Step.AcSet, OutcomeLevel?>? = null
        var offAt: Long? = null
        for (s in plan.steps) when (s) {
            is Step.AcSet -> {
                show(DockPhase.SENDING, DockUiState.Sending(if (s.target.power) DeviceGlyph.AC else DeviceGlyph.AC_OFF, s.target.tempC.takeIf { s.target.power }))
                ac = s to send(enc, s, enc.encode(s.target), t)
            }
            is Step.AcOffAt -> {
                offTimer.schedule(s.atEpochMs)
                offAt = s.atEpochMs
            }
            else -> Unit
        }
        val hour = offAt?.let { hourOf(it) }
        val result = ac
        when {
            result == null && hour != null -> {
                voice.say(VoiceLines.offAt(hour))
                toIdle()
            }
            result == null -> toIdle()
            else -> announce(result.first.target, result.second, hour, t)
        }
    }

    private suspend fun announce(target: AcState, level: OutcomeLevel?, hour: Clip.Hour?, t: TraceLine) {
        val temp = target.tempC
        if (level == null) {
            // Refused by the rate limit (FR-SAFE-4): nothing was sent, so say so; the AC is not at fault.
            voice.say(VoiceLines.v04())
            toIdle()
            return
        }
        if (level == OutcomeLevel.FAILED) {
            val alert = alerts.raise(FaultType.AC_NOT_RESPONDING, clock())
            val state = if (alert == null) VoiceLines.Alert.OFF else VoiceLines.Alert.QUEUED
            showResult(DockUiState.Failed(if (target.power) DeviceGlyph.AC else DeviceGlyph.AC_OFF))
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
            if (level == OutcomeLevel.ACKNOWLEDGED) voice.say(VoiceLines.offAcknowledged())
            toIdle()
            return
        }
        when (level) {
            OutcomeLevel.VERIFIED -> { showResult(DockUiState.Verified(temp)); voice.say(VoiceLines.v07(temp, hour)) }
            OutcomeLevel.ACKNOWLEDGED -> { showResult(DockUiState.Acknowledged(temp)); voice.say(VoiceLines.v08(temp, hour)) }
            else -> { showResult(DockUiState.SentUnconfirmed(DeviceGlyph.AC, temp)); voice.say(VoiceLines.sent(temp, hour)) }
        }
    }

    // ---- the off-time alarm --------------------------------------------------------------------------------------

    /** The AC's discrete off at the off-time (FR-AC-3). Silent at night (FR-NIGHT-1): nobody tapped. */
    private suspend fun offTime(t: TraceLine) {
        t.path = "offtime"
        val enc = home().ac ?: return
        val target = (lastSent ?: lastConfirmed ?: AcState.COMFORT).copy(power = false)
        val frame = enc.discreteOff ?: enc.encode(target)
        show(DockPhase.SENDING, DockUiState.Sending(DeviceGlyph.AC_OFF, null))
        val level = send(enc, Step.AcSet(target), frame, t) ?: return toIdle()   // rate limit: the off is not sent
        val speak = night.mayAnnounce(local(), causedByTap = false)
        if (level == OutcomeLevel.FAILED) {
            val alert = alerts.raise(FaultType.AC_NOT_RESPONDING, clock())
            showResult(DockUiState.Failed(DeviceGlyph.AC_OFF))
            if (speak) voice.say(VoiceLines.offFailed(if (alert == null) VoiceLines.Alert.OFF else VoiceLines.Alert.QUEUED, night = false))
            return
        }
        if (speak && level == OutcomeLevel.ACKNOWLEDGED) voice.say(VoiceLines.offAcknowledged())
        toIdle()
    }

    // ---- one AC command, verified, with at most one retry --------------------------------------------------------

    /** The outcome after at most one retry; null if the rate limit refused the first send (nothing was sent). */
    private suspend fun send(enc: AcEncoder, step: Step.AcSet, frame: IrPattern, t: TraceLine): OutcomeLevel? {
        val expected = expectedBeep(step, lastSent ?: lastConfirmed)
        val classifier = BeepClassifier(templates())
        val verify = VerifyWindow()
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
            beeps.arm()
            val tx = transmit(frame)
            val ev: Evidence
            if (tx == null || !tx.ok) {
                ev = Evidence(beep = null, errorBeep = false, display = null, soundChange = null)
                level = OutcomeLevel.FAILED
            } else {
                t.txStartMs += tx.startNs / 1_000_000
                t.txEndMs += tx.endNs / 1_000_000
                val heard = beeps.beeps(tx.endNs, verify.toMs.toLong()).filter { verify.contains(tx.endNs, it.onsetNs) }
                heard.forEach { t.beepDelayMs += ((it.onsetNs - tx.endNs) / 1_000_000).toInt() }
                val kinds = heard.mapNotNull { classifier.classify(it) }
                val kind = if (expected != null && expected in kinds) expected else kinds.firstOrNull()
                t.beepKind = kind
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
        if (level != OutcomeLevel.FAILED) acOff = !step.target.power
        return level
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

    private fun show(p: DockPhase, s: DockUiState) {
        _night.value = isNight()
        _ui.value = s
        _phase.value = p
    }

    private fun showResult(s: DockUiState) {
        _receipt.value = ReceiptView.of(currentReceipt)
        show(DockPhase.RESULT, s)
        hold = scope.launch {
            delay(resultHoldMs)
            if (_phase.value == DockPhase.RESULT) toIdle()
        }
    }

    private fun toIdle() = show(DockPhase.IDLE, idleState())

    private fun idleState(): DockUiState {
        val setpoint = lastConfirmed?.takeIf { it.power }?.tempC
        return if (isNight()) DockUiState.IdleNight(setpoint, acOff) else DockUiState.IdleDay(setpoint)
    }

    private fun local(): LocalTime = Instant.ofEpochMilli(clock()).atZone(zone).toLocalTime()

    private fun isNight() = night.isNight(local())

    private fun context() = PlanContext(
        base = null,   // the display read before a change comes with A11 (FR-AC-1)
        lastConfirmed = lastConfirmed,
        nowMs = clock(),
        local = local(),
        night = isNight(),
        acSupports = home().ac?.supports ?: emptySet(),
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
            tapTs = tapTs, path = path ?: error?.let { "error" } ?: "none", backend = null, initMs = null, audioMs = null,
            prefillTokens = null, ttftMs = null, decodeTokens = null, llmMs = null, rawCalls = rawCalls, valid = valid,
            readback = readback, confirm = confirm, irMs = irMs, verify = verify, totalMs = nowMs - tapTs,
            txStartMs = txStartMs, txEndMs = txEndMs, beepDelayMs = beepDelayMs, beepKind = beepKind,
            display = display, displayMargin = displayMargin, retries = retries, simulated = simulated,
        )
    }

    private companion object {
        const val TAG = "Runner"
        const val DISPLAY_AFTER_NS = 500_000_000L   // FR-VER-2: 0.5–3 s after the transmit
    }
}
