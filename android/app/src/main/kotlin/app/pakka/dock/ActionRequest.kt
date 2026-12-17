package app.pakka.dock

import app.pakka.core.ir.AcEncoder
import app.pakka.core.ir.tv.TvEncoder
import app.pakka.core.model.DisplayRead
import app.pakka.core.nlu.ToolCall

/** What the runner is asked to do; one queue, one at a time. A10 adds Restore. */
sealed interface ActionRequest {
    /** The bed button or the talk area, while idle. */
    data object Tap : ActionRequest

    /** The off-time alarm fired (A10 Step 4). */
    data object OffTime : ActionRequest

    /** Pairing (A13). */
    data class Pairing(val brandHint: String?) : ActionRequest
}

/** The AC display, read by the camera (A11). Null: no camera or no crop. */
interface DisplaySource {
    suspend fun read(notBeforeNs: Long): DisplayRead?
}

/** Gemma on the phone (A12). Null result: no model, or it gave nothing usable. */
interface Planner {
    suspend fun planAudio(pcm: ByteArray, state: String): List<ToolCall>?
    suspend fun planText(text: String, state: String): List<ToolCall>?
}

/** The phone's own alarm for an off-time (A10 Step 4, D-05). */
interface OffTimer {
    fun schedule(atEpochMs: Long)
    fun cancel()
}

/** The devices paired at setup. TV and fan steps wait for A14; until then they are left out of plans. */
data class Home(val ac: AcEncoder?, val tv: TvEncoder? = null)
