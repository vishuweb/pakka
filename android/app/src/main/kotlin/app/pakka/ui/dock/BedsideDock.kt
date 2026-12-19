package app.pakka.ui.dock

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Constraints
import app.pakka.core.model.AcState
import app.pakka.demo.DemoMode
import app.pakka.ui.dock.BedsideSizes.CAPTION_MM
import app.pakka.ui.dock.BedsideSizes.CHIP_GAP_MM
import app.pakka.ui.dock.BedsideSizes.CHIP_ICON_MM
import app.pakka.ui.dock.BedsideSizes.CHIP_PAD_X_MM
import app.pakka.ui.dock.BedsideSizes.CHIP_PAD_Y_MM
import app.pakka.ui.dock.BedsideSizes.CHIP_TEXT_MM
import app.pakka.ui.dock.BedsideSizes.GAP_MM
import app.pakka.ui.dock.BedsideSizes.SMALL_CLOCK_MM
import app.pakka.ui.dock.BedsideSizes.WEEKDAY_MM
import app.pakka.ui.theme.BedsidePalette
import app.pakka.ui.theme.Mukta
import app.pakka.ui.theme.mm
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Dock design A, the bedside clock (D-31), drawn from a [BedsideView]. Every size is in physical millimetres and
 * ignores the phone's font-size setting (the dock is read from the bed, not held), and comes from [BedsideSizes]
 * using the space actually left. Upright, the clock sits above the button; on its side, the clock is on the left
 * and the button or the device being set on the right.
 */
@Composable
fun BedsideDock(
    view: BedsideView,
    nowMs: Long,
    zone: ZoneId,
    p: BedsidePalette,
    receipt: ReceiptView?,
    demoAc: AcState?,
    demoLabel: String?,
    notice: String?,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val portrait = maxHeight >= maxWidth
    // The idle clock, and the setup screen that can stand in for it all day, move a little every minute, so nothing
    // burns into an OLED panel left on all day.
    val (sx, sy) = if (view.burnIn) burnInStep(nowMs / 60_000) else 0 to 0
    Column(Modifier.fillMaxSize().offset(mm(BURN_IN_STEP_MM) * sx, mm(BURN_IN_STEP_MM) * sy), horizontalAlignment = Alignment.CenterHorizontally) {
        if (demoAc != null) DemoPill(demoAc, demoLabel, p, inline = !portrait)
        if (notice != null) Words(notice, 4f, p.muted)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val oneMm = mm(1f)
            val wMm = maxWidth / oneMm
            val hMm = maxHeight / oneMm
            when {
                view.clock == ClockSize.NONE -> Unit
                portrait -> Portrait(view, nowMs, zone, p, wMm, hMm)
                else -> Landscape(view, nowMs, zone, p, wMm, hMm)
            }
        }
        if (view.receipt && receipt != null) ReceiptFooter(receipt, p.muted)
    }
}

@Composable
private fun Portrait(v: BedsideView, nowMs: Long, zone: ZoneId, p: BedsidePalette, wMm: Float, hMm: Float) =
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (v.clock == ClockSize.LARGE) {
            val mic = v.hero as? Hero.Mic
            val disc = mic?.let { BedsideSizes.discMm(it.state, wMm, hMm) }
            Spacer(Modifier.weight(1f))
            ClockBlock(v, nowMs, zone, p, BedsideSizes.idleClockMm(v, wMm, hMm, BedsideSizes.CLOCK_MAX_PORTRAIT_MM, disc), wMm)
            Spacer(Modifier.weight(1f))
            if (mic != null && disc != null) {
                MicDisc(mic.state, p, disc)
                Caption(v, p)
                Spacer(Modifier.weight(0.5f))
            }
        } else {
            Clock(nowMs, zone, SMALL_CLOCK_MM, p.muted)
            Spacer(Modifier.height(mm(2f)))
            // The centre, its chips, "Haan" and its line stay together in the middle of what is left.
            Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                HeroBox(v, p, Modifier.weight(1f, fill = false).fillMaxWidth())
                v.words?.let { LiveWords(it, p, wMm) }
                ChipsBelow(v, p)
                YesAndCaption(v, p)
            }
        }
    }

