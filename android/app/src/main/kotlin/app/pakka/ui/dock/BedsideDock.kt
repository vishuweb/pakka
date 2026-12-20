package app.pakka.ui.dock

import androidx.compose.animation.Animatable as ColorAnimatable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import app.pakka.core.input.Pick
import app.pakka.core.model.AcState
import app.pakka.demo.DemoMode
import app.pakka.ui.dock.BedsideSizes.CAPTION_GAP_MM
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
import app.pakka.ui.theme.LocalAnimationsOn
import app.pakka.ui.theme.Mukta
import app.pakka.ui.theme.PakkaMotion
import app.pakka.ui.theme.mm
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Dock design A, the bedside clock (D-31), drawn from a [BedsideView]. Every size is in physical millimetres and
 * ignores the phone's font-size setting (the dock is read from the bed, not held), and comes from [BedsideSizes]
 * using the space actually left. Upright, the clock sits above the button; on its side, the clock is on the left
 * and the button or the device being set on the right.
 *
 * Motion (design/MOTION-PLAN.md, D-33) explains one change and then stops: [DockMotion] decides what moves, and every
 * animation starts from a state the runner has already shown. [night]: opacity only, except the press dip under the
 * finger. [pressed]: what the parent's finger is on right now. [firstTime]: asked as a glyph, a tint or a chip is
 * composed, whether this is its first appearance in the state on screen ([Appearances]). [onRetry]: the 'Phir se' pill
 * (D6), [onPick]: a picture after a second miss (D5), and [onBedtime]: the "Sone ka time" tile (D11), targets nested
 * in the talk area that take their own tap; null (the states gallery) leaves the tap to the talk area.
 */
@Composable
fun BedsideDock(
    view: BedsideView,
    nowMs: Long,
    zone: ZoneId,
    p: BedsidePalette,
    night: Boolean,
    receipt: ReceiptView?,
    demoAc: AcState?,
    demoLabel: String?,
    notice: String?,
    demoUnplugged: Boolean = false,
    pressed: Press = Press.NONE,
    firstTime: (Any) -> Boolean = { true },
    onRetry: (() -> Unit)? = null,
    onPick: ((Pick) -> Unit)? = null,
    onBedtime: (() -> Unit)? = null,
    onSayAgain: (() -> Unit)? = null,
    onChanged: (() -> Unit)? = null,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val taps = DockTaps(onRetry, onPick, onBedtime, onSayAgain, onChanged)
    val portrait = maxHeight >= maxWidth
    // The idle clock, and the setup screen that can stand in for it all day, move a little every minute, so nothing
    // burns into an OLED panel left on all day. The step glides over 1 s while the same screen stays up, and snaps
    // when it changes (P1-10); the offset is read at placement only, so nothing recomposes while it glides.
    val step = mm(BURN_IN_STEP_MM)
    val stepPx = with(LocalDensity.current) { step.roundToPx() }
    val (sx, sy) = if (view.burnIn) burnInStep(nowMs / 60_000) else 0 to 0
    val last = remember { Last(view) }
    val shift = animateIntOffsetAsState(
        IntOffset(stepPx * sx, stepPx * sy),
        if (shiftAnimates(last.value, view)) tween(PakkaMotion.SHIFT_MS, easing = PakkaMotion.Standard) else snap(),
        label = "burn-in",
    )
    SideEffect { last.value = view }
    val demo = demoAc != null
    // The plan's rows, here so the rows below know when they have gone: the receipt's row is kept only then, so the
    // value's box changes once as Sending arrives (P1-05, P1-08).
    val plan = rememberPlanRows(view)
    val bottomRows = keepsReceiptRow(view, plan.shown != null)
    val target = rememberUpdatedState(view)
    CompositionLocalProvider(LocalDemo provides demo, LocalFirstTime provides firstTime) {
        Column(Modifier.fillMaxSize().offset { shift.value }, horizontalAlignment = Alignment.CenterHorizontally) {
            // The demo label sits outside every animation: it is there in the same frame as the result, never faded. Upright
            // it is under the result's words (S7-4), so nothing under the pill changes and the small clock stays put.
            if (demoAc != null) DemoPill(demoAc, demoUnplugged, demoLabel, p, inline = !portrait)
            if (notice != null) Words(notice, 4f, p.muted)
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val oneMm = mm(1f)
                val wMm = maxWidth / oneMm
                val hMm = maxHeight / oneMm
                // P1-03: the idle clock and the active layout fade through each other. Idle by day and by night share a
                // key, so 22:00 never dips through black; every active state shares one, so the small clock stays put.
                // Leaving chup fades in from black; entering it is instant.
                AnimatedContent(
                    view,
                    Modifier.fillMaxSize(),
                    transitionSpec = {
                        when {
                            targetState.clock == ClockSize.NONE ->
                                (EnterTransition.None togetherWith ExitTransition.None).using(SizeTransform(clip = false) { _, _ -> snap() })
                            initialState.clock == ClockSize.NONE ->
                                (fadeIn(tween(300)) togetherWith ExitTransition.None).using(SizeTransform(clip = false) { _, _ -> snap() })
                            else -> PakkaMotion.through().leaving(leavesAtOnce(initialState, demo))
                        }
                    },
                    label = "clock",
                    contentKey = { clockKey(it) },
                ) { v ->
                    Box(Modifier.fillMaxSize().goneOnLeaving(this) { goneAtOnce(v, target.value, demo) }) {
                        when {
                            v.clock == ClockSize.NONE -> Unit
                            portrait -> Portrait(v, plan, nowMs, zone, p, night, pressed, wMm, hMm, taps, demoLabel)
                            else -> Landscape(v, plan, nowMs, zone, p, night, pressed, wMm, hMm, taps)
                        }
                    }
                }
            }
            if (bottomRows) ReceiptRow(view, receipt, p)
        }
    }
}

/**
 * The targets nested in the talk area, each taking its own tap so the talk area under it does not fire: the 'Phir se'
 * pill (D6), the pictures (D5) and the bedtime tile (D11). Null where there is none to take it (the states gallery), so
 * a tap there is the talk area's.
 */
private class DockTaps(
    val onRetry: (() -> Unit)?,
    val onPick: ((Pick) -> Unit)?,
    val onBedtime: (() -> Unit)?,
    val onSayAgain: (() -> Unit)? = null,
    val onChanged: (() -> Unit)? = null,
)

/** Demo mode is on: a result then leaves in the same frame as its "Simulated result" label ([leavesAtOnce]). */
private val LocalDemo = staticCompositionLocalOf { false }

/** Whether a glyph, a tint or a chip appears for the first time in the state on screen ([Appearances]). */
private val LocalFirstTime = compositionLocalOf<(Any) -> Boolean> { { true } }

/** [this], with the outgoing content removed on the exit's first frame when [atOnce]. */
private fun ContentTransform.leaving(atOnce: Boolean): ContentTransform =
    if (!atOnce) this else ContentTransform(targetContentEnter, fadeOut(snap()), targetContentZIndex, sizeTransform)

