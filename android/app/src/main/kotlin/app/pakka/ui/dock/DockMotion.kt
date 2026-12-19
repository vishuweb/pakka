package app.pakka.ui.dock

import app.pakka.ui.theme.PakkaMotion

/*
 * The dock's motion decisions (design/MOTION-PLAN.md, D-33), as plain functions of the states the runner has already
 * emitted, so each timing and each "does this move" is unit-tested (DockMotionTest). No Compose here: [BedsideDock]
 * turns these into animations. Only the token constants are used from [PakkaMotion].
 */

/** What a press dips (P1-08): only something a tap is taken by in that state. */
enum class Press { DISC, YES_PILL, NONE }

/**
 * The ring round the button (P1-11): [PULSE] while listening and [ARC] while thinking; with animations off, the still
 * forms [STEADY] (a full ring) and [DIM] (a full ring at 40%), never a frozen arc that looks stuck.
 */
enum class RingForm { NONE, PULSE, ARC, STEADY, DIM }

/** P1-03: the idle clock and the active layout fade through each other; idle by day and by night share a key. */
fun clockKey(v: BedsideView): ClockSize = v.clock

/**
 * P1-04: the centre fades through only when it becomes something else: the button, another device, a value that
 * appears or goes, or the setup code. The same device with its value stays one composition from the read-back to the
 * result, so the 26 being sent is the 26 read back.
 */
fun heroKey(v: BedsideView): Any = when (val h = v.hero) {
    is Hero.Mic -> "mic"
    is Hero.Value -> Triple("value", h.device, BedsideSizes.valueText(h) != null)
    is Hero.Qr -> "qr"
    is Hero.Countdown -> "countdown"
    is Hero.Pick -> "pick"
    Hero.None -> "none"
}

/**
 * How often the screen's clock wakes: once a minute, and once a second only while the power-back countdown is up
 * (D10), which steps its ring from the real clock. Nothing ticks faster at idle.
 */
fun clockTickMs(s: DockUiState): Long = if (s is DockUiState.PowerBack) 1_000L else 60_000L

/**
 * P1-06: the marks that draw themselves in, once, as their evidence arrives: the display tick (Verified), the sound
 * wave (a beep heard) and the cross (failed). The IR arcs and the arrow only fade in; the "Haan" ring never draws in.
 */
fun drawsIn(mark: StateGlyph?) = mark == StateGlyph.DISPLAY_TICK || mark == StateGlyph.SOUND_WAVE || mark == StateGlyph.CROSS

/**
 * P1-08: the element a touch dips. The button while a tap starts or ends listening; the "Haan" pill while a yes is
 * asked for; nothing where a tap is ignored or means something else.
 */
fun pressTarget(s: DockUiState): Press = when (s) {
    is DockUiState.IdleDay -> Press.DISC
    is DockUiState.Listening -> if (s.segments > 0) Press.DISC else Press.NONE
    is DockUiState.WaitingYes -> Press.YES_PILL
    else -> Press.NONE
}

fun ringForm(mic: MicState, animationsOn: Boolean): RingForm = when (mic) {
    MicState.WAITING -> RingForm.NONE
    MicState.LISTENING -> if (animationsOn) RingForm.PULSE else RingForm.STEADY
    MicState.THINKING -> if (animationsOn) RingForm.ARC else RingForm.DIM
}

/**
 * P1-10: the burn-in step glides only while the same all-day screen stays up (the idle clock by day or night, or the
 * setup screen standing in for it, D9); it snaps when the clock leaves or returns. A QR code is never moved by an
 * animation, so it keeps the plain step.
 */
fun shiftAnimates(prev: BedsideView, now: BedsideView) =
    prev.burnIn && now.burnIn && prev.clock == now.clock && prev.hero !is Hero.Qr && now.hero !is Hero.Qr

/** A result glyph: what the demo labels "Simulated result" (D-19). The IR arcs and the press ring are not results. */
fun showsResult(v: BedsideView): Boolean = when ((v.hero as? Hero.Value)?.mark) {
    StateGlyph.DISPLAY_TICK, StateGlyph.SOUND_WAVE, StateGlyph.OUTLINED_ARROW, StateGlyph.CROSS -> true
    else -> false
}

/**
 * In the demo a result leaves in the same frame as its "Simulated result" label, rather than fading out after it, so
 * no frame shows a result glyph without the label.
 */
fun leavesAtOnce(prev: BedsideView, demo: Boolean) = demo && showsResult(prev)

/**
 * What is hidden from the very frame it starts to leave, before its exit's first frame: everything as chup begins
 * (entering chup is instant, P1-03), and in the demo a result, whose "Simulated result" label goes in that frame.
 */
fun goneAtOnce(leaving: BedsideView, target: BedsideView, demo: Boolean) = target.clock == ClockSize.NONE || leavesAtOnce(leaving, demo)

/**
 * P1-05 with P1-08: from Sending on the receipt's row (and upright in the demo, the line for "Simulated result") is
 * kept, but only once the plan's rows have faded out. The two never take room together, so the value's box changes
 * once, after the fade, and never shrinks on the way.
 */
fun keepsReceiptRow(v: BedsideView, planRowsShown: Boolean) = v.reserve.receipt && !planRowsShown

/**
 * How long a new centre waits for the old one to fade out (P1-04): its draw-in, its tint and its words start that
 * much later, so none of them runs while the centre is still invisible.
 */
