package app.pakka.ui.dock

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import app.pakka.core.model.AcState
import app.pakka.demo.DemoMode
import app.pakka.ui.demo.DemoLayout
import app.pakka.ui.demo.DemoStrip
import app.pakka.ui.theme.DockBlack
import app.pakka.ui.theme.DockDimens
import app.pakka.ui.theme.DockPalette
import app.pakka.ui.theme.DockTheme
import app.pakka.ui.theme.LocalDockPalette
import app.pakka.ui.theme.mm
import java.time.ZoneId

/**
 * The dock (UI-UX §4.1): left rail, the big centre, the receipt rail on the right. The whole
 * screen is the talk area (FR-IN-5): a tap anywhere calls [onTalkAreaTap], with no ripple.
 * In demo mode [demoAc] is the virtual AC's state, shown with the banner in a band above the dock.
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
) {
    val view = render(state, night, zone)
    DockTheme(night) {
        val p = LocalDockPalette.current
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(DockBlack)
                .combinedClickable(remember { MutableInteractionSource() }, indication = null, onLongClick = onTalkAreaLongPress, onClick = onTalkAreaTap)
                .padding(start = mm(DockDimens.MARGIN_MM), end = mm(DockDimens.MARGIN_MM), top = mm(DockDimens.MARGIN_TOP_MM), bottom = mm(DockDimens.MARGIN_MM)),
        ) {
            val ydpi = LocalContext.current.resources.displayMetrics.ydpi
            val widthMm = with(LocalDensity.current) { maxWidth.toPx() } / ydpi * 25.4f
            val heightMm = with(LocalDensity.current) { maxHeight.toPx() } / ydpi * 25.4f
            val narrow = widthMm < DockDimens.NARROW_BELOW_MM
            val digitMm = if (narrow) DockDimens.DIGIT_NARROW_MM else DockDimens.DIGIT_MM
            val shownReceipt = receipt?.takeIf { view.receipt }
            if (demoAc == null) {
                DockBody(view, shownReceipt, narrow, digitMm, p)
            } else {
                // Demo mode (D-19): the banner and the virtual AC's display in their own band above the dock,
                // so they never cover the number; the digits shrink only if the band leaves too little height.
                Column(Modifier.fillMaxSize()) {
                    DemoStrip(demoAc, DemoMode.resultLabel(state), Modifier.align(Alignment.CenterHorizontally), night)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        DockBody(view, shownReceipt, narrow, DemoLayout.digitMm(digitMm, heightMm, demo = true), p)
                    }
                }
            }
            // A typed command (A12 Step 4b) is labelled as typed, never passed off as speech; the eval build's
            // test-set capture (A18 Step 3) is shown while it is on, so everyone in the room can see it.
            if (notice != null) {
                BasicText(notice, Modifier.align(Alignment.TopCenter), style = TextStyle(color = p.receipt, fontSize = 14.sp))
            }
        }
    }
}

@Composable
private fun DockBody(view: DockView, receipt: ReceiptView?, narrow: Boolean, digitMm: Float, p: DockPalette) {
    if (narrow) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.weight(1f)) {
                LeftRail(view.rail, view.state, p.glyph, p.fault, Modifier.width(mm(DockDimens.LEFT_RAIL_MM)))
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { CentreView(view.centre, digitMm) }
            }
            if (receipt != null) ReceiptRail(receipt, p.receipt)
        }
    } else {
        Row(Modifier.fillMaxSize()) {
            LeftRail(view.rail, view.state, p.glyph, p.fault, Modifier.width(mm(DockDimens.LEFT_RAIL_MM)))
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { CentreView(view.centre, digitMm) }
            Box(Modifier.width(mm(DockDimens.RIGHT_RAIL_MM)).fillMaxHeight()) {
                if (receipt != null) ReceiptRail(receipt, p.receipt)
            }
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
