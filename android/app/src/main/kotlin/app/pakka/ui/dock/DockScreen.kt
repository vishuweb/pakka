package app.pakka.ui.dock

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import app.pakka.core.model.AcState
import app.pakka.demo.DemoMode
import app.pakka.ui.demo.DemoStrip
import app.pakka.ui.theme.DockBlack
import app.pakka.ui.theme.DockDimens
import app.pakka.ui.theme.DockTheme
import app.pakka.ui.theme.LocalDockPalette
import app.pakka.ui.theme.mm
import java.time.ZoneId

/**
 * The dock (UI-UX §4.1): left rail, the big centre, the receipt rail on the right. The whole
 * screen is the talk area (FR-IN-5): a tap anywhere calls [onTalkAreaTap], with no ripple.
 * In demo mode [demoAc] is the virtual AC's state, shown with the banner.
 */
@Composable
fun DockScreen(
    state: DockUiState,
    night: Boolean,
    receipt: ReceiptView?,
    onTalkAreaTap: () -> Unit,
    zone: ZoneId = ZoneId.systemDefault(),
    demoAc: AcState? = null,
) {
    val view = render(state, night, zone)
    DockTheme(night) {
        val p = LocalDockPalette.current
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(DockBlack)
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onTalkAreaTap)
                .padding(start = mm(DockDimens.MARGIN_MM), end = mm(DockDimens.MARGIN_MM), top = mm(DockDimens.MARGIN_TOP_MM), bottom = mm(DockDimens.MARGIN_MM)),
        ) {
            val ydpi = LocalContext.current.resources.displayMetrics.ydpi
            val widthMm = with(LocalDensity.current) { maxWidth.toPx() } / ydpi * 25.4f
            val narrow = widthMm < DockDimens.NARROW_BELOW_MM
            val digitMm = if (narrow) DockDimens.DIGIT_NARROW_MM else DockDimens.DIGIT_MM
            val showReceipt = view.receipt && receipt != null
            if (narrow) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    Row(Modifier.weight(1f)) {
                        LeftRail(view.rail, view.state, p.glyph, p.fault, Modifier.width(mm(DockDimens.LEFT_RAIL_MM)))
                        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { CentreView(view.centre, digitMm) }
                    }
                    if (showReceipt) ReceiptRail(receipt, p.receipt)
                }
            } else {
                Row(Modifier.fillMaxSize()) {
                    LeftRail(view.rail, view.state, p.glyph, p.fault, Modifier.width(mm(DockDimens.LEFT_RAIL_MM)))
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { CentreView(view.centre, digitMm) }
                    Box(Modifier.width(mm(DockDimens.RIGHT_RAIL_MM)).fillMaxHeight()) {
                        if (showReceipt) ReceiptRail(receipt, p.receipt)
                    }
                }
            }
            // Demo mode (D-19): the banner and the virtual AC's display at the top of the dock.
            if (demoAc != null) DemoStrip(demoAc, DemoMode.resultLabel(state), Modifier.align(Alignment.TopCenter))
        }
    }
}

@Composable
private fun CentreView(c: Centre, digitMm: Float) {
    val p = LocalDockPalette.current
    when (c) {
        is Centre.Digits -> SegmentDigits(c.value, digitMm, if (c.idle) p.idle else p.digit)
        is Centre.ListenBar -> ListenBar(c.segments, p.digit)
        is Centre.Pips -> BigPips(c.level, p.digit)
        Centre.Cross -> BigCross(p.fault)
        is Centre.Qr -> QrCode(c.text, digitMm)
        Centre.Empty -> Unit
    }
}
