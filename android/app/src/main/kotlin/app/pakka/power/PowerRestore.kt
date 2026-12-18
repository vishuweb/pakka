package app.pakka.power

import android.content.Context
import androidx.core.content.edit
import app.pakka.core.model.AcState
import app.pakka.core.power.DrillCheck
import app.pakka.core.power.PlugEdges
import app.pakka.core.power.RestoreAction
import app.pakka.core.power.RestoreEvent
import app.pakka.core.power.RestoreMachine
import app.pakka.dock.ActionRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The setup drill's result (FR-PWR-6): null until it has run. */
interface DrillStore {
    fun passed(): Boolean?
    fun save(passed: Boolean, atMs: Long)
}

class PrefsDrillStore(context: Context) : DrillStore {
    private val prefs = context.getSharedPreferences("pakka_power", Context.MODE_PRIVATE)
    override fun passed(): Boolean? = if (prefs.contains(KEY_PASSED)) prefs.getBoolean(KEY_PASSED, false) else null
    override fun save(passed: Boolean, atMs: Long) = prefs.edit { putBoolean(KEY_PASSED, passed); putLong(KEY_AT, atMs) }

    private companion object {
        const val KEY_PASSED = "drill_passed"
        const val KEY_AT = "drill_ms"
    }
}

/**
 * A10 Steps 2–3: power-cut recovery put together. Charger samples (from [PowerWatcher]) and taps go through
 * [PlugEdges] into the [RestoreMachine] (C12), one at a time; it ticks at the machine's [RestoreMachine.nextAt]. Mic
 * actions open and close the restore window here ([listen] reports each beep heard); every other action goes to the
 * runner's queue as [ActionRequest.Restore]. Recovery is on only after the setup drill passed; during the drill the
 * child's deliberate cut never starts a restore.
 */
class PowerRestore(
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val store: DrillStore,
    private val lastConfirmed: () -> AcState?,
    private val night: (Long) -> Boolean,
    private val listen: suspend (onBeep: (Long) -> Unit) -> Unit,
    private val submit: (ActionRequest) -> Unit,
    private val log: (String) -> Unit = {},
) {
    private sealed interface Msg {
        data class Event(val e: RestoreEvent) : Msg
        data class StartDrill(val timeoutMs: Long, val done: CompletableDeferred<DrillCheck.Result>) : Msg
        data object StopDrill : Msg
    }

    private val msgs = Channel<Msg>(Channel.UNLIMITED)
    private val edges = PlugEdges()
    private var machine = newMachine()
    private var drill: Pair<DrillCheck, CompletableDeferred<DrillCheck.Result>>? = null
    private var ticker: Job? = null
    private var mic: Job? = null
    private var micFrom = 0L

    /** The mic time of the window that just closed, for the next step sent to the runner. */
    private var micMs = 0L

    private val _drillState = MutableStateFlow<DrillCheck.Result?>(null)

    /** The running drill's state for the setup screen; null when no drill runs. */
    val drillState: StateFlow<DrillCheck.Result?> = _drillState.asStateFlow()

    init {
        scope.launch {
            for (m in msgs) {
                try {
                    handle(m)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("restore step failed: $e")   // one bad step never stops recovery
                }
            }
        }
    }

    /** Recovery is on (the drill passed). */
    fun enabled(): Boolean = store.passed() == true

    /** From [PowerWatcher]: the charger has power, or not. Repeats from the two sources are dropped. */
    fun plug(plugged: Boolean) {
        val at = clock()
        synchronized(edges) { edges.sample(plugged, at) }?.let { msgs.trySend(Msg.Event(it)) }
    }

    /** The parent pressed the button or tapped the screen (cancels the announce). */
    fun tap() {
        msgs.trySend(Msg.Event(RestoreEvent.Tap(clock())))
    }

    /** Runs the setup drill until it passes or fails, saves the result and turns recovery on or off. */
    suspend fun drill(timeoutMs: Long = DRILL_TIMEOUT_MS): DrillCheck.Result {
        val done = CompletableDeferred<DrillCheck.Result>()
        msgs.send(Msg.StartDrill(timeoutMs, done))
        return done.await()
    }

    fun stopDrill() {
        msgs.trySend(Msg.StopDrill)
    }

    private fun newMachine() = RestoreMachine(enabled = enabled(), lastConfirmed = lastConfirmed, night = night)

    private suspend fun handle(m: Msg) {
        when (m) {
            is Msg.StartDrill -> {
                drill?.second?.cancel()
                stopMic()
                micMs = 0
                machine = newMachine()
                drill = DrillCheck(clock(), m.timeoutMs) to m.done
                _drillState.value = DrillCheck.Result.WAITING
            }
            Msg.StopDrill -> {
                drill?.second?.cancel()
                drill = null
                _drillState.value = null
            }
            is Msg.Event -> {
                val d = drill
                if (d != null) drillStep(d, m.e) else machine.on(m.e).forEach { act(it) }
            }
        }
        reschedule()
    }

    private fun drillStep(d: Pair<DrillCheck, CompletableDeferred<DrillCheck.Result>>, e: RestoreEvent) {
        val r = d.first.on(e)
        _drillState.value = r
        if (r == DrillCheck.Result.PASSED || r == DrillCheck.Result.FAILED) {
            store.save(r == DrillCheck.Result.PASSED, clock())
            log("drill $r")
            machine = newMachine()
            drill = null
            d.second.complete(r)
        }
    }

    private suspend fun act(a: RestoreAction) {
        log("restore $a")
        when (a) {
            RestoreAction.StartListen -> {
                stopMic()
                micFrom = clock()
                mic = scope.launch { listen { at -> msgs.trySend(Msg.Event(RestoreEvent.Beep(at))) } }
            }
            RestoreAction.StopListen -> stopMic()
            else -> {
                submit(ActionRequest.Restore(a, micMs))
                micMs = 0
            }
        }
    }

    /** Closes the mic and waits until it is closed, so its time lands before the next step's receipt starts. */
    private suspend fun stopMic() {
        val m = mic ?: return
        mic = null
        m.cancelAndJoin()
        micMs = clock() - micFrom
    }

    private fun reschedule() {
        ticker?.cancel()
        val due = listOfNotNull(machine.nextAt(), drill?.first?.nextAt()).minOrNull() ?: return
        ticker = scope.launch {
            delay((due - clock()).coerceAtLeast(0))
            msgs.send(Msg.Event(RestoreEvent.Tick(clock())))
        }
    }

    companion object {
        const val DRILL_TIMEOUT_MS = 180_000L
    }
}