/**
 * Hidden from the frame [scope]'s content starts to leave, when [atOnce] says so ([goneAtOnce]). An exit animation's
 * first frame comes a frame after the state changes, but the content knows it is leaving in that very frame; this
 * reads it as it draws, so chup is instant and a demo result goes in the same frame as its label.
 */
private fun Modifier.goneOnLeaving(scope: AnimatedVisibilityScope, atOnce: () -> Boolean): Modifier =
    graphicsLayer { if (scope.transition.targetState == EnterExitState.PostExit && atOnce()) alpha = 0f }

/** P1-05: from Sending on the receipt's row is kept, so the receipt fades in under a value that never moves. */
@Composable
private fun ReceiptRow(view: BedsideView, receipt: ReceiptView?, p: BedsidePalette) {
    val shown = rememberLast(receipt)
    Box(Modifier.height(mm(BedsideSizes.RECEIPT_ROW_MM)), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(view.receipt && receipt != null, enter = PakkaMotion.reveal(300), exit = PakkaMotion.conceal(), label = "receipt") {
            shown?.let { ReceiptFooter(it, p.muted) }
        }
    }
}

/** The last value seen, outside the snapshot system: read only by the composition that writes it. */
private class Last<T>(var value: T)

/** [v], or while it is null the last value it had, so something fading out still shows what it showed. */
@Composable
private fun <T : Any> rememberLast(v: T?): T? {
    val last = remember { Last<T?>(null) }
    if (v != null) last.value = v
    return v ?: last.value
}

@Composable
private fun Portrait(
    v: BedsideView, plan: PlanRowsState, nowMs: Long, zone: ZoneId, p: BedsidePalette, night: Boolean, pressed: Press, wMm: Float, hMm: Float,
    taps: DockTaps, demoLabel: String?,
) =
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (v.clock == ClockSize.LARGE) {
            val mic = v.hero as? Hero.Mic
            val disc = mic?.let { BedsideSizes.discMm(it.state, wMm, hMm) }
            // D11: upright the bedtime tile goes under the chips, away from the button.
            val tile = if (v.bedtime) BedsideSizes.TILE_MM else 0f
            Spacer(Modifier.weight(1f))
            ClockBlock(v, nowMs, zone, p, BedsideSizes.idleClockMm(v, wMm, hMm, BedsideSizes.CLOCK_MAX_PORTRAIT_MM, disc, tile), wMm) {
                BedtimeTileIn(v.bedtime, p, taps.onBedtime, BedsideSizes.GAP_MM)
            }
            Spacer(Modifier.weight(1f))
            if (mic != null && disc != null) {
                MicDisc(mic.state, p, night, disc, pressed == Press.DISC)
                Caption(v, p)
                Spacer(Modifier.weight(0.5f))
            }
        } else {
            Clock(nowMs, zone, SMALL_CLOCK_MM, p.muted)
            Spacer(Modifier.height(mm(2f)))
            // The centre, its chips, "Haan" and its line stay together in the middle of what is left.
            Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                HeroBox(v, p, night, pressed, nowMs, taps, Modifier.weight(1f, fill = false).fillMaxWidth())
                // The plan's rows and, from Sending on, the result's line share this place, so when the plan's rows leave
                // the value moves once, after they have faded.
                Box(contentAlignment = Alignment.TopCenter) {
                    PlanRows(plan) { shown ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (shown.chips.isNotEmpty()) {
                                Spacer(Modifier.height(mm(3f)))
                                Chips(shown.chips, p, stagger = true, night = night)
                            }
                            YesBlock(shown, p, night, pressed == Press.YES_PILL, taps.onSayAgain)
                        }
                    }
                    // D6: under a failure, 'Phir se' and then the remote line. In the demo, "Simulated result" right under
                    // them, its line kept from Sending on and outside every animation (S7-4).
                    if (v.reserve.resultLine) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        ResultLine(v, p, night, wMm) { s ->
                            RetryIn(s.retry, p, night, taps.onRetry, taps.onChanged)
                            Hint(s, p)
                        }
                        if (LocalDemo.current) DemoResultLine(demoLabel, p)
                    }
                }
                // The setup screen's line, and power-back's with its stop line (D10); the button's line is part of the
                // centre, and the yes wait's is in its block.
                if (v.hero !is Hero.Mic && !v.reserve.yes && !v.reserve.resultLine) {
                    Caption(v, p)
                    Hint(v, p)
                }
            }
        }
    }

@Composable
private fun Landscape(
    v: BedsideView, plan: PlanRowsState, nowMs: Long, zone: ZoneId, p: BedsidePalette, night: Boolean, pressed: Press, wMm: Float, hMm: Float,
    taps: DockTaps,
) {
    val centred = Modifier.fillMaxHeight()
    if (v.clock == ClockSize.LARGE && v.hero == Hero.None) {
        // Night idle: the clock alone, centred across the whole width.
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            ClockBlock(v, nowMs, zone, p, BedsideSizes.idleClockMm(v, wMm, hMm, BedsideSizes.CLOCK_MAX_LANDSCAPE_MM, null), wMm)
        }
        return
    }
    if (v.hero is Hero.Pick) {
        // D5: the pictures need the whole width. The small clock and the words go in a row above them, so the
        // pictures start below the top corners, where a 3 s hold opens Settings (O2).
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                Modifier.height(mm(BedsideSizes.pickTopRowMm())),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(mm(2 * GAP_MM)),
            ) {
                Clock(nowMs, zone, SMALL_CLOCK_MM, p.muted)
                v.caption?.let { Words(it, CAPTION_MM, p.text) }
            }
            Spacer(Modifier.height(mm(GAP_MM)))
            HeroBox(v, p, night, pressed, nowMs, taps, Modifier.weight(1f).fillMaxWidth())
        }
        return
    }
    val colW = wMm / 2
    val shown = plan.shown
    // On its side "Haan" and its line run along the bottom, so the value keeps the right half's full height. The
    // read-back keeps that row too (P1-05), and it stays until the plan's rows have faded out.
    val rowH = hMm - if (shown != null) BOTTOM_GAP_MM + BedsideSizes.YES_PILL_MM else 0f
    val wordsLeft = !v.yes && v.clock == ClockSize.SMALL && v.hero !is Hero.Mic
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(centred.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                if (v.clock == ClockSize.LARGE) {
                    ClockBlock(v, nowMs, zone, p, BedsideSizes.idleClockMm(v, colW, hMm, BedsideSizes.CLOCK_MAX_LANDSCAPE_MM, null), colW)
                } else {
                    // The small clock only where it fits above the plan's chips.
                    val chips = shown?.chips.orEmpty()
                    val chipsMm = BedsideSizes.chipsHeightMm(chips, colW)
                    val clock = chips.isEmpty() || LAND_CLOCK_MM + GAP_MM + chipsMm <= rowH
                    if (clock) Clock(nowMs, zone, LAND_CLOCK_MM, p.muted)
                    // A result's words go under the small clock, so the device and its value keep the right half.
                    Box(contentAlignment = Alignment.TopCenter) {
                        PlanRows(plan) { s ->
                            if (s.chips.isNotEmpty()) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    if (clock) Spacer(Modifier.height(mm(GAP_MM)))
                                    Chips(s.chips, p, stagger = true, night = night)
                                }
                            }
                        }
                        // D6: the remote line under the fault line; 'Phir se' goes under the device on the right.
                        if (v.reserve.resultLine) ResultLine(v, p, night, colW) { s -> Hint(s, p) }
                    }
                    if (wordsLeft && !v.reserve.resultLine) {
                        Caption(v, p)
                        Hint(v, p)
                    }
                }
            }
            Column(centred.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                val mic = v.hero as? Hero.Mic
                if (v.clock == ClockSize.LARGE && mic != null) {
                    val disc = BedsideSizes.sideDiscMm(mic.state, colW, hMm, tile = v.bedtime)
                    MicDisc(mic.state, p, night, disc, pressed == Press.DISC)
                    Caption(v, p)
                    // D11: on its side by day the bedtime tile goes under the button's words.
                    BedtimeTileIn(v.bedtime, p, taps.onBedtime, BedsideSizes.TILE_ABOVE_MM)
                } else {
                    HeroBox(v, p, night, pressed, nowMs, taps, Modifier.weight(1f, fill = false).fillMaxWidth())
                    RetryIn(v.retry, p, night, taps.onRetry, taps.onChanged)
                }
            }
        }
        PlanRows(plan) { s ->
            Column(Modifier.fillMaxWidth().heightIn(min = mm(BOTTOM_GAP_MM + BedsideSizes.YES_PILL_MM))) {
                Spacer(Modifier.height(mm(BOTTOM_GAP_MM)))
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(mm(GAP_MM), Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(mm(2f)),
                ) {
                    YesPillIn(s.yes, p, night, pressed == Press.YES_PILL, Modifier.align(Alignment.CenterVertically))
                    HintIn(s, p, Modifier.align(Alignment.CenterVertically))
                    SayAgainIn(s.yes, p, taps.onSayAgain, Modifier.align(Alignment.CenterVertically))
                }
            }
        }
    }
}