fun throughDelay(prev: BedsideView, now: BedsideView) = if (heroKey(prev) != heroKey(now)) PakkaMotion.GAP_MS else 0

/**
 * A glyph, a chip or a colour appears in its final frame, with no draw-in or tint: when animations are off, and when
 * the state was already on screen before ([shownBefore]: the phone turned on its side, or the overlay closed), since a
 * draw-on means the evidence just arrived (one meaning per motion).
 */
fun startsFinished(animationsOn: Boolean, shownBefore: Boolean) = !animationsOn || shownBefore

/**
 * The tone a value's colour starts from when its block first appears: the plain colour, so a value that comes back in
 * a new centre with its result (another device was sent in between) still turns green after its tick, as it would in
 * the same centre (P1-07).
 */
fun tintFrom(tone: Tone, animationsOn: Boolean, shownBefore: Boolean) = if (startsFinished(animationsOn, shownBefore)) tone else Tone.NORMAL

/**
 * What has appeared while the current state is on screen, so a glyph, a tint or a chip animates only the first time
 * it appears for that state. Built again for the same state (turned on its side, or back from the overlay) it starts
 * finished ([startsFinished]). States are told apart by instance, not by value: the runner makes a new state for each
 * event, so a second reading of 26 is news. Things are told apart by value, so a centre fading out and the one fading
 * in never share an entry.
 */
class Appearances {
    private var state: Any? = null
    private val seen = HashSet<Any>()

    /** True the first time [what] appears while [state] is on screen; asked each time it is composed. */
    fun first(state: Any, what: Any): Boolean {
        if (this.state !== state) {
            this.state = state
            seen.clear()
        }
        return seen.add(what)
    }
}

/** The tick's frame fades in over this much before its stroke draws. */
const val TICK_FRAME_MS = 120

/** How long each result glyph takes to appear (P1-06). */
fun markMs(mark: StateGlyph?, night: Boolean): Int = when (mark) {
    null -> 0
    StateGlyph.DISPLAY_TICK -> TICK_FRAME_MS + if (night) PakkaMotion.DRAW_NIGHT_MS else PakkaMotion.DRAW_MS
    StateGlyph.SOUND_WAVE -> 350
    StateGlyph.CROSS -> if (night) 500 else 350
    else -> PakkaMotion.REVEAL_MS
}

/** The share of the tick's time its frame takes to fade in, before the stroke. */
fun tickFrameShare(night: Boolean) = TICK_FRAME_MS.toFloat() / markMs(StateGlyph.DISPLAY_TICK, night)

/**
 * P1-07: when a result's words start to appear. "Pakka" waits for the tick to finish drawing; the other results' words
 * come just after their glyph starts; everything else at once.
 */
fun captionDelay(tone: Tone, night: Boolean): Int = when (tone) {
    Tone.SUCCESS -> markMs(StateGlyph.DISPLAY_TICK, night)
    Tone.RESULT, Tone.FAULT -> 100
    Tone.NORMAL -> 0
}

/**
 * P1-07: when the value's colour starts to change. By day only a display reading turns green, as the tick finishes. At
 * night every result level takes the same orange-red (D-32) at once, so colour alone never says success.
 */
fun tintDelay(tone: Tone, night: Boolean): Int = if (tone == Tone.SUCCESS && !night) 300 else 0

/**
 * P2-10, D6: when the 'Phir se' pill starts to fade in on a failure: once the cross has drawn, even when the cross came
 * in a new centre ([PakkaMotion.GAP_MS] later). A request, so it fades in once and never pulses.
 */
fun retryDelay(night: Boolean) = PakkaMotion.GAP_MS + markMs(StateGlyph.CROSS, night)

/** P1-09: the read-back's chips in reading order, each a little after the last, at most four steps. */
fun staggerDelay(i: Int) = 200 + PakkaMotion.STAGGER_MS * minOf(i, 3)

/**
 * The Verified moment in ms after the state arrives: camera read, then the tick, then green, then the word. [through]:
 * the value comes back in a new centre, so everything waits for the old centre to fade out ([throughDelay]).
 */
data class VerifiedTimeline(
    val frameStart: Int,
    val frameEnd: Int,
    val tickStart: Int,
    val tickEnd: Int,
    val tintStart: Int,
    val tintEnd: Int,
    val wordStart: Int,
    val wordEnd: Int,
) {
    val end get() = maxOf(frameEnd, tickEnd, tintEnd, wordEnd)
}

fun verifiedTimeline(night: Boolean, through: Boolean = false): VerifiedTimeline {
    val at = if (through) PakkaMotion.GAP_MS else 0
    val mark = at + markMs(StateGlyph.DISPLAY_TICK, night)
    val frameEnd = at + Math.round(markMs(StateGlyph.DISPLAY_TICK, night) * tickFrameShare(night))
    val tint = at + tintDelay(Tone.SUCCESS, night)
    val word = at + captionDelay(Tone.SUCCESS, night)
    // By day "Pakka" also settles from 0.94 to full size as it fades in; at night it only fades.
    val wordMs = if (night) PakkaMotion.REVEAL_MS else maxOf(PakkaMotion.REVEAL_MS, PakkaMotion.SETTLE_MS)
    return VerifiedTimeline(at, frameEnd, frameEnd, mark, tint, tint + PakkaMotion.TINT_MS, word, word + wordMs)
}
