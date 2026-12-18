package app.pakka.camera

import app.pakka.core.model.DisplayRead

/**
 * When the frames read so far answer "what does the display show" (research 04 §2.5): the newest clear value, where
 * clear is one frame with margin ≥ [ONE_FRAME] or the two newest values agreeing with margin ≥ [TWO_FRAMES] each.
 * Before the deadline the newest frame must itself be a value, so a frame caught mid-change makes it wait instead of
 * answering with the number from before the change. At the deadline: the last clear value if any, else Dark if
 * every frame was dark, else Invalid; no frames at all is no evidence (null).
 */
object FrameRule {
    const val ONE_FRAME = 0.35f
    const val TWO_FRAMES = 0.2f

    sealed interface Decision {
        data object Wait : Decision
        data class Done(val read: DisplayRead?) : Decision
    }

    fun decide(reads: List<DisplayRead>, final: Boolean): Decision {
        if (reads.isEmpty()) return if (final) Decision.Done(null) else Decision.Wait
        val clear = clear(reads.filterIsInstance<DisplayRead.Value>())
        if (clear != null && reads.last() is DisplayRead.Value) return Decision.Done(clear)
        if (!final) return Decision.Wait
        if (clear != null) return Decision.Done(clear)
        return Decision.Done(if (reads.all { it == DisplayRead.Dark }) DisplayRead.Dark else DisplayRead.Invalid)
    }

    private fun clear(values: List<DisplayRead.Value>): DisplayRead.Value? {
        val last = values.lastOrNull() ?: return null
        if (last.margin >= ONE_FRAME) return last
        val prev = values.getOrNull(values.size - 2) ?: return null
        return if (prev.tempC == last.tempC && prev.margin >= TWO_FRAMES && last.margin >= TWO_FRAMES) last else null
    }
}