@Composable
private fun Landscape(v: BedsideView, nowMs: Long, zone: ZoneId, p: BedsidePalette, wMm: Float, hMm: Float) {
    val centred = Modifier.fillMaxHeight()
    if (v.clock == ClockSize.LARGE && v.hero == Hero.None) {
        // Night idle: the clock alone, centred across the whole width.
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            ClockBlock(v, nowMs, zone, p, BedsideSizes.idleClockMm(v, wMm, hMm, BedsideSizes.CLOCK_MAX_LANDSCAPE_MM, null), wMm)
        }
        return
    }
    val colW = wMm / 2
    // On its side "Haan" and its line run along the bottom, so the value keeps the right half's full height.
    val rowH = hMm - if (v.yes) BOTTOM_GAP_MM + BedsideSizes.YES_PILL_MM else 0f
    val wordsLeft = !v.yes && v.clock == ClockSize.SMALL && v.hero !is Hero.Mic
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(centred.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                if (v.clock == ClockSize.LARGE) {
                    ClockBlock(v, nowMs, zone, p, BedsideSizes.idleClockMm(v, colW, hMm, BedsideSizes.CLOCK_MAX_LANDSCAPE_MM, null), colW)
                } else {
                    // The small clock only where it fits above the plan's chips.
                    val chipsMm = BedsideSizes.chipsHeightMm(v.chips, colW)
                    val clock = v.chips.isEmpty() || LAND_CLOCK_MM + GAP_MM + chipsMm <= rowH
                    if (clock) Clock(nowMs, zone, LAND_CLOCK_MM, p.muted)
                    if (v.chips.isNotEmpty()) {
                        if (clock) Spacer(Modifier.height(mm(GAP_MM)))
                        Chips(v.chips, p)
                    }
                    // A result's words go under the small clock, so the device and its value keep the right half.
                    if (wordsLeft) Caption(v, p)
                }
            }
            Column(centred.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                val mic = v.hero as? Hero.Mic
                if (v.clock == ClockSize.LARGE && mic != null) {
                    val disc = BedsideSizes.discMm(mic.state, colW, hMm - 3f - BedsideSizes.captionHeightMm())
                    MicDisc(mic.state, p, disc)
                    Caption(v, p)
                } else {
                    HeroBox(v, p, Modifier.weight(1f, fill = false).fillMaxWidth())
                    val words = v.words
                    if (words != null) LiveWords(words, p, colW) else if (!v.yes && !wordsLeft) Caption(v, p)
                }
            }
        }
        if (v.yes) {
            Spacer(Modifier.height(mm(BOTTOM_GAP_MM)))
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(mm(GAP_MM), Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(mm(2f)),
            ) {
                YesPill(p, Modifier.align(Alignment.CenterVertically))
                v.caption?.let { Box(Modifier.align(Alignment.CenterVertically)) { Words(it, CAPTION_MM, toneColor(v.tone, p)) } }
            }
        }
    }
}

/** The small clock on its side, and the gap above the bottom row of "Haan" and its line. */
private const val LAND_CLOCK_MM = 9f
private const val BOTTOM_GAP_MM = 3f

/** The large clock, the weekday and date, then the idle chips. */
@Composable
private fun ClockBlock(v: BedsideView, nowMs: Long, zone: ZoneId, p: BedsidePalette, clockMm: Float, wMm: Float) {
    Clock(nowMs, zone, clockMm, p.text)
    if (v.weekday) Words(dateText(nowMs, zone), WEEKDAY_MM, p.muted)
    if (v.chips.isNotEmpty()) {
        Spacer(Modifier.height(mm(GAP_MM)))
        Chips(v.chips, p, Modifier.width(mm(wMm)))
    }
}

@Composable
private fun Clock(nowMs: Long, zone: ZoneId, sizeMm: Float, color: Color) = BigText(clockText(nowMs, zone), sizeMm, color, FontWeight.Medium)

/** The device, the button or the setup code, sized to the box left over by the clock, chips, pill and words. */
@Composable
private fun HeroBox(v: BedsideView, p: BedsidePalette, modifier: Modifier) =
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val oneMm = mm(1f)
        val wMm = maxWidth / oneMm
        val hMm = maxHeight / oneMm
        when (val h = v.hero) {
            is Hero.Mic -> MicDisc(h.state, p, BedsideSizes.discMm(h.state, wMm, hMm))
            is Hero.Value -> ValueBlock(h, toneColor(v.tone, p), p, wMm, hMm)
            is Hero.Qr -> QrCode(h.text, minOf(wMm * 0.7f, 50f, hMm))
            Hero.None -> Unit
        }
    }

