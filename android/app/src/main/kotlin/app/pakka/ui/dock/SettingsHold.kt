package app.pakka.ui.dock

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/**
 * O2: Settings opens only after a top corner of the dock is held for 3 s. A release before that is an ordinary tap
 * (tap = listen), wherever it was, so the parent's slow or shaky press is never swallowed. A ring fills at the held
 * corner from 1 s, so ordinary and slow taps never show it.
 */
object SettingsHold {
    const val HOLD_MS = 3_000L
    const val RING_AFTER_MS = 1_000L

    /** Each top corner is a square this many mm wide, measured on the whole screen. */
    const val CORNER_MM = 15f
    const val RING_RADIUS_MM = 9f
    const val RING_STROKE_MM = 1.2f

    fun inCorner(x: Float, y: Float, width: Float, corner: Float) = y <= corner && (x <= corner || x >= width - corner)

    /** How full the ring is after [heldMs]; null (no ring) for the first second. */
    fun ring(heldMs: Long): Float? = if (heldMs < RING_AFTER_MS) null else (heldMs.toFloat() / HOLD_MS).coerceAtMost(1f)
}

/**
 * The hold, watched at the Initial pass so it sees the press before the dock's clickable and never consumes it unless
 * the hold completes. Lifting the finger or sliding out of the corner ends it. The 3 s is a pointer-scope timeout on
 * the real clock, not an animation, so "Remove animations" can't shorten it. Once held, the rest of the gesture is
 * consumed, so the clickable below cancels its tap and nothing starts listening.
 */
internal fun Modifier.settingsHold(cornerPx: Float, onStart: (Offset) -> Unit, onEnd: () -> Unit, onHeld: () -> Unit) =
    pointerInput(cornerPx) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val width = size.width.toFloat()
            if (!SettingsHold.inCorner(down.position.x, down.position.y, width, cornerPx)) return@awaitEachGesture
            onStart(down.position)
            try {
                // Null when the time ran out with the finger still in the corner.
                val ended = withTimeoutOrNull(SettingsHold.HOLD_MS) {
                    var holding = true
                    while (holding) {
                        val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                        holding = c != null && c.pressed && SettingsHold.inCorner(c.position.x, c.position.y, width, cornerPx)
                    }
                    true
                }
                if (ended == null) {
                    onHeld()
                    do {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        e.changes.forEach { it.consume() }
                    } while (e.changes.any { it.pressed })
                }
            } finally {
                onEnd()
            }
        }
    }
