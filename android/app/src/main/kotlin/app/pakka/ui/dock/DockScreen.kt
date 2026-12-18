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
            // Portrait (the phone upright): the rail goes above the number, which is sized to the width.
            val portrait = heightMm > widthMm
            val narrow = widthMm < DockDimens.NARROW_BELOW_MM
            val digitMm = when {
                portrait -> DockDimens.portraitDigitMm(widthMm, (view.centre as? Centre.Digits)?.value?.toString()?.length ?: 2)
                narrow -> DockDimens.DIGIT_NARROW_MM
                else -> DockDimens.DIGIT_MM
            }
            val shownReceipt = receipt?.takeIf { view.receipt }
            if (demoAc == null) {
                DockBody(view, shownReceipt, narrow, portrait, digitMm, p)
            } else {
                // Demo mode (D-19): the banner and the virtual AC's display in their own band above the dock,
                // so they never cover the number; the digits shrink only if the band leaves too little height.
                Column(Modifier.fillMaxSize()) {
                    DemoStrip(demoAc, DemoMode.resultLabel(state), Modifier.align(Alignment.CenterHorizontally), night, portrait)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        DockBody(view, shownReceipt, narrow, portrait, DemoLayout.digitMm(digitMm, heightMm, demo = true), p)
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
private fun DockBody(view: DockView, receipt: ReceiptView?, narrow: Boolean, portrait: Boolean, digitMm: Float, p: DockPalette) {
    if (portrait) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(mm(DockDimens.GUTTER_MM))) {
            LeftRail(view.rail, view.state, p.glyph, p.fault, Modifier.fillMaxWidth())
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { CentreView(view.centre, digitMm) }
            if (receipt != null) ReceiptRail(receipt, p.receipt)
        }
    } else if (narrow) {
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

/** The centre view, shrunk to its box: upright, the box is narrower and shorter than any of these at full size. */
@Composable
private fun CentreView(c: Centre, digitMm: Float) = BoxWithConstraints(contentAlignment = Alignment.Center) {
    val p = LocalDockPalette.current
    val oneMm = mm(1f)
    val wMm = if (constraints.hasBoundedWidth) maxWidth / oneMm else Float.MAX_VALUE
    val hMm = if (constraints.hasBoundedHeight) maxHeight / oneMm else Float.MAX_VALUE
    when (c) {
        is Centre.Digits -> SegmentDigits(c.value, DockDimens.fitDigitMm(digitMm, wMm, hMm, c.value.toString().length), if (c.idle) p.idle else p.digit)
        is Centre.ListenBar -> ListenBar(c.segments, p.digit, scale = DockDimens.fitScale(wMm, DockDimens.LISTEN_BAR_MM))
        is Centre.Pips -> BigPips(c.level, p.digit, scale = DockDimens.fitScale(wMm, DockDimens.PIPS_MM))
        Centre.Cross -> BigCross(p.fault, sizeMm = minOf(DockDimens.CROSS_MM, wMm, hMm))
        is Centre.Qr -> QrCode(c.text, minOf(digitMm, wMm, hMm))
        Centre.Empty -> Unit
    }
}