@Composable
private fun ChipsBelow(v: BedsideView, p: BedsidePalette) {
    if (v.chips.isEmpty()) return
    Spacer(Modifier.height(mm(3f)))
    Chips(v.chips, p)
}

@Composable
private fun YesAndCaption(v: BedsideView, p: BedsidePalette) {
    if (v.yes) {
        Spacer(Modifier.height(mm(GAP_MM)))
        YesPill(p)
    }
    Caption(v, p)
}

/** The one line under the centre. Idle words are quiet; every other line is in its tone's colour (UI-UX §6, D-32). */
@Composable
private fun Caption(v: BedsideView, p: BedsidePalette) {
    val text = v.caption ?: return
    Spacer(Modifier.height(mm(3f)))
    val color = if (v.clock == ClockSize.LARGE) p.muted else toneColor(v.tone, p)
    Words(text, if (v.tone == Tone.SUCCESS) 9f else CAPTION_MM, color)
}

/**
 * D3: the parent's own words as the recogniser hears them, in Latin script, on one line under the button. Plain text
 * semantics and no live region: TalkBack reading them aloud would be heard by the open mic. Not a result, so the
 * text colour (dim red at night).
 */
@Composable
private fun LiveWords(text: String, p: BedsidePalette, wMm: Float) {
    val (line, sizeMm) = BedsideSizes.liveLine(text, wMm)
    Spacer(Modifier.height(mm(3f)))
    BasicText(line, style = mmText(sizeMm, p.text, FontWeight.SemiBold).copy(textAlign = TextAlign.Center), maxLines = 1, softWrap = false)
}

private fun toneColor(t: Tone, p: BedsidePalette) = when (t) {
    Tone.RESULT -> p.result
    Tone.SUCCESS -> p.success
    Tone.FAULT -> p.fault
    Tone.NORMAL -> p.text
}

/**
 * The round button: amber with a microphone while waiting; while listening a ring pulses round it; once the mic has
 * closed the button dims and an arc turns while the request is worked out. Its words are the caption under it.
 */
@Composable
private fun MicDisc(state: MicState, p: BedsidePalette, sizeMm: Float) {
    val d = mm(sizeMm)
    Box(Modifier.size(d).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        if (state != MicState.WAITING) MicRing(state, p, Modifier.size(d))
        val inner = if (state == MicState.WAITING) d else d * 0.78f
        val fill = if (state == MicState.THINKING) p.accent.copy(alpha = 0.4f) else p.accent
        Box(Modifier.size(inner).background(fill, CircleShape), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(inner * 0.46f)) { drawState(StateGlyph.MIC, p.onAccent) }
        }
    }
}

/** The ring round the button: it pulses while listening and an arc turns while thinking. Nothing moves at idle (§3.5). */
@Composable
private fun MicRing(state: MicState, p: BedsidePalette, modifier: Modifier) {
    val spin = rememberInfiniteTransition(label = "mic")
    if (state == MicState.LISTENING) {
        val pulse by spin.animateFloat(0.55f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "pulse")
        Canvas(modifier) { ring { w, at, arc -> drawArc(p.accent.copy(alpha = pulse), 0f, 360f, false, at, arc, style = Stroke(w)) } }
    } else {
        val turn by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(1_400, easing = LinearEasing)), label = "turn")
        Canvas(modifier) {
            ring { w, at, arc ->
                drawArc(p.line, 0f, 360f, false, at, arc, style = Stroke(w))
                drawArc(p.accent, turn, 90f, false, at, arc, style = Stroke(w, cap = StrokeCap.Round))
            }
        }
    }
}

private inline fun DrawScope.ring(draw: DrawScope.(stroke: Float, at: Offset, arc: Size) -> Unit) {
    val w = size.minDimension * 0.06f
    draw(w, Offset(w / 2, w / 2), Size(size.width - w, size.height - w))
}