/** The small clock on its side, and the gap above the bottom row of "Haan" and its line. */
private const val LAND_CLOCK_MM = 9f
private const val BOTTOM_GAP_MM = 3f

/** The plan's chips, "Haan" and its hint fade out over this as Sending arrives (P1-08). */
private const val PLAN_EXIT_MS = 150

/**
 * The plan's rows (chips, "Haan" and its hint): kept from the read-back (P1-05), and as Sending arrives faded out in
 * their own room (P1-08), then let go. One transition for every row, so they leave together. [shown] is the plan they
 * show, the last one while they fade; null once they have gone.
 */
private class PlanRowsState(val transition: Transition<Boolean>, val shown: BedsideView?)

@Composable
private fun rememberPlanRows(v: BedsideView): PlanRowsState {
    val plan = v.reserve.yes
    val visible = remember { MutableTransitionState(plan) }
    visible.targetState = plan
    val transition = rememberTransition(visible, label = "plan")
    val last = rememberLast(v.takeIf { plan })
    val present = plan || transition.currentState || transition.targetState
    return PlanRowsState(transition, last.takeIf { present })
}

@Composable
private fun PlanRows(state: PlanRowsState, content: @Composable (BedsideView) -> Unit) {
    val shown = state.shown ?: return
    state.transition.AnimatedVisibility({ it }, enter = EnterTransition.None, exit = fadeOut(tween(PLAN_EXIT_MS))) { content(shown) }
}

/**
 * Upright, the "Haan" pill and its hint in a block of fixed height, which the read-back keeps empty (P1-05), so the
 * pill and its line appear where they will sit.
 */
@Composable
private fun YesBlock(v: BedsideView, p: BedsidePalette, night: Boolean, pressed: Boolean, onSayAgain: (() -> Unit)?) =
    Column(Modifier.height(mm(BedsideSizes.yesBlockMm())), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(mm(GAP_MM)))
        YesPillIn(v.yes, p, night, pressed)
        HintIn(v, p, Modifier.padding(top = mm(CAPTION_GAP_MM)))
        SayAgainIn(v.yes, p, onSayAgain, Modifier.padding(top = mm(CAPTION_GAP_MM)))
    }

/**
 * 'Phir boliye' under "Haan" (owner, 20 Dec): the request was heard wrong, so say it again. A thin outline in the text
 * colour, never the yes colour, so it reads as the other choice; it takes its own tap ([onSayAgain]), and Back does the
 * same. TalkBack reads "Phir boliye, button". It comes with "Haan" and goes with it.
 */
