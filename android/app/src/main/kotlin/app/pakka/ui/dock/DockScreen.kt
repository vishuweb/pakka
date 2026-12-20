package app.pakka.ui.dock

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import app.pakka.core.input.Pick
import app.pakka.core.model.AcState
import app.pakka.demo.DemoMode
import app.pakka.ui.theme.DockBlack
import app.pakka.ui.theme.DockDimens
import app.pakka.ui.theme.LocalAnimationsOn
import app.pakka.ui.theme.bedsidePalette
import app.pakka.ui.theme.mm
import app.pakka.ui.theme.rememberAnimationsOn
import kotlinx.coroutines.delay
import java.time.ZoneId

/**
 * The dock, in design A, the bedside clock (D-31; [BedsideDock]). The whole screen is the talk area (FR-IN-5): a tap
 * anywhere calls [onTalkAreaTap], with no ripple and no vibration, however long the press. [onTalkAreaDown] is told
 * when each press goes down, so a press held through the end of the read-back is judged by when it began (D2,
 * KeyRouter). Holding a top corner for 3 s calls [onSettingsHold] instead (O2, [SettingsHold]), with a dim ring
 * filling at the corner from 1 s; TalkBack
 * gets it as the custom action "Open settings". In demo mode [demoAc] is the virtual AC's state,
 * shown in a small pill at the top, which says "unplugged" instead when [demoUnplugged]. [nowMs] is for the states gallery and previews; otherwise the clock follows the
 * phone's time. [onRetry] is the 'Phir se' pill on a failure (D6), [onPick] a picture after a second miss (D5), and
 * [onBedtimeTap] the "Sone ka time" tile (D11): targets inside the talk area that take their own tap; the gallery passes
 * none, so a tap there still steps through it.
 */
@Composable
fun DockScreen(
    state: DockUiState,
    night: Boolean,
    receipt: ReceiptView?,
    onTalkAreaTap: () -> Unit,
    onTalkAreaDown: () -> Unit = {},
    onSettingsHold: (() -> Unit)? = null,
    zone: ZoneId = ZoneId.systemDefault(),
    demoAc: AcState? = null,
    notice: String? = null,
    nowMs: Long? = null,
    demoUnplugged: Boolean = false,
    onRetry: (() -> Unit)? = null,
    onPick: ((Pick) -> Unit)? = null,
    onBedtimeTap: (() -> Unit)? = null,
    onSayAgain: (() -> Unit)? = null,
    onChanged: (() -> Unit)? = null,
) {
    val view = bedside(state, night, zone)
    // The clock ticks on the minute, and on the second only while the power-back countdown is up (D10); the gallery and
    // previews pass a fixed [nowMs].
    val tickMs = clockTickMs(state)
    val live by produceState(System.currentTimeMillis(), tickMs) {
        while (true) {
            val t = System.currentTimeMillis()
            value = t
            delay(tickMs - t % tickMs + 50)
        }
    }
    val now = nowMs ?: live
    // Pressed state for the press dip (P1-08): it shows only on what the current state takes a tap on.
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    // Asked as each glyph, tint or chip is composed: is this its first appearance in this very state? If not, it is
    // the same screen built again (turned on its side, or back from the overlay), not news, and appears finished.
    val firstTime: (Any) -> Boolean = { appearances.first(state, it) }
    val palette = bedsidePalette(night)
    // O2: where a top corner is held, and how full its ring is (null: none yet).
    var holdAt by remember { mutableStateOf<Offset?>(null) }
    var ring by remember { mutableStateOf<Float?>(null) }
    val held by rememberUpdatedState(onSettingsHold)
    val down by rememberUpdatedState(onTalkAreaDown)
    val cornerPx = with(LocalDensity.current) { mm(SettingsHold.CORNER_MM).toPx() }
    // The ring shows real hold time, so it follows the frame clock, not a tween; this loop runs only while a corner
    // is held, never at idle.
    LaunchedEffect(holdAt) {
        ring = null
        if (holdAt == null) return@LaunchedEffect
        val t0 = withFrameMillis { it }
        while (true) withFrameMillis { ring = SettingsHold.ring(it - t0) }
    }
    CompositionLocalProvider(LocalAnimationsOn provides rememberAnimationsOn()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(DockBlack)
                .then(
                    if (onSettingsHold == null) Modifier else Modifier
                        .semantics { customActions = listOf(CustomAccessibilityAction(OPEN_SETTINGS) { held?.invoke(); true }) }
                        .settingsHold(cornerPx, onStart = { ring = null; holdAt = it }, onEnd = { holdAt = null; ring = null }, onHeld = { held?.invoke() }),
                )
                // Each press-down, seen first and never consumed: the tap that follows is judged by when it began.
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); down() } }
                // The one tap entry point. No long click: a slow press anywhere is a tap on release. No ripple, and
                // no buzz against the nightstand when the parent rests a hand on the screen.
                .combinedClickable(
                    interactionSource = src,
                    indication = null,
                    hapticFeedbackEnabled = false,
                    onClick = onTalkAreaTap,
                ),
        ) {
            Box(Modifier.padding(start = mm(SIDE_MM), end = mm(SIDE_MM), top = mm(DockDimens.MARGIN_TOP_MM), bottom = mm(BOTTOM_MM))) {
                BedsideDock(
                    view, now, zone, palette, night, receipt, demoAc, DemoMode.resultLabel(state), notice,
                    demoUnplugged = demoUnplugged, pressed = if (pressed) pressTarget(state) else Press.NONE, firstTime = firstTime,
                    onRetry = onRetry,
                    onPick = onPick,
                    onBedtime = onBedtimeTap,
                    onSayAgain = onSayAgain,
                    onChanged = onChanged,
                )
            }
            // The fill is read only where the ring is drawn, so each frame of a hold redraws the ring, not the dock.
            HoldRing(holdAt, { ring }, palette.muted)
        }
    }
}

/**
 * The settings hold's ring around the held corner, from 12 o'clock, in the muted colour (dim red at night): never
 * green, a tick or a word. Kept whole on the screen, so a press right at the edge still shows all of it.
 */
@Composable
private fun HoldRing(at: Offset?, fill: () -> Float?, color: Color) {
    val radius = mm(SettingsHold.RING_RADIUS_MM)
    val stroke = mm(SettingsHold.RING_STROKE_MM)
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
        val f = fill()
        if (at == null || f == null) return@Canvas
        val w = stroke.toPx()
        val r = radius.toPx()
        val edge = r + w
        val c = Offset(at.x.coerceIn(edge, maxOf(edge, size.width - edge)), at.y.coerceIn(edge, maxOf(edge, size.height - edge)))
        drawArc(color, -90f, 360f * f, useCenter = false, topLeft = c - Offset(r, r), size = Size(2 * r, 2 * r), style = Stroke(w, cap = StrokeCap.Round))
    }
}

private const val OPEN_SETTINGS = "Open settings"

/**
 * What has appeared in the state on screen. Kept outside the composition, so it outlasts the overlay replacing the
 * dock; only the main thread touches it.
 */
private val appearances = Appearances()

private const val SIDE_MM = 7f
private const val BOTTOM_MM = 8f
