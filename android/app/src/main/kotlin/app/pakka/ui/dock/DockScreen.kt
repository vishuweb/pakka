package app.pakka.ui.dock

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import app.pakka.core.model.AcState
import app.pakka.demo.DemoMode
import app.pakka.ui.theme.DockBlack
import app.pakka.ui.theme.DockDimens
import app.pakka.ui.theme.bedsidePalette
import app.pakka.ui.theme.mm
import kotlinx.coroutines.delay
import java.time.ZoneId

/**
 * The dock, in design A, the bedside clock (D-31; [BedsideDock]). The whole screen is the talk area (FR-IN-5): a tap
 * anywhere calls [onTalkAreaTap], with no ripple. In demo mode [demoAc] is the virtual AC's state, shown in a small
 * pill at the top. [nowMs] is for the states gallery and previews; otherwise the clock follows the phone's time.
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
    Box(
        Modifier
            .fillMaxSize()
            .background(DockBlack)
            .combinedClickable(remember { MutableInteractionSource() }, indication = null, onLongClick = onTalkAreaLongPress, onClick = onTalkAreaTap)
            .padding(start = mm(SIDE_MM), end = mm(SIDE_MM), top = mm(DockDimens.MARGIN_TOP_MM), bottom = mm(BOTTOM_MM)),
    ) {
        BedsideDock(view, now, zone, bedsidePalette(night), receipt, demoAc, DemoMode.resultLabel(state), notice)
    }
}

private const val SIDE_MM = 7f
private const val BOTTOM_MM = 8f