@Composable
private fun SayAgainIn(shown: Boolean, p: BedsidePalette, onSayAgain: (() -> Unit)?, modifier: Modifier = Modifier) =
    AnimatedVisibility(shown && onSayAgain != null, modifier, enter = PakkaMotion.reveal(200), exit = fadeOut(tween(PLAN_EXIT_MS)), label = "sayAgain") {
        Row(
            Modifier
                .clip(RoundedCornerShape(percent = 50))
                .then(if (onSayAgain == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onSayAgain))
                .border(mm(0.4f), p.muted, RoundedCornerShape(percent = 50))
                .padding(horizontal = mm(5f), vertical = mm(BedsideSizes.SAY_AGAIN_PAD_Y_MM)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(mm(2f)),
        ) {
            OutlinePillBody(BedsideCopy.SAY_AGAIN, StateGlyph.MIC, p)
        }
    }

/**
 * 'AC badal gaya' under 'Phir se' (owner, 20 Dec): the parent saw the AC change though Pakka heard no beep. The same
 * thin outline as 'Phir boliye': a choice, never the yes colour, never a tick. TalkBack reads "AC badal gaya, button".
 */
@Composable
private fun OutlinePill(text: String, glyph: StateGlyph, p: BedsidePalette, onClick: () -> Unit) =
    Row(
        Modifier
            .clip(RoundedCornerShape(percent = 50))
            .clickable(role = Role.Button, onClick = onClick)
            .border(mm(0.4f), p.muted, RoundedCornerShape(percent = 50))
            .padding(horizontal = mm(5f), vertical = mm(BedsideSizes.SAY_AGAIN_PAD_Y_MM)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(mm(2f)),
    ) { OutlinePillBody(text, glyph, p) }

@Composable
private fun OutlinePillBody(text: String, glyph: StateGlyph, p: BedsidePalette) {
    Canvas(Modifier.size(mm(BedsideSizes.CAPTION_MM))) { drawState(glyph, p.text) }
    BasicText(text, style = mmText(BedsideSizes.CAPTION_MM, p.text), maxLines = 1, softWrap = false)
}

/**
 * P1-08: the pill comes in gently: a fade, and by day a small settle from 92%. It keeps its flat colour and its press
 * ring throughout.
 */
@Composable
private fun YesPillIn(shown: Boolean, p: BedsidePalette, night: Boolean, pressed: Boolean, modifier: Modifier = Modifier) =
    AnimatedVisibility(
        shown,
        modifier,
        enter = if (night) fadeIn(tween(200)) else fadeIn(tween(200)) + scaleIn(PakkaMotion.settle(), initialScale = 0.92f),
        exit = fadeOut(tween(PLAN_EXIT_MS)),
        label = "haan",
    ) {
        YesPill(p, pressed)
    }

/** The yes wait's hint, 100 ms after the pill. */
@Composable
private fun HintIn(v: BedsideView, p: BedsidePalette, modifier: Modifier = Modifier) {
    val text = rememberLast(v.caption.takeIf { v.yes })
    AnimatedVisibility(v.yes && v.caption != null, modifier, enter = PakkaMotion.reveal(100), exit = ExitTransition.None, label = "hint") {
        text?.let { Words(it, CAPTION_MM, toneColor(v.tone, p)) }
    }
}

/**
 * The result's words in the line kept for them from Sending on (P1-05). They arrive just after their glyph; "Pakka"
 * only once its tick has drawn, and by day with a small settle from 94% (P1-07). At night they only fade.
 */
@Composable
private fun ResultLine(v: BedsideView, p: BedsidePalette, night: Boolean, wMm: Float, under: @Composable (BedsideView) -> Unit = {}) =
    Box(Modifier.heightIn(min = mm(BedsideSizes.resultLineMm())), contentAlignment = Alignment.TopCenter) {
        val demo = LocalDemo.current
        AnimatedContent(
            v,
            transitionSpec = {
                val tone = targetState.tone
                // In a new centre the words also wait for it to fade in, so "Pakka" still follows its tick.
                val wait = captionDelay(tone, night) + throughDelay(initialState, targetState)
                // A spring can't start late, so the settle is a tween of about the same length, started with the word.
                val settle = if (tone == Tone.SUCCESS && !night) {
                    scaleIn(tween(PakkaMotion.SETTLE_MS, wait, PakkaMotion.Decel), initialScale = 0.94f)
                } else {
                    EnterTransition.None
                }
                ((PakkaMotion.reveal(wait) + settle) togetherWith PakkaMotion.conceal())
                    .using(SizeTransform(clip = false) { _, _ -> snap() })
                    .leaving(leavesAtOnce(initialState, demo))
            },
            contentAlignment = Alignment.TopCenter,
            label = "caption",
            contentKey = { it.caption },
        ) { s ->
            // A column, so the gap above the words keeps its place inside the line kept for them.
            Column(Modifier.goneOnLeaving(this) { leavesAtOnce(s, demo) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Caption(s, p, wMm)
                under(s)
            }
        }
    }

/** The large clock, the weekday and the chips; [under]: what goes below them (upright, the bedtime tile, D11). */
@Composable
private fun ClockBlock(v: BedsideView, nowMs: Long, zone: ZoneId, p: BedsidePalette, clockMm: Float, wMm: Float, under: @Composable () -> Unit = {}) {
    Clock(nowMs, zone, clockMm, p.text)
    if (v.weekday) Words(dateText(nowMs, zone), WEEKDAY_MM, p.muted)
    if (v.chips.isNotEmpty()) {
        Spacer(Modifier.height(mm(GAP_MM)))
        Chips(v.chips, p, Modifier.width(mm(wMm)))
    }
    under()
}

/**
 * D11: the bedtime tile, [gapMm] below what is above it. It fades in once as it arrives (20:00, or switched on) and out
 * as it goes (22:00, when the night clock takes over); at once with animations off or when the same idle dock is
 * built again (turned on its side).
 */
@Composable
private fun BedtimeTileIn(shown: Boolean, p: BedsidePalette, onTap: (() -> Unit)?, gapMm: Float) {
    // Asked only while shown, so a dock without the tile never uses up its first appearance.
    val finished = shown && startsFinished(LocalAnimationsOn.current, !LocalFirstTime.current(BEDTIME_SLOT))
    val st = remember { MutableTransitionState(finished) }
    st.targetState = shown
    AnimatedVisibility(st, enter = PakkaMotion.reveal(), exit = PakkaMotion.conceal(), label = "bedtime") {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(mm(gapMm)))
            BedtimeTile(p, onTap)
        }
    }
}

private const val BEDTIME_SLOT = "bedtime"

/**
 * D11: "Sone ka time": a pill with an amber border, the moon and the words. It takes its own tap ([onTap]), which goes
 * through the tap gate and starts the bedtime plan's read-back; nothing is sent without the yes. Under the finger it
 * dips with the press token (P2-10), the only movement. TalkBack reads "Sone ka time, button".
 */
@Composable
private fun BedtimeTile(p: BedsidePalette, onTap: (() -> Unit)?) {
    val src = remember { MutableInteractionSource() }
    val pressed = src.collectIsPressedAsState()
    val dip = animateFloatAsState(if (pressed.value) 0.96f else 1f, PakkaMotion.press(), label = "press")
    val pill = RoundedCornerShape(percent = 50)
    Row(
        Modifier
            .graphicsLayer { scaleX = dip.value; scaleY = dip.value }
            .then(if (onTap == null) Modifier else Modifier.clickable(src, indication = null, role = Role.Button, onClick = onTap))
            .semantics(mergeDescendants = true) {}
            .border(mm(0.5f), p.accent, pill)
            .padding(horizontal = mm(BedsideSizes.TILE_PAD_X_MM), vertical = mm(BedsideSizes.TILE_PAD_Y_MM)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(mm(BedsideSizes.TILE_GAP_MM)),
    ) {
        Canvas(Modifier.size(mm(BedsideSizes.TILE_ICON_MM))) { drawMoon(p.accent) }
        BasicText(BedsideCopy.BEDTIME, style = mmText(BedsideSizes.TILE_TEXT_MM, p.text), maxLines = 1, softWrap = false)
    }
}

@Composable
private fun Clock(nowMs: Long, zone: ZoneId, sizeMm: Float, color: Color) = BigText(clockText(nowMs, zone), sizeMm, { color }, FontWeight.Medium)

/**
 * The device, the button or the setup code, sized to the box left over by the clock, chips, pill and words. P1-04:
 * when the centre becomes something else it fades through; the same device and value stay still while only their
 * result changes, so the 26 read back is the 26 sent.
 */
@Composable
private fun HeroBox(v: BedsideView, p: BedsidePalette, night: Boolean, pressed: Press, nowMs: Long, taps: DockTaps, modifier: Modifier) =
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val oneMm = mm(1f)
        val wMm = maxWidth / oneMm
        val hMm = maxHeight / oneMm
        val demo = LocalDemo.current
        AnimatedContent(
            v,
            contentAlignment = Alignment.Center,
            transitionSpec = { PakkaMotion.through().leaving(leavesAtOnce(initialState, demo)) },
            label = "hero",
            contentKey = { heroKey(it) },
        ) { s ->
            // A centre that is leaving keeps the size it had, rather than taking the new box's size as it fades: the
            // box changes with the rows a state keeps, and a fade is opacity only.
            val box = remember { Last(wMm to hMm) }
            if (transition.targetState != EnterExitState.PostExit) box.value = wMm to hMm
            val (w, h) = box.value
            // A new centre is still invisible for the old one's fade-out, so what it draws in waits that long.
            val entering = transition.currentState == EnterExitState.PreEnter
            Box(Modifier.goneOnLeaving(this) { leavesAtOnce(s, demo) }, contentAlignment = Alignment.Center) {
                when (val hero = s.hero) {
                    is Hero.Mic -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val line = if (s.reserve.words) BedsideSizes.wordsLineMm() else 0f
                        MicDisc(hero.state, p, night, BedsideSizes.discMm(hero.state, w, h - line), pressed == Press.DISC)
                        // The words go with the button, so at the read-back they fade through into the value.
                        if (s.reserve.words) WordsLine(s, p, w)
                    }
                    is Hero.Value -> ValueBlock(hero, s.tone, s.reserve.mark, p, night, entering, w, h)
                    is Hero.Qr -> QrCode(hero.text, minOf(w * 0.7f, 50f, h))
                    is Hero.Countdown -> CountdownRing(hero, nowMs, p, BedsideSizes.discMm(MicState.LISTENING, w, h))
                    is Hero.Pick -> PickTiles(hero, p, w, h, taps.onPick)
                    Hero.None -> Unit
                }
            }
        }
    }