/** The device with its result glyph, then its value ("26°", a fan speed, "band" or a label), sized to the box. */
@Composable
private fun ValueBlock(h: Hero.Value, tone: Color, p: BedsidePalette, wMm: Float, hMm: Float) {
    val text = BedsideSizes.valueText(h)
    val glyphMm = BedsideSizes.glyphMm(text, wMm, hMm)
    Column(Modifier.clearAndSetSemantics { contentDescription = describe(h, text) }, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(mm(glyphMm * 0.3f))) {
            val glyph = mm(glyphMm)
            Canvas(Modifier.size(glyph)) {
                drawDevice(h.device, p.text)
                if (h.off) drawOffBar(p.text)
            }
            h.mark?.let { m -> Canvas(Modifier.size(glyph)) { drawState(m, if (m == StateGlyph.CROSS) p.fault else tone) } }
        }
        if (text != null) {
            Spacer(Modifier.height(mm(2f)))
            BigText(text, BedsideSizes.valueTextMm(text, wMm, hMm, glyphMm), tone, FontWeight.SemiBold)
        }
    }
}

/** What a screen reader says for the centre: the device and its value, no glyph names (the caption says the rest). */
private fun describe(h: Hero.Value, text: String?): String =
    BedsideCopy.deviceName(h.device) + (text?.let { " " + it.replace("°", " degree") } ?: "")

@Composable
private fun YesPill(p: BedsidePalette, modifier: Modifier = Modifier) {
    Row(
        modifier
            .background(p.yes, RoundedCornerShape(percent = 50))
            .padding(horizontal = mm(7f), vertical = mm(BedsideSizes.YES_PAD_Y_MM))
            .clearAndSetSemantics { contentDescription = BedsideCopy.YES },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(mm(2f)),
    ) {
        // The press ring (a press means yes), not a tick: a tick is for a display reading only.
        Canvas(Modifier.size(mm(6f))) { drawState(StateGlyph.BUTTON_RING, p.onYes) }
        BasicText(BedsideCopy.YES, style = mmText(BedsideSizes.YES_TEXT_MM, p.onYes, FontWeight.SemiBold))
    }
}

@Composable
private fun Chips(chips: List<Chip>, p: BedsidePalette, modifier: Modifier = Modifier) {
    if (chips.isEmpty()) return
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(mm(CHIP_GAP_MM), Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(mm(CHIP_GAP_MM)),
    ) {
        for (c in chips) ChipView(c, p)
    }
}

@Composable
private fun ChipView(c: Chip, p: BedsidePalette) {
    val label = when (c.icon) {
        ChipIcon.AC -> "AC " + c.text.replace("°", " degree")
        ChipIcon.TV -> "TV ${c.text}"
        ChipIcon.FAN -> "Pankha ${c.text}"
        ChipIcon.MOON, ChipIcon.CLOCK -> c.text
    }.trim()
    Row(
        Modifier
            .border(mm(0.3f), p.line, RoundedCornerShape(percent = 50))
            .padding(horizontal = mm(CHIP_PAD_X_MM), vertical = mm(CHIP_PAD_Y_MM))
            .clearAndSetSemantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(mm(1.5f)),
    ) {
        Canvas(Modifier.size(mm(CHIP_ICON_MM))) {
            when (c.icon) {
                ChipIcon.AC -> drawDevice(if (c.off) DeviceGlyph.AC_OFF else DeviceGlyph.AC, p.accent)
                ChipIcon.TV -> {
                    drawDevice(DeviceGlyph.TV, p.accent)
                    if (c.off) drawOffBar(p.accent)
                }
                ChipIcon.FAN -> {
                    drawDevice(DeviceGlyph.FAN, p.accent)
                    if (c.off) drawOffBar(p.accent)
                }
                ChipIcon.MOON -> drawMoon(p.accent)
                ChipIcon.CLOCK -> drawClock(c.hour, p.accent)
            }
        }
        if (c.text.isNotEmpty()) BasicText(c.text, style = mmText(CHIP_TEXT_MM, p.text), maxLines = 1, softWrap = false)
    }
}

/**
 * What one action used, as one quiet line at the bottom: mic seconds, frames read then deleted, network sends. About
 * 10 s after the result it fades out (D12, UI-UX §3.5 "reveal") but keeps its room, so the value above never moves.
 */
