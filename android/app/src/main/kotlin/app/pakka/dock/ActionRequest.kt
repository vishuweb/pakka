package app.pakka.dock

import app.pakka.core.audio.dsp.BeepTemplate
import app.pakka.core.ir.AcEncoder
import app.pakka.core.ir.fan.FanEncoder
import app.pakka.core.ir.tv.TvEncoder
import app.pakka.core.model.DisplayRead
import app.pakka.core.nlu.ToolCall
import app.pakka.core.power.RestoreAction

/** What the runner is asked to do; one queue, one at a time. A10 adds Restore. */
sealed interface ActionRequest {
    /** The bed button or the talk area, while idle. */
    data object Tap : ActionRequest

    /** D6: 'Phir se' on the Failed screen: the AC step that just failed, read back again for a yes. */
    data object Retry : ActionRequest

    /**
     * 'AC badal gaya' on the Failed screen (owner, 20 Dec): the parent saw the AC change although Pakka heard no beep.
     * Nothing is sent; the dock takes the parent's word for the AC's state and says so, never as a beep or a reading.
     */
    data object Seen : ActionRequest

    /** D11: the bedtime tile: the bedtime plan through the same read-back and yes, with no mic. */
    data object Bedtime : ActionRequest

    /** The off-time alarm fired (A10 Step 4). */
    data object OffTime : ActionRequest

    /** A12 Step 4b (FR-NLU-2 fallback): words typed in the debug overlay, through the model and the same read-back. */
    data class Typed(val text: String) : ActionRequest

    /**
     * Pairing (A13). [acWasOn]: the child's answer to "is the AC on now?", so it can be put back (the display reading,
     * A11, will replace the question). [setTemplate]: the SET beep learned from the remote's presses, if any.
     */
    data class Pairing(val brandHint: String?, val acWasOn: Boolean = false, val setTemplate: BeepTemplate? = null) : ActionRequest

    /** FR-PAIR-9 again for the paired AC, after the dock was tilted or moved ("then check again"). */
    data class CheckPlacement(val acWasOn: Boolean = false) : ActionRequest

    /** Debug overlay (A13 Step 3b): send to this family without pairing; null forgets the AC. Never a pairing result. */
    data class ForceFamily(val id: String?) : ActionRequest

    /**
     * One step of power-cut recovery (A10 Step 2, C12), on the same queue so it never interleaves with a command.
     * [micMs]: how long the restore window had the mic open, carried by the step after it closed (FR-PRIV-2).
     */
    /** Wizard step 8: one safe key so the child can see the device react (TV or box volume up, fan speed 2). */
    data class DeviceTest(val device: TestDevice) : ActionRequest

    /** The phone was turned face down ([on]) or back up: chup (FR-PRIV-4), said as V18. */
    data class Chup(val on: Boolean) : ActionRequest

    data class Restore(val a: RestoreAction, val micMs: Long = 0) : ActionRequest
}

/** The AC display, read by the camera (A11). Null: no camera or no crop. */
interface DisplaySource {
    /** At the start of a request: get ready to read (the camera starts, so it has settled when the IR goes out). */
    fun prepare() {}

    suspend fun read(notBeforeNs: Long): DisplayRead?

    /** The action is over: stop the camera now and say how many frames it read (and kept, eval build only). */
    fun finish(): FrameUse = FrameUse.NONE
}

/** Camera frames one action read, and how many of them the eval build kept for the test set (FR-PRIV-1's receipt). */
data class FrameUse(val read: Int, val saved: Int = 0) {
    companion object {
        val NONE = FrameUse(0)
    }
}

/** Gemma on the phone (A12). Null result: no model, or it gave nothing usable. */
interface Planner {
    /** False while there is no model (not loaded, no file, a small phone): the dock then never shows "thinking". */
    fun ready(): Boolean = true

    suspend fun planAudio(pcm: ByteArray, state: String): List<ToolCall>?
    suspend fun planText(text: String, state: String): List<ToolCall>?

    /** How the last call went, for the trace. */
    fun lastStats(): PlanStats? = null
}

/** One model call: the backend, the audio length, the time it took and how it ended ("ok", "timeout", "hot", …). */
data class PlanStats(val backend: String, val audioMs: Long?, val llmMs: Long, val outcome: String, val thermalHeadroom: Float? = null)

/** The phone's own alarm for an off-time (A10 Step 4, D-05). */
interface OffTimer {
    fun schedule(atEpochMs: Long)
    fun cancel()

    /** The pending off-time, also after a restart (the dock shows it, D-31); null when none is set. */
    fun pendingAt(): Long?
}

/**
 * The devices set up at setup; a step for a device that isn't here is left out of the plan. [acCopies]: 2 after a
 * 3–4/5 placement check (FR-PAIR-9). [forced]: the AC family was picked by hand, not paired. [stb]: the set-top box
 * the [favourites] (slot 1–5 to channel digits) are sent to.
 */
data class Home(
    val ac: AcEncoder?,
    val tv: TvEncoder? = null,
    val acCopies: Int = 1,
    val forced: Boolean = false,
    val stb: TvEncoder? = null,
    val fan: FanEncoder? = null,
    val favourites: Map<Int, String> = emptyMap(),
)

enum class TestDevice { TV, STB, FAN }