/**
 * The line under the listening button, kept at the words' largest size: "Boliye", then the parent's own words (D3).
 * New words fade in as they change, the whole line at once, never letter by letter.
 */
@Composable
private fun WordsLine(v: BedsideView, p: BedsidePalette, wMm: Float) =
    Box(Modifier.height(mm(BedsideSizes.wordsLineMm())), contentAlignment = Alignment.TopCenter) {
        AnimatedContent(
            v,
            transitionSpec = { (PakkaMotion.reveal() togetherWith PakkaMotion.conceal()).using(SizeTransform(clip = false) { _, _ -> snap() }) },
            contentAlignment = Alignment.TopCenter,
            label = "words",
            contentKey = { it.words to it.caption },
        ) { s ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val words = s.words
                if (words != null) LiveWords(words, p, wMm) else Caption(s, p)
            }
        }
    }

/**
 * The one line under the centre. Idle words are quiet; every other line is in its tone's colour (UI-UX §6, D-32).
 * [wMm]: the width of a result's line, so a beep's or a send's words are sized to it (S7-7); "Pakka" stays the
 * largest, and the failed screen's words keep the caption size (its cross, colour and missing number tell it apart).
 */
@Composable
private fun Caption(v: BedsideView, p: BedsidePalette, wMm: Float? = null) {
    val text = v.caption ?: return
    Spacer(Modifier.height(mm(CAPTION_GAP_MM)))
    val color = if (v.clock == ClockSize.LARGE) p.muted else toneColor(v.tone, p)
    val size = when {
        v.tone == Tone.SUCCESS -> BedsideSizes.PAKKA_MM
        v.tone == Tone.RESULT && wMm != null -> BedsideSizes.resultWordsMm(text, wMm)
        else -> CAPTION_MM
    }
    Words(text, size, color)
}

/** Upright in the demo: "Simulated result" in the text colour under a result's words; an empty line at Sending. */
@Composable
private fun DemoResultLine(label: String?, p: BedsidePalette) =
    Box(Modifier.height(mm(BedsideSizes.demoResultLineMm())), contentAlignment = Alignment.BottomCenter) {
        if (label != null) Words(label, CAPTION_MM, p.text)
    }

/** One more line under the centre's words, in the text colour: what the parent can do now (D6, D10). */
@Composable
private fun Hint(v: BedsideView, p: BedsidePalette) {
    val text = v.hint ?: return
    Spacer(Modifier.height(mm(BedsideSizes.HINT_GAP_MM)))
    Words(text, CAPTION_MM, p.text)
}

/**
 * D3: the parent's own words as the recogniser hears them, in Latin script, on one line under the button. Plain text
 * semantics and no live region: TalkBack reading them aloud would be heard by the open mic. Not a result, so the
 * text colour (dim red at night).
 */
@Composable
private fun LiveWords(text: String, p: BedsidePalette, wMm: Float) {
    val (line, sizeMm) = BedsideSizes.liveLine(text, wMm)
    Spacer(Modifier.height(mm(CAPTION_GAP_MM)))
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
 * closed the button dims and an arc turns while the request is worked out (P1-11: one smooth change as it closes).
 * [pressed]: the finger is on it, so it dips a little (P1-08), the only movement allowed at night.
 */
@Composable
private fun MicDisc(state: MicState, p: BedsidePalette, night: Boolean, sizeMm: Float, pressed: Boolean) {
    val d = mm(sizeMm)
    val dip = animateFloatAsState(if (pressed) 0.96f else 1f, PakkaMotion.press(), label = "press")
    val on = LocalAnimationsOn.current
    Box(
        Modifier.size(d).graphicsLayer { scaleX = dip.value; scaleY = dip.value }.clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        if (state != MicState.WAITING) {
            Crossfade(ringForm(state, on), Modifier.size(d), animationSpec = tween(150), label = "ring") { form ->
                MicRing(form, p, night, Modifier.size(d))
            }
        }
        val inner = if (state == MicState.WAITING) d else d * 0.78f
        val fill = animateColorAsState(if (state == MicState.THINKING) p.accent.copy(alpha = 0.4f) else p.accent, tween(250), label = "fill")
        Box(Modifier.size(inner).drawBehind { drawCircle(fill.value) }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(inner * 0.46f)) { drawState(StateGlyph.MIC, p.onAccent) }
        }
    }
}

/**
 * The ring round the button. With animations off its still forms: a steady full ring while listening, a dim full ring
 * while thinking. Nothing moves at idle (§3.5).
 */
@Composable
private fun MicRing(form: RingForm, p: BedsidePalette, night: Boolean, modifier: Modifier) {
    when (form) {
        RingForm.NONE -> Unit
        RingForm.STEADY -> Canvas(modifier) { ring { w, at, arc -> drawArc(p.accent, 0f, 360f, false, at, arc, style = Stroke(w)) } }
        RingForm.DIM -> Canvas(modifier) { ring { w, at, arc -> drawArc(p.accent.copy(alpha = 0.4f), 0f, 360f, false, at, arc, style = Stroke(w)) } }
        RingForm.PULSE, RingForm.ARC -> MovingRing(form == RingForm.PULSE, p, night, modifier)
    }
}

/**
 * The dock's one loop, only while the mic is open or the request is being worked out: the ring pulses at 0.5 Hz, or
 * an arc turns once every 2 s (3 s at night). Both far below the flash limit, and neither ends in a mark.
 */
