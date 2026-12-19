package app.pakka.ui.dock

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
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
 * anywhere calls [onTalkAreaTap], with no ripple and no vibration. In demo mode [demoAc] is the virtual AC's state,
 * shown in a small pill at the top, which says "unplugged" instead when [demoUnplugged]. [nowMs] is for the states gallery and previews; otherwise the clock follows the
 * phone's time.
 */
@Composable
fun DockScreen(
    state: DockUiState,
    night: Boolean,
    receipt: ReceiptView?,
    onTalkAreaTap: () -> Unit,
    onTalkAreaLongPress: (() -> Unit)? = null,
    zone: ZoneId = ZoneId.systemDefault(),
    demoAc: AcState? = null,
    notice: String? = null,
    nowMs: Long? = null,
    demoUnplugged: Boolean = false,
) {
    val view = bedside(state, night, zone)
    // The clock ticks on the minute; the gallery and previews pass a fixed [nowMs].
    val live by produceState(System.currentTimeMillis()) {
        while (true) {
            val t = System.currentTimeMillis()
            value = t
            delay(60_000 - t % 60_000 + 50)
        }
    }
    val now = nowMs ?: live
    // Pressed state for the press dip (P1-08): it shows only on what the current state takes a tap on.
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    // Asked as each glyph, tint or chip is composed: is this its first appearance in this very state? If not, it is
    // the same screen built again (turned on its side, or back from the overlay), not news, and appears finished.
    val firstTime: (Any) -> Boolean = { appearances.first(state, it) }
    CompositionLocalProvider(LocalAnimationsOn provides rememberAnimationsOn()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(DockBlack)
                // No ripple, and no long-press buzz against the nightstand when the parent rests a hand on the screen.
                .combinedClickable(
                    interactionSource = src,
                    indication = null,
                    onLongClick = onTalkAreaLongPress,
                    hapticFeedbackEnabled = false,
                    onClick = onTalkAreaTap,
                )
                .padding(start = mm(SIDE_MM), end = mm(SIDE_MM), top = mm(DockDimens.MARGIN_TOP_MM), bottom = mm(BOTTOM_MM)),
        ) {
            BedsideDock(
                view, now, zone, bedsidePalette(night), night, receipt, demoAc, DemoMode.resultLabel(state), notice,
                demoUnplugged = demoUnplugged, pressed = if (pressed) pressTarget(state) else Press.NONE, firstTime = firstTime,
            )
        }
    }
}

/**
 * What has appeared in the state on screen. Kept outside the composition, so it outlasts the overlay replacing the
 * dock; only the main thread touches it.
 */
private val appearances = Appearances()

private const val SIDE_MM = 7f
private const val BOTTOM_MM = 8f
