package app.pakka.llm

import app.pakka.core.nlu.ToolCall
import app.pakka.dock.PlanStats
import app.pakka.dock.Planner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/** Where the model runs, tried in this order (research 01 §2.8): audio always on the CPU, as Gallery does. */
enum class BackendChoice(val label: String, val audio: Boolean) {
    GPU_AUDIO("gpu+audio", true),
    CPU_AUDIO("cpu+audio", true),
    CPU_TEXT("cpu text-only", false),
}

/** A loaded model. [send] is one turn in a fresh conversation, with the tools and a required tool call; cancellable. */
interface LlmModel {
    val choice: BackendChoice
    suspend fun send(wav: ByteArray?, text: String): List<ToolCall>
    fun close()
}

/** Loads the model on one backend; throws if that backend can't. */
interface LlmRuntime {
    suspend fun open(path: String, choice: BackendChoice): LlmModel
}

/** A12 Step 3: a phone sold as 8 GB reports about 7.3–7.6 GB; below 7 GB the dock uses fixed phrases only. */
object PhoneTier {
    const val MIN_RAM_BYTES = 7_000_000_000L
    fun allowsModel(totalRamBytes: Long) = totalRamBytes >= MIN_RAM_BYTES
}

/**
 * A12: Gemma 4 E2B as the runner's [Planner]. [open] tries GPU, then CPU, then CPU text-only; none → no planner
 * (fixed phrases). Each request is one model call at a time, at most [timeoutMs] (then cancelled), skipped when the
 * phone is hot. The calls go back unchecked: the runner's Validator decides, and the read-back is templated.
 *
 * The limit is [TIMEOUT_MS]: on the realme NARZO 70 Pro a typed request took 7.8–9.7 s (19 Dec), so the first 8 s limit
 * cut off about half of them (owner: raise it to 15 s). The dock shows its "thinking" state meanwhile.
 */
class LlmEngine(
    private val runtime: LlmRuntime,
    private val totalRamBytes: Long,
    private val hot: () -> Boolean,
    private val clock: () -> Long,
    private val timeoutMs: Long = TIMEOUT_MS,
    private val headroom: () -> Float? = { null },
    private val log: (String) -> Unit = {},
) : Planner {
    val allowed = PhoneTier.allowsModel(totalRamBytes)
    private val _status = MutableStateFlow(if (allowed) "not loaded" else ramNote())
    val status: StateFlow<String> = _status

    @Volatile private var model: LlmModel? = null
    @Volatile private var stats: PlanStats? = null
    private val mutex = Mutex()

    /** Why there is no model yet (no file, a rejected file, checking the file). */
    fun note(text: String) {
        if (allowed && model == null) _status.value = text
    }

    suspend fun open(path: String): BackendChoice? {
        if (!allowed) {
            _status.value = ramNote()
            return null
        }
        model?.let { return it.choice }
        _status.value = "loading"
        val t0 = clock()
        for (c in BackendChoice.entries) {
            val m = try {
                runtime.open(path, c)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                log("model: ${c.label} failed: ${e.javaClass.simpleName}: ${e.message}")
                null
            } ?: continue
            model = m
            _status.value = String.format(Locale.ROOT, "ready: %s, loaded in %.1f s", c.label, (clock() - t0) / 1000.0)
            log("model: ${_status.value}")
            return c
        }
        _status.value = "failed to load on the GPU or the CPU: fixed phrases only"
        return null
    }

    override fun ready(): Boolean = model != null

    override suspend fun planAudio(pcm: ByteArray, state: String): List<ToolCall>? {
        val m = model ?: return null
        val audioMs = pcm.size / (Prompt.SAMPLE_RATE * 2 / 1000L)
        if (!m.choice.audio) {
            stats = PlanStats(m.choice.label, audioMs, 0, "no audio on this backend", headroom())
            return null
        }
        return call(m, Prompt.wav(pcm), Prompt.userTurn(state, null), audioMs)
    }

    override suspend fun planText(text: String, state: String): List<ToolCall>? {
        val m = model ?: return null
        return call(m, null, Prompt.userTurn(state, text), null)
    }

    override fun lastStats(): PlanStats? = stats

    fun close() {
        val m = model ?: return
        model = null
        m.close()
        _status.value = "closed"
    }

    private suspend fun call(m: LlmModel, wav: ByteArray?, text: String, audioMs: Long?): List<ToolCall>? = mutex.withLock {
        if (model !== m) return null
        val h = headroom()
        if (hot()) {
            stats = PlanStats(m.choice.label, audioMs, 0, "hot", h)
            return null
        }
        val t0 = clock()
        var outcome = "ok"
        val calls = try {
            withTimeoutOrNull(timeoutMs) { m.send(wav, text) } ?: run {
                outcome = "timeout"
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            outcome = "error ${e.javaClass.simpleName}"
            log("model: $outcome: ${e.message}")
            null
        }
        stats = PlanStats(m.choice.label, audioMs, clock() - t0, outcome, h)
        calls
    }

    companion object {
        /** The longest one model call may take before it is cancelled. */
        const val TIMEOUT_MS = 15_000L
    }

    private fun ramNote() = String.format(Locale.ROOT, "fixed phrases only: this phone has %.1f GB of RAM (Gemma needs an 8 GB phone)", totalRamBytes / 1e9)
}