@Composable
private fun MovingRing(listening: Boolean, p: BedsidePalette, night: Boolean, modifier: Modifier) {
    val loop = rememberInfiniteTransition(label = "mic")
    if (listening) {
        val pulse = loop.animateFloat(if (night) 0.8f else 0.7f, 1f, infiniteRepeatable(tween(1_000), RepeatMode.Reverse), label = "pulse")
        Canvas(modifier) { ring { w, at, arc -> drawArc(p.accent.copy(alpha = pulse.value), 0f, 360f, false, at, arc, style = Stroke(w)) } }
    } else {
        val turn = loop.animateFloat(0f, 360f, infiniteRepeatable(tween(if (night) 3_000 else 2_000, easing = LinearEasing)), label = "turn")
        Canvas(modifier) {
            ring { w, at, arc ->
                drawArc(p.line, 0f, 360f, false, at, arc, style = Stroke(w))
                drawArc(p.accent, turn.value, 90f, false, at, arc, style = Stroke(w, cap = StrokeCap.Round))
            }
        }
    }
}

/**
 * D10: the power-back countdown. A still ring: its amber arc, from 12 o'clock, is the time left until the AC is sent
 * its setting again ([countdownLeft]), and it steps once a second with the screen's clock, never by an animation, so it
 * reads the same with animations off. Inside, the AC and the setting it will get. Amber, never green: nothing has run.
 */
@Composable
private fun CountdownRing(h: Hero.Countdown, nowMs: Long, p: BedsidePalette, sizeMm: Float) {
    val left = countdownLeft(nowMs, h.fromMs, h.untilMs)
    val value = "${h.value}°"
    Box(
        Modifier.size(mm(sizeMm)).clearAndSetSemantics { contentDescription = BedsideCopy.deviceName(h.device) + " " + h.value + " degree" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(mm(sizeMm))) {
            ring { w, at, arc ->
                drawArc(p.line, 0f, 360f, false, at, arc, style = Stroke(w))
                if (left > 0f) drawArc(p.accent, -90f, 360f * left, false, at, arc, style = Stroke(w, cap = StrokeCap.Round))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(mm(sizeMm * 0.3f))) { drawDevice(h.device, p.text) }
            BigText(value, sizeMm * 0.3f, { p.text }, FontWeight.SemiBold)
        }
    }
}

/**
 * D5: the devices set up as big pictures, a column upright and a row on its side, each with its name. Each takes its
 * own tap ([onPick]), so a tap on a picture never reaches the talk area under it; a tap between them does, and listens
 * again. Upright the column keeps a gap at its top, below the clock and the top corners' settings hold (O2).
 */
@Composable
private fun PickTiles(h: Hero.Pick, p: BedsidePalette, wMm: Float, hMm: Float, onPick: ((Pick) -> Unit)?) {
    val portrait = hMm >= wMm
    val n = h.choices.size
    val (tw, th) = BedsideSizes.pickTileMm(n, wMm, if (portrait) hMm - GAP_MM else hMm, portrait)
    val gap = Arrangement.spacedBy(mm(GAP_MM), Alignment.CenterHorizontally)
    if (portrait) {
        Column(Modifier.padding(top = mm(GAP_MM)), verticalArrangement = Arrangement.spacedBy(mm(GAP_MM))) {
            h.choices.forEachIndexed { i, c -> key(c) { PickTile(c, i, p, tw, th, onPick) } }
        }
    } else {
        Row(horizontalArrangement = gap) {
            h.choices.forEachIndexed { i, c -> key(c) { PickTile(c, i, p, tw, th, onPick) } }
        }
    }
}

/**
 * One picture: a thin rounded border, the device in amber and its name. P2-10: the pictures come in one after another
 * on the stagger token ([staggerDelay]), a fade with no bounce, and at once with animations off or when the same
 * pictures are built again (turned on its side). Under the finger a picture dips a little, as the "Haan" pill does
 * (P1-08). TalkBack reads its name, then "button".
 */