@Composable
private fun ReceiptFooter(r: ReceiptView, color: Color) {
    val icon = mm(4.2f)
    val style = mmText(4.2f, color)
    val alpha by animateFloatAsState(if (r.shown) 1f else 0f, tween(180), label = "receipt")
    Row(
        Modifier.padding(top = mm(2f)).alpha(alpha).clearAndSetSemantics { if (r.shown) contentDescription = r.label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(mm(1.5f)),
    ) {
        Canvas(Modifier.size(icon)) { micIcon(color) }
        BasicText("${r.micSeconds} s", style = style)
        Spacer(Modifier.width(mm(2f)))
        Canvas(Modifier.size(icon)) { cameraIcon(color) }
        BasicText("${r.frames}", style = style)
        Canvas(Modifier.size(icon)) { binIcon(color) }
        Spacer(Modifier.width(mm(2f)))
        Canvas(Modifier.size(icon)) { sendIcon(color, crossed = r.networkSends == 0) }
        if (r.networkSends > 0) BasicText("${r.networkSends}", style = style)
    }
}

/** Demo mode (D-19): one small pill, never hidden, with the virtual AC's own display, so nothing passes as real. */
@Composable
private fun DemoPill(ac: AcState, resultLabel: String?, p: BedsidePalette, inline: Boolean) {
    val label = "${DemoMode.DEMO}, ${DemoMode.VIRTUAL_AC} " + (if (ac.power) "${ac.tempC} degree" else BedsideCopy.OFF) +
        (resultLabel?.let { ", $it" } ?: "")
    Column(Modifier.padding(bottom = mm(2f)).clearAndSetSemantics { contentDescription = label }, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier.border(mm(0.3f), p.line, RoundedCornerShape(percent = 50)).padding(horizontal = mm(3f), vertical = mm(1f)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(mm(2f)),
        ) {
            BasicText(DemoMode.DEMO, style = mmText(4f, p.accent, FontWeight.SemiBold))
            BasicText(DemoMode.VIRTUAL_AC, style = mmText(4f, p.muted))
            if (ac.power) SegmentDigits(ac.tempC, 4f, p.demoDigits) else BasicText(BedsideCopy.OFF, style = mmText(4f, p.muted))
            // On its side the label joins the pill's one line, so the result keeps its height.
            if (inline && resultLabel != null) BasicText(resultLabel, style = mmText(4f, p.muted))
        }
        if (!inline && resultLabel != null) Words(resultLabel, 3.6f, p.muted)
    }
}

@Composable
private fun Words(t: String, sizeMm: Float, color: Color) =
    BasicText(t, style = mmText(sizeMm, color).copy(textAlign = TextAlign.Center))

@Composable
private fun mmText(sizeMm: Float, color: Color, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Mukta, fontWeight = weight, color = color, fontSize = mmSp(sizeMm))

/**
 * The clock and the value in a box exactly 1 em tall, from 0.74 em above the baseline to 0.26 em below: every Mukta glyph
 * they show fits (the tallest reaches 0.712 em, the lowest -0.257 em). Mukta's own line is 1.66 em (hhea 1130/-532), and
 * `lineHeight = 1.em` does not shrink one line in Compose 1.13: the default LineHeightStyle.Mode.Fixed adds the trimmed
 * ascent and descent back as padding with Trim.None, and keeps the font's metrics with Trim.Both. So the box is cut in
 * layout: the text is measured at its full height and placed 0.39 em up, and its empty top and bottom fall outside.
 */
@Composable
private fun BigText(t: String, sizeMm: Float, color: Color, weight: FontWeight) {
    val em = with(LocalDensity.current) { mm(sizeMm).toPx() }
    BasicText(
        t,
        Modifier.layout { m, c ->
            val p = m.measure(c.copy(minHeight = 0, maxHeight = Constraints.Infinity))
            layout(p.width, em.roundToInt().coerceIn(c.minHeight, c.maxHeight)) { p.place(0, -(BIG_TOP_TRIM_EM * em).roundToInt()) }
        },
        style = mmText(sizeMm, color, weight).copy(textAlign = TextAlign.Center),
        maxLines = 1,
        softWrap = false,
    )
}

/** Mukta's ascent (1.130 em) less the 0.74 em kept above the baseline. */
private const val BIG_TOP_TRIM_EM = 1.130f - 0.74f

/** A font size of [sizeMm] physical millimetres, whatever the phone's font scale (the dock is read from the bed). */
@Composable
private fun mmSp(sizeMm: Float): TextUnit = with(LocalDensity.current) { mm(sizeMm).toSp() }
