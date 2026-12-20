package app.pakka.ui.setup

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import app.pakka.core.pairing.PairingResult
import app.pakka.core.power.DrillCheck

/**
 * P1-15: the setup screens' few haptics, named by what happened. PASS and FAIL follow a check's reported result (never
 * the press that started it), ON and OFF an alert type the parent turned on or off, GRAB and RELEASE a display-check
 * corner taken and let go. PICK is for chip picks later on.
 */
enum class Feel { PASS, FAIL, ON, OFF, PICK, GRAB, RELEASE }

private const val MIN_GAP_MS = 300L

/**
 * Only while the child holds the phone: never with a mic window open (the mic would hear the buzz), never while the
 * phone works on its own from its stand (pairing's tries and its placement check, D-34), and at most one per 300 ms.
 */
fun feelAllowed(micOpen: Boolean, onStand: Boolean, sinceLastMs: Long): Boolean = !micOpen && !onStand && sinceLastMs >= MIN_GAP_MS

/** The platform effect for each feel; it follows the phone's touch-feedback setting. */
fun feelType(f: Feel): HapticFeedbackType = when (f) {
    Feel.PASS -> HapticFeedbackType.Confirm
    Feel.FAIL -> HapticFeedbackType.Reject
    Feel.ON -> HapticFeedbackType.ToggleOn
    Feel.OFF -> HapticFeedbackType.ToggleOff
    Feel.PICK -> HapticFeedbackType.SegmentTick
    Feel.GRAB -> HapticFeedbackType.GestureThresholdActivate
    Feel.RELEASE -> HapticFeedbackType.GestureEnd
}

/** A saved alert change: something turned on feels ON, something turned off OFF; no change, nothing. */
fun <T> alertFeel(before: Set<T>, after: Set<T>): Feel? = when {
    (after - before).isNotEmpty() -> Feel.ON
    (before - after).isNotEmpty() -> Feel.OFF
    else -> null
}

/** The power-cut check feels only its result, never its waiting. */
fun drillFeel(state: DrillCheck.Result?): Feel? = when (state) {
    DrillCheck.Result.PASSED -> Feel.PASS
    DrillCheck.Result.FAILED -> Feel.FAIL
    else -> null
}

/** How pairing ended, felt once the mic has closed: an AC found is PASS; not supported, or stopped, is FAIL. */
fun pairingFeel(result: PairingResult): Feel = when (result) {
    is PairingResult.Paired -> Feel.PASS
    PairingResult.Unsupported, is PairingResult.Aborted -> Feel.FAIL
}

/** Whether a mic window is open now, from the activity (the audio hub's open windows). Unknown counts as open. */
val LocalMicOpen = staticCompositionLocalOf<() -> Boolean> { { true } }

/**
 * The one way a setup screen buzzes the phone. Each call is checked by [feelAllowed] at that moment; [onStand] is true
 * while the screen runs something from the stand with nobody holding the phone (pairing and its placement check).
 * Never used on the dock.
 */
@Composable
fun rememberSetupHaptics(micOpen: () -> Boolean = LocalMicOpen.current, onStand: () -> Boolean = { false }): (Feel) -> Unit {
    val haptics = LocalHapticFeedback.current
    val open by rememberUpdatedState(micOpen)
    val stand by rememberUpdatedState(onStand)
    return remember(haptics) {
        var last = Long.MIN_VALUE / 2
        val feel: (Feel) -> Unit = { f ->
            val now = SystemClock.uptimeMillis()
            if (feelAllowed(open(), stand(), now - last)) {
                last = now
                haptics.performHapticFeedback(feelType(f))
            }
        }
        feel
    }
}

/**
 * Calls [feel] with [pick]'s answer each time [key] changes, after the state that reports it is on screen. Never for
 * the value the screen opened with, so reopening a screen with an old result says nothing.
 */
@Composable
internal fun <T> FeelOnChange(key: T, feel: (Feel) -> Unit, pick: (before: T, now: T) -> Feel?) {
    val last = remember { arrayOf<Any?>(key) }
    LaunchedEffect(key) {
        @Suppress("UNCHECKED_CAST")
        val before = last[0] as T
        last[0] = key
        if (before != key) pick(before, key)?.let(feel)
    }
}