@Composable
private fun PickTile(c: Pick, i: Int, p: BedsidePalette, wMm: Float, hMm: Float, onPick: ((Pick) -> Unit)?) {
    val name = BedsideCopy.pickName(c)
    val finished = startsFinished(LocalAnimationsOn.current, !LocalFirstTime.current(c))
    val st = remember { MutableTransitionState(finished) }.apply { targetState = true }
    AnimatedVisibility(st, enter = PakkaMotion.reveal(staggerDelay(i)), exit = ExitTransition.None, label = "pick") {
        val src = remember { MutableInteractionSource() }
        val pressed = src.collectIsPressedAsState()
        val dip = animateFloatAsState(if (pressed.value) 0.96f else 1f, PakkaMotion.press(), label = "press")
        Column(
            Modifier
                .size(mm(wMm), mm(hMm))
                .graphicsLayer { scaleX = dip.value; scaleY = dip.value }
                .then(if (onPick == null) Modifier else Modifier.clickable(src, indication = null, role = Role.Button) { onPick(c) })
                .semantics { contentDescription = name }
                .border(mm(0.4f), p.line, RoundedCornerShape(mm(3f))),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Canvas(Modifier.size(mm(BedsideSizes.pickGlyphMm(wMm, hMm))).clearAndSetSemantics {}) { drawDevice(pickGlyph(c), p.accent) }
            Spacer(Modifier.height(mm(1f)))
            BasicText(
                name,
                Modifier.clearAndSetSemantics {},
                style = mmText(BedsideSizes.pickLabelMm(hMm), p.text).copy(textAlign = TextAlign.Center),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private inline fun DrawScope.ring(draw: DrawScope.(stroke: Float, at: Offset, arc: Size) -> Unit) {
    val w = size.minDimension * 0.06f
    draw(w, Offset(w / 2, w / 2), Size(size.width - w, size.height - w))
}

/**
 * The device with its result glyph, then its value ("26°", a fan speed, "band" or a label), sized to the box. [keepMark]:
 * an empty place beside the device for the glyph to come (P1-05). The value never counts or rolls; its colour changes
 * by [tintDelay] (P1-07), and a block that first appears with its result still starts in the plain colour
 * ([tintFrom]), so green always follows the tick. [entering]: the block is in a new centre, still invisible while the
 * old one fades out, so its tint and its glyph wait that long ([throughDelay]).
 */
@Composable
private fun ValueBlock(h: Hero.Value, tone: Tone, keepMark: Boolean, p: BedsidePalette, night: Boolean, entering: Boolean, wMm: Float, hMm: Float) {
    val text = BedsideSizes.valueText(h)
    val glyphMm = BedsideSizes.glyphMm(text, wMm, hMm)
    val on = LocalAnimationsOn.current
    // Asked on every composition, so the block's first appearance in each state is used up as it happens.
    val again = !LocalFirstTime.current(h)
    val to = toneColor(tone, p)
    val col = remember { ColorAnimatable(toneColor(tintFrom(tone, on, again), p)) }
    val wait = if (entering) PakkaMotion.GAP_MS else 0
    LaunchedEffect(to) { col.animateTo(to, tween(PakkaMotion.TINT_MS, wait + tintDelay(tone, night), PakkaMotion.Standard)) }
    Column(Modifier.clearAndSetSemantics { contentDescription = describe(h, text) }, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(mm(glyphMm * 0.3f))) {
            val glyph = mm(glyphMm)
            Canvas(Modifier.size(glyph)) {
                drawDevice(h.device, p.text)
                if (h.off) drawOffBar(p.text)
            }
            val m = h.mark
            if (m != null) Mark(m, { if (m == StateGlyph.CROSS) p.fault else col.value }, night, startsFinished(on, again), entering, glyph)
            else if (keepMark) Spacer(Modifier.size(glyph))
        }
        if (text != null) {
            Spacer(Modifier.height(mm(2f)))
            // The colour is read as the text draws, so the tint doesn't recompose the block every frame.
            BigText(text, BedsideSizes.valueTextMm(text, wMm, hMm, glyphMm), { col.value }, FontWeight.SemiBold)
        }
    }
}

/**
 * A result glyph, appearing once from the state that carries it (P1-06), then still. The tick, the sound wave and the
 * cross draw themselves in; the IR arcs and the arrow fade in, the arrow by day with a 1.5 mm nudge. [finished]: whole
 * at once, with animations off, or when it is built again for a state already on screen (turned on its side, or back
 * from the overlay), since a draw-in means the evidence just arrived. [entering]: in a new centre it waits for the old
 * one to fade out, so no stroke is drawn while it is still invisible. Progress is read only while drawing, so nothing
 * recomposes as it draws.
 */
@Composable
private fun Mark(m: StateGlyph, color: () -> Color, night: Boolean, finished: Boolean, entering: Boolean, size: Dp) {
    val draws = drawsIn(m)
    val progress = remember(m) { Animatable(if (finished) 1f else 0f) }
    val nudge = remember(m) { Animatable(if (!finished && m == StateGlyph.OUTLINED_ARROW && !night) -1f else 0f) }
    val wait = if (entering) PakkaMotion.GAP_MS else 0
    LaunchedEffect(m) {
        // A draw-in runs evenly in time; drawState eases each stroke, so the tick's frame takes its own 120 ms first.
        progress.animateTo(1f, tween(markMs(m, night), wait, if (draws) LinearEasing else PakkaMotion.Decel))
    }
    LaunchedEffect(m) { nudge.animateTo(0f, tween(250, wait, PakkaMotion.EmphDecel)) }
    val nudgePx = with(LocalDensity.current) { mm(ARROW_NUDGE_MM).toPx() }
    val share = tickFrameShare(night)
    Canvas(
        Modifier.size(size).graphicsLayer {
            if (!draws) alpha = progress.value
            translationX = nudge.value * nudgePx
        },
    ) {
        drawState(m, color(), if (draws) progress.value else 1f, share)
    }
}

private const val ARROW_NUDGE_MM = 1.5f

/** What a screen reader says for the centre: the device and its value, no glyph names (the caption says the rest). */
private fun describe(h: Hero.Value, text: String?): String =
    BedsideCopy.deviceName(h.device) + (text?.let { " " + it.replace("°", " degree") } ?: "")

/** [pressed]: the finger is on it, so it dips a little: the touch was taken, nothing more (P1-08). */
@Composable
private fun YesPill(p: BedsidePalette, pressed: Boolean, modifier: Modifier = Modifier) {
    val dip = animateFloatAsState(if (pressed) 0.96f else 1f, PakkaMotion.press(), label = "press")
    Row(
        modifier
            .graphicsLayer { scaleX = dip.value; scaleY = dip.value }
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

/**
 * D6 with P2-10: the 'Phir se' pill, a [GAP_MM] below what is above it. It fades in once the cross has drawn
 * ([retryDelay]), or whole at once when the same screen is built again or animations are off; it never pulses.
 */
@Composable
private fun RetryIn(shown: Boolean, p: BedsidePalette, night: Boolean, onRetry: (() -> Unit)?, onChanged: (() -> Unit)? = null) {
    // Asked only while shown, so a screen without the pill never uses up its first appearance.
    val finished = shown && startsFinished(LocalAnimationsOn.current, !LocalFirstTime.current(RETRY_SLOT))
    val st = remember { MutableTransitionState(finished) }
    st.targetState = shown
    AnimatedVisibility(st, enter = PakkaMotion.reveal(retryDelay(night)), exit = PakkaMotion.conceal(), label = "retry") {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(mm(GAP_MM)))
            RetryPill(p, onRetry)
            if (onChanged != null) {
                Spacer(Modifier.height(mm(CAPTION_GAP_MM)))
                OutlinePill(BedsideCopy.CHANGED, StateGlyph.OUTLINED_ARROW, p, onChanged)
            }
        }
    }
}

private const val RETRY_SLOT = "retry"

/**
 * D6: an amber pill with a circular arrow and 'Phir se', a request, never green and never a tick. It takes its own tap
 * ([onRetry]); TalkBack reads "Phir se, button". Under the finger it dips a little, as the "Haan" pill does (P1-08).
 */
@Composable
private fun RetryPill(p: BedsidePalette, onRetry: (() -> Unit)?) {
    val src = remember { MutableInteractionSource() }
    val pressed = src.collectIsPressedAsState()
    val dip = animateFloatAsState(if (pressed.value) 0.96f else 1f, PakkaMotion.press(), label = "press")
    Row(
        Modifier
            .graphicsLayer { scaleX = dip.value; scaleY = dip.value }
            .then(if (onRetry == null) Modifier else Modifier.clickable(src, indication = null, role = Role.Button, onClick = onRetry))
            .background(p.accent, RoundedCornerShape(percent = 50))
            .padding(horizontal = mm(BedsideSizes.RETRY_PAD_X_MM), vertical = mm(BedsideSizes.RETRY_PAD_Y_MM)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(mm(BedsideSizes.RETRY_GAP_MM)),
    ) {
        Canvas(Modifier.size(mm(BedsideSizes.RETRY_GLYPH_MM))) { drawState(StateGlyph.RETRY, p.onAccent) }
        BasicText(BedsideCopy.AGAIN, style = mmText(BedsideSizes.RETRY_TEXT_MM, p.onAccent, FontWeight.SemiBold), maxLines = 1, softWrap = false)
    }
}

/**
 * [stagger]: the read-back's chips arrive one after another in reading order (P1-09), each keyed so the stagger never
 * replays when the read-back becomes the yes wait. By day they also rise 1 mm; at night they only fade.
 */
@Composable
private fun Chips(chips: List<Chip>, p: BedsidePalette, modifier: Modifier = Modifier, stagger: Boolean = false, night: Boolean = false) {
    if (chips.isEmpty()) return
    val on = LocalAnimationsOn.current
    val firstTime = LocalFirstTime.current
    val rise = with(LocalDensity.current) { mm(1f).roundToPx() }
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(mm(CHIP_GAP_MM), Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(mm(CHIP_GAP_MM)),
    ) {
        if (!stagger) {
            for (c in chips) ChipView(c, p)
        } else {
            chips.forEachIndexed { i, c ->
                key(c) {
                    // Animations off, or the same read-back built again (turned on its side): at once.
                    val finished = startsFinished(on, !firstTime(c))
                    val st = remember { MutableTransitionState(finished) }.apply { targetState = true }
                    val wait = staggerDelay(i)
                    AnimatedVisibility(
                        st,
                        enter = fadeIn(tween(PakkaMotion.REVEAL_MS, wait, PakkaMotion.Decel)) +
                            if (night) EnterTransition.None else slideInVertically(tween(PakkaMotion.REVEAL_MS, wait, PakkaMotion.Decel)) { rise },
                        exit = ExitTransition.None,
                        label = "chip",
                    ) {
                        ChipView(c, p)
                    }
                }
            }
        }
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
 * What one action used, as one quiet line at the bottom ([receiptItems]): mic seconds, photos read then deleted, sends
 * over the internet. About 10 s after the result it fades out (D12) but keeps its room, so the value above never
 * moves. The 10 s is the runner's clock; only the fade is an animation.
 */
@Composable
private fun ReceiptFooter(r: ReceiptView, color: Color) {
    val icon = mm(BedsideSizes.RECEIPT_TEXT_MM)
    val style = mmText(BedsideSizes.RECEIPT_TEXT_MM, color)
    val alpha = animateFloatAsState(
        if (r.shown) 1f else 0f,
        if (r.shown) tween(PakkaMotion.REVEAL_MS, easing = PakkaMotion.Decel) else tween(PakkaMotion.CONCEAL_MS, easing = PakkaMotion.Accel),
        label = "receipt",
    )
    Row(
        // Read in the layer, so the fade doesn't recompose the row every frame.
        Modifier.padding(top = mm(2f)).graphicsLayer { this.alpha = alpha.value }.clearAndSetSemantics { if (r.shown) contentDescription = r.label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(mm(1.5f)),
    ) {
        for (item in receiptItems(r)) {
            if (item.kind == ReceiptItem.Kind.CAMERA || item.kind == ReceiptItem.Kind.CLOUD) Spacer(Modifier.width(mm(2f)))
            Canvas(Modifier.size(icon)) {
                when (item.kind) {
                    ReceiptItem.Kind.MIC -> micIcon(color)
                    ReceiptItem.Kind.CAMERA -> cameraIcon(color)
                    ReceiptItem.Kind.BIN -> binIcon(color)
                    ReceiptItem.Kind.CLOUD -> cloudIcon(color)
                }
            }
            item.text?.let { BasicText(it, style = style) }
        }
    }
}

/** What the demo pill shows after "virtual AC": "unplugged", the virtual display's digits, or "band". */
internal enum class DemoPillShows { UNPLUGGED, DIGITS, OFF }

/** One choice for the visible pill and its TalkBack label, so the two never disagree. */
internal fun demoPillShows(ac: AcState, unplugged: Boolean): DemoPillShows = when {
    unplugged -> DemoPillShows.UNPLUGGED
    ac.power -> DemoPillShows.DIGITS
    else -> DemoPillShows.OFF
}

/** The demo pill's TalkBack label: unplugged, it says so instead of the virtual display's temperature or "band". */
internal fun demoPillLabel(ac: AcState, unplugged: Boolean, resultLabel: String?): String =
    "${DemoMode.DEMO}, ${DemoMode.VIRTUAL_AC} " +
        when (demoPillShows(ac, unplugged)) {
            DemoPillShows.UNPLUGGED -> DemoMode.UNPLUGGED
            DemoPillShows.DIGITS -> "${ac.tempC} degree"
            DemoPillShows.OFF -> BedsideCopy.OFF
        } +
        (resultLabel?.let { ", $it" } ?: "")

/**
 * Demo mode (D-19): one small pill, never hidden, with the virtual AC's own display, so nothing passes as real. Never
 * faded or delayed; the virtual AC's digits change at once, like a real display. On its side the result's label
 * "Simulated result" joins the pill's line; upright it goes under the result's words ([DemoResultLine], S7-4).
 * [unplugged]: the virtual AC was unplugged from the debug overlay, so the pill says "unplugged" in place of its
 * display, and anyone looking at the dock can see the failure is staged.
 */
@Composable
private fun DemoPill(ac: AcState, unplugged: Boolean, resultLabel: String?, p: BedsidePalette, inline: Boolean) {
    val label = demoPillLabel(ac, unplugged, resultLabel)
    Column(Modifier.padding(bottom = mm(2f)).clearAndSetSemantics { contentDescription = label }, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier.border(mm(0.3f), p.line, RoundedCornerShape(percent = 50))
                .padding(horizontal = mm(BedsideSizes.DEMO_PILL_PAD_X_MM), vertical = mm(1f)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(mm(BedsideSizes.DEMO_PILL_GAP_MM)),
        ) {
            val textMm = BedsideSizes.DEMO_PILL_TEXT_MM
            BasicText(DemoMode.DEMO, style = mmText(textMm, p.accent, FontWeight.SemiBold))
            BasicText(DemoMode.VIRTUAL_AC, style = mmText(textMm, p.muted))
            when (demoPillShows(ac, unplugged)) {
                // Upright it only just fits (BedsideTest); one line, so it can never make the pill taller.
                DemoPillShows.UNPLUGGED -> BasicText(DemoMode.UNPLUGGED, style = mmText(textMm, p.muted), maxLines = 1, softWrap = false)
                DemoPillShows.DIGITS -> SegmentDigits(ac.tempC, textMm, p.demoDigits)
                DemoPillShows.OFF -> BasicText(BedsideCopy.OFF, style = mmText(textMm, p.muted))
            }
            // On its side the label joins the pill's one line, so the result keeps its height.
            if (inline && resultLabel != null) BasicText(resultLabel, style = mmText(textMm, p.muted))
        }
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
private fun BigText(t: String, sizeMm: Float, color: ColorProducer, weight: FontWeight) {
    val em = with(LocalDensity.current) { mm(sizeMm).toPx() }
    BasicText(
        t,
        Modifier.layout { m, c ->
            val p = m.measure(c.copy(minHeight = 0, maxHeight = Constraints.Infinity))
            layout(p.width, em.roundToInt().coerceIn(c.minHeight, c.maxHeight)) { p.place(0, -(BIG_TOP_TRIM_EM * em).roundToInt()) }
        },
        style = mmText(sizeMm, Color.Unspecified, weight).copy(textAlign = TextAlign.Center),
        maxLines = 1,
        softWrap = false,
        color = color,
    )
}

/** Mukta's ascent (1.130 em) less the 0.74 em kept above the baseline. */
private const val BIG_TOP_TRIM_EM = 1.130f - 0.74f

/** A font size of [sizeMm] physical millimetres, whatever the phone's font scale (the dock is read from the bed). */
@Composable
private fun mmSp(sizeMm: Float): TextUnit = with(LocalDensity.current) { mm(sizeMm).toSp() }
