package app.pakka.ui.dock

import app.pakka.core.input.Pick
import app.pakka.core.input.TapOffer
import app.pakka.core.model.CommandIntent
import app.pakka.core.model.Plan
import app.pakka.core.model.Step
import app.pakka.demo.DemoMode
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * Dock design A, the bedside clock (D-31): a large clock while idle, the AC's last confirmed setting and the off-time
 * as small chips, and one round button that says what to do. While Pakka works, the clock shrinks and the device
 * being set takes the centre with its result glyph. Pure data, so each state is tested without a screen.
 */
data class BedsideView(
    val clock: ClockSize,
    val weekday: Boolean,
    val chips: List<Chip>,
    val hero: Hero,
    val caption: String?,
    val yes: Boolean,
    val tone: Tone,
    val receipt: Boolean,
    /** D3: the parent's own words while listening and thinking, one line under the button in place of "Boliye". */
    val words: String? = null,
    /**
     * Moves a step each minute ([burnInStep]) so nothing burns into an OLED panel: the idle clock, and any screen that
     * can stay up all day.
     */
    val burnIn: Boolean = clock == ClockSize.LARGE,
    /** Rows kept for what this state may gain next (motion plan P1-05). */
    val reserve: Reserve = Reserve(),
    /** D6: the amber 'Phir se' pill under a failure, which asks for the failed AC step again (read back, then a yes). */
    val retry: Boolean = false,
    /** One more line under the centre's words, in the text colour: what the parent can do now (D6, D10). */
    val hint: String? = null,
    /** D11: the "Sone ka time" tile on the day idle clock. */
    val bedtime: Boolean = false,
)

/**
 * Room a state keeps for what it may gain next, so a row fades in where it will sit and the value never moves or
 * shrinks when it arrives (motion plan P1-05). Space only: nothing is hidden or delayed.
 */
data class Reserve(
    /** The receipt row at the bottom: Sending and every result, so the receipt fades in under a still value. */
    val receipt: Boolean = false,
    /** One line at the size of "Pakka" for the result's words: Sending (empty) and every result. */
    val resultLine: Boolean = false,
    /** The "Haan" pill and its hint (two lines upright): the read-back keeps what the yes wait adds. */
    val yes: Boolean = false,
    /** An empty glyph-sized place beside the device, where Sending's IR arcs fade in: the read-back and the yes wait. */
    val mark: Boolean = false,
    /** The line under the listening button at the live words' largest size, so the button never moves (D3). */
    val words: Boolean = false,
)

enum class ClockSize { LARGE, SMALL, NONE }

/**
 * [RESULT] is a beep heard, a TV sound change, or sent; [SUCCESS] only for a display reading ("pakka", UI-UX §2
 * principle 2); [FAULT] a failure. Everything else, questions included, is [NORMAL].
 */
enum class Tone { NORMAL, RESULT, SUCCESS, FAULT }

enum class ChipIcon { AC, TV, FAN, MOON, CLOCK }

/** A small status pill. [hour]: where the clock icon's hand points. */
data class Chip(val icon: ChipIcon, val text: String, val off: Boolean = false, val hour: Int = 12)

/** The round button: waiting for a press, listening (the mic is open), or thinking (the mic has closed). */
enum class MicState { WAITING, LISTENING, THINKING }

sealed interface Hero {
    data class Mic(val state: MicState) : Hero

    /**
     * The device being set: its [value] (a temperature or a fan speed), "band" when [off], else its [label] (a TV
     * step such as "awaaz kam"), and the result glyph [mark] once there is one.
     */
    data class Value(
        val device: DeviceGlyph,
        val value: Int?,
        val mark: StateGlyph?,
        val off: Boolean = false,
        val label: String? = null,
    ) : Hero

    data class Qr(val text: String) : Hero

    /**
     * D10: the [device] and the [value] it will be sent again, inside a ring that counts down from [fromMs] to [untilMs]
     * (the resend), so the parent sees how long a press can still stop it.
     */
    data class Countdown(val device: DeviceGlyph, val value: Int, val fromMs: Long, val untilMs: Long) : Hero

    /** D5: the devices set up, as pictures to tap after a second miss. */
    data class Pick(val choices: List<app.pakka.core.input.Pick>) : Hero

    data object None : Hero
}

/** The dock's few words, from the copy deck (UI-UX §5): "dabaiye" is the only verb for the button. */
object BedsideCopy {
    const val PRESS_THEN_SPEAK = "Dabaiye, phir boliye"
    const val SPEAK = "Boliye"
    const val YES = "Haan"
    const val YES_HINT = "Haan ho to button phir dabaiye"
    const val PAKKA = "Pakka"
    const val SENT = "Bheja hai"

    /** After 'AC badal gaya': the parent's word, not a beep or a reading. */
    const val SEEN = "Aapne dekh liya" // Draft: Hindi review

    /** On a failure, under 'Phir se': the parent saw the AC change anyway. */
    const val CHANGED = "AC badal gaya" // Draft: Hindi review

    /** FR-TV-3 checks a TV command by its sound changing; a draft line for a Hindi speaker to confirm (§5.4). */
    const val TV_SOUND = "TV ki awaaz badli"
    const val SETUP = "Abhi setup baaki hai"
    const val OFF = "band"
    const val ON = "chalu"
    const val SLEEP = "sone wala"
    const val LOUDER = "awaaz zyada"
    const val QUIETER = "awaaz kam"
    const val FIX = "theek"

    /** D6: the pill on a failure, and the line under it (no number: a failure shows none). */
    const val AGAIN = "Phir se" // Draft: Hindi review
    const val REMOTE = "Remote se kar lijiye" // Draft: Hindi review

    /** Under "Haan": not this, say it again (Back does the same). */
    const val SAY_AGAIN = "Phir boliye" // Draft: Hindi review

    /** D10: the power is back and the AC will run again ("chalega": nothing has seen it run yet), and how to stop it. */
    const val POWER_BACK = "Bijli aayi · AC wapas chalega" // Draft: Hindi review
    const val STOP_HINT = "Rokna ho to dabaiye" // Draft: Hindi review

    /** D11: the bedtime tile on the idle dock, 20:00 to 22:00 when switched on. */
    const val BEDTIME = "Sone ka time" // Draft: Hindi review

    /** D5: over the pictures. "Chhuiye" is for the screen; "dabaiye" stays the button's only verb. */
    const val PICK = "Tasveer chhuiye" // Draft: Hindi review

    /** Monday first, as [DayOfWeek.getValue] counts. */
    val WEEKDAYS = listOf("Somvar", "Mangalvar", "Budhvar", "Guruvar", "Shukravar", "Shanivar", "Ravivar")

    /** Favourite channel slots 1 to 5, as the parent says them ("pehla channel"). */
    val SLOTS = listOf("pehla", "doosra", "teesra", "chautha", "paanchva")

    fun weekday(d: DayOfWeek) = WEEKDAYS[d.value - 1]

    fun channel(slot: Int) = (SLOTS.getOrNull(slot - 1) ?: "$slot") + " channel"

    fun beeped(d: DeviceGlyph) = when (d) {
        DeviceGlyph.FAN -> "Pankhe ne beep kiya"
        DeviceGlyph.TV -> TV_SOUND
        else -> "AC ne beep kiya"
    }

    fun noAnswer(d: DeviceGlyph) = when (d) {
        DeviceGlyph.TV -> "TV ne jawab nahi diya"
        DeviceGlyph.FAN -> "Pankhe ne jawab nahi diya"
        DeviceGlyph.PHONE_WRENCH -> "Jawab nahi diya"
        else -> "AC ne jawab nahi diya"
    }

    /** "4 baje band", or "12:37 baje band" off the hour. */
    fun offAt(hour: Int, minute: Int) = (if (minute == 0) "$hour" else "$hour:${minute.toString().padStart(2, '0')}") + " baje band"

    fun offAt(epochMs: Long, zone: ZoneId): String {
        val t = Instant.ofEpochMilli(epochMs).atZone(zone)
        return offAt(hour12(t.hour), t.minute)
    }

    /** D5: a picture's name, under it and for screen readers: AC, Pankha, TV. */
    fun pickName(p: Pick) = deviceName(pickGlyph(p))

    /** A device's name for screen readers. */
    fun deviceName(d: DeviceGlyph) = when (d) {
        DeviceGlyph.TV -> "TV"
        DeviceGlyph.FAN -> "Pankha"
        DeviceGlyph.PHONE_WRENCH -> "Phone"
        else -> "AC"
    }
}

/** "4:42": 12-hour, no am or pm (the dim colours say it is night). */
fun clockText(epochMs: Long, zone: ZoneId): String {
    val t = Instant.ofEpochMilli(epochMs).atZone(zone)
    return "${hour12(t.hour)}:${t.minute.toString().padStart(2, '0')}"
}

/** "Shanivar, 19". */
fun dateText(epochMs: Long, zone: ZoneId): String {
    val d = Instant.ofEpochMilli(epochMs).atZone(zone)
    return "${BedsideCopy.weekday(d.dayOfWeek)}, ${d.dayOfMonth}"
}

fun hour12(h: Int) = if (h % 12 == 0) 12 else h % 12

/**
 * Burn-in shift for the all-day clock on an OLED panel: one of nine positions, a new one each minute, in steps of
 * [BURN_IN_STEP_MM]. Returns (x, y) in steps, each -1, 0 or 1.
 */
fun burnInStep(minuteOfEpoch: Long): Pair<Int, Int> = BURN_IN[Math.floorMod(minuteOfEpoch, 9L).toInt()]

const val BURN_IN_STEP_MM = 1.2f

private val BURN_IN = listOf(0 to 0, 1 to 0, 1 to 1, 0 to 1, -1 to 1, -1 to 0, -1 to -1, 0 to -1, 1 to -1)

/** Design A for one state. [render] still decides which states show the receipt. */
fun bedside(s: DockUiState, night: Boolean, zone: ZoneId): BedsideView {
    val receipt = render(s, night, zone).receipt
    // Sending and the results keep the same rows, so the value's box is the same when the result arrives.
    val resultRows = Reserve(receipt = true, resultLine = true)
    fun active(hero: Hero, caption: String?, tone: Tone = Tone.NORMAL, reserve: Reserve = resultRows) =
        BedsideView(ClockSize.SMALL, weekday = false, emptyList(), hero, caption, yes = false, tone, receipt, reserve = reserve)
    return when (s) {
        is DockUiState.IdleDay -> BedsideView(
            ClockSize.LARGE, weekday = true, idleChips(s.setpoint, s.acOff, s.offAtMs, zone),
            Hero.Mic(MicState.WAITING), BedsideCopy.PRESS_THEN_SPEAK, yes = false, Tone.NORMAL, receipt = false,
            bedtime = s.bedtime,
        )
        // Night: nothing bright, no button, no words; a press still works (the whole screen is the button).
        is DockUiState.IdleNight -> BedsideView(
            ClockSize.LARGE, weekday = false, idleChips(s.setpoint, s.acOff, s.offAtMs, zone),
            Hero.None, null, yes = false, Tone.NORMAL, receipt = false,
        )
        // "Boliye" until the first word is heard; then the words, which stay while the request is worked out (D3).
        is DockUiState.Listening -> (
            if (s.segments > 0) active(Hero.Mic(MicState.LISTENING), BedsideCopy.SPEAK.takeIf { s.words == null }, reserve = Reserve(words = true))
            else active(Hero.Mic(MicState.THINKING), null, reserve = Reserve(words = true))
            ).copy(words = s.words)
        is DockUiState.ReadBack -> plan(s.plan, yes = false, zone)
        is DockUiState.WaitingYes -> plan(s.plan, yes = true, zone)
        is DockUiState.Sending -> active(
            Hero.Value(if (s.device == DeviceGlyph.AC_OFF) DeviceGlyph.AC else s.device, s.target, StateGlyph.IR_ARCS, off = s.device == DeviceGlyph.AC_OFF),
            null,
        )
        // An off's results draw "band" under the AC, as its Sending did, so the hero doesn't move when the result comes.
        is DockUiState.Acknowledged -> if (s.device == DeviceGlyph.AC_OFF) {
            active(Hero.Value(DeviceGlyph.AC, null, StateGlyph.SOUND_WAVE, off = true), BedsideCopy.beeped(DeviceGlyph.AC), Tone.RESULT)
        } else {
            active(
                Hero.Value(s.device, s.value.takeIf { s.device != DeviceGlyph.TV }, StateGlyph.SOUND_WAVE),
                BedsideCopy.beeped(s.device),
                Tone.RESULT,
            )
        }
        is DockUiState.Verified -> active(Hero.Value(DeviceGlyph.AC, s.value, StateGlyph.DISPLAY_TICK), BedsideCopy.PAKKA, Tone.SUCCESS)
        is DockUiState.SentUnconfirmed -> if (s.device == DeviceGlyph.AC_OFF) {
            active(Hero.Value(DeviceGlyph.AC, null, StateGlyph.OUTLINED_ARROW, off = true), if (s.seen) BedsideCopy.SEEN else BedsideCopy.SENT, Tone.RESULT)
        } else {
            active(Hero.Value(s.device, s.level, StateGlyph.OUTLINED_ARROW), if (s.seen) BedsideCopy.SEEN else BedsideCopy.SENT, Tone.RESULT)
        }
        // D6: still the cross, the fault colour and no number; 'Phir se' asks again, the remote line says what else works.
        is DockUiState.Failed -> active(Hero.Value(s.device, null, StateGlyph.CROSS), BedsideCopy.noAnswer(s.device), Tone.FAULT)
            .copy(retry = true, hint = BedsideCopy.REMOTE)
        // D5: a question, not a result: no receipt, no number, nothing kept for a result's words.
        is DockUiState.Picking -> active(Hero.Pick(s.choices), BedsideCopy.PICK, reserve = Reserve())
        // D10: not a result, so the normal tone and no receipt; a press anywhere stops the resend.
        is DockUiState.PowerBack -> BedsideView(
            ClockSize.SMALL, weekday = false, emptyList(),
            Hero.Countdown(DeviceGlyph.AC, s.setpoint, s.shownAtMs, s.resendAtMs), BedsideCopy.POWER_BACK,
            yes = false, Tone.NORMAL, receipt = false, hint = BedsideCopy.STOP_HINT,
        )
        DockUiState.Chup -> BedsideView(ClockSize.NONE, weekday = false, emptyList(), Hero.None, null, yes = false, Tone.NORMAL, receipt = false)
        // While nothing is set up this is the daytime idle dock (D9), up all day, so it moves like the idle clock.
        is DockUiState.SetupNeeded -> active(s.qr?.let { Hero.Qr(it) } ?: Hero.Value(DeviceGlyph.PHONE_WRENCH, null, null), BedsideCopy.SETUP, reserve = Reserve())
            .copy(burnIn = true)
    }
}

/**
 * D10: the share of the countdown ring still to run at [nowMs]: whole seconds left (a part second counts as one) over
 * the window from [fromMs] to [untilMs], from 1 to 0. It changes once a second, so the ring needs no animation and
 * reads the same with animations off. 0 when the window is empty.
 */
fun countdownLeft(nowMs: Long, fromMs: Long, untilMs: Long): Float {
    val span = untilMs - fromMs
    if (span <= 0) return 0f
    val left = Math.ceil((untilMs - nowMs).coerceAtLeast(0L) / 1_000.0) * 1_000.0
    return (left / span).toFloat().coerceIn(0f, 1f)
}

/**
 * D11: the bedtime tile shows when it is switched [on], something it would run is set up ([canRun]), it is not night
 * (D-31: no button and no words at night idle), and a press with no words would already offer the bedtime routine
 * ([TapOffer], from the family's [eveningFrom]). With the defaults that is 20:00 to 22:00.
 */
fun bedtimeTileShown(on: Boolean, canRun: Boolean, night: Boolean, local: LocalTime, eveningFrom: LocalTime) =
    on && canRun && !night && TapOffer.forTime(local, eveningFrom) == CommandIntent.ROUTINE_SLEEP

/** D5: the glyph a picture shows. */
fun pickGlyph(p: Pick) = when (p) {
    Pick.AC -> DeviceGlyph.AC
    Pick.FAN -> DeviceGlyph.FAN
    Pick.TV -> DeviceGlyph.TV
}

/** Idle chips: the AC's last confirmed setpoint, or "band" once it confirmed an off; then a pending off-time. */
fun idleChips(setpoint: Int?, acOff: Boolean, offAtMs: Long?, zone: ZoneId): List<Chip> = buildList {
    when {
        acOff -> add(Chip(ChipIcon.AC, BedsideCopy.OFF, off = true))
        setpoint != null -> add(Chip(ChipIcon.AC, "$setpoint°"))
    }
    if (!acOff && offAtMs != null) add(offChip(offAtMs, zone, ac = setpoint == null))
}

/** The off-time chip: a clock after the AC's own chip, or the AC itself when nothing before it names the AC. */
private fun offChip(atMs: Long, zone: ZoneId, ac: Boolean) =
    if (ac) Chip(ChipIcon.AC, BedsideCopy.offAt(atMs, zone))
    else Chip(ChipIcon.CLOCK, BedsideCopy.offAt(atMs, zone), hour = hour12(Instant.ofEpochMilli(atMs).atZone(zone).hour))

/** One plan step as the dock shows it: the device, then a value, "band", or a short label. */
private data class Shown(val device: DeviceGlyph, val value: Int? = null, val off: Boolean = false, val label: String? = null)

private fun shown(step: Step): Shown? = when (step) {
    is Step.AcSet -> Shown(DeviceGlyph.AC, step.target.tempC.takeIf { step.target.power }, off = !step.target.power)
    is Step.AcOffAt -> null
    is Step.FanSpeed -> Shown(DeviceGlyph.FAN, step.level)
    is Step.FanPower -> Shown(DeviceGlyph.FAN, off = !step.on, label = BedsideCopy.ON.takeIf { step.on })
    is Step.TvPower -> Shown(DeviceGlyph.TV, off = !step.on, label = BedsideCopy.ON.takeIf { step.on })
    is Step.TvVolume -> Shown(DeviceGlyph.TV, label = if (step.up) BedsideCopy.LOUDER else BedsideCopy.QUIETER)
    is Step.TvFav -> Shown(DeviceGlyph.TV, label = BedsideCopy.channel(step.slot))
    Step.TvFix -> Shown(DeviceGlyph.TV, label = BedsideCopy.FIX)
}

private fun chipIcon(d: DeviceGlyph) = when (d) {
    DeviceGlyph.TV -> ChipIcon.TV
    DeviceGlyph.FAN -> ChipIcon.FAN
    else -> ChipIcon.AC
}

/**
 * The read-back and the yes wait: the AC (or the plan's first device) in the centre, every other step as a chip in
 * plan order, "sone wala" after the AC, and the off-time to the minute.
 */
private fun plan(p: Plan, yes: Boolean, zone: ZoneId): BedsideView {
    val steps = p.steps
    val heroStep = steps.firstOrNull { it is Step.AcSet } ?: steps.firstOrNull { it !is Step.AcOffAt }
    val offAt = steps.filterIsInstance<Step.AcOffAt>().lastOrNull()
    val hero: Hero = when {
        heroStep != null -> shown(heroStep)!!.let { Hero.Value(it.device, it.value, null, it.off, it.label) }
        // Only an off-time ("4 baje AC band karna"): the AC, with the time as its label.
        offAt != null -> Hero.Value(DeviceGlyph.AC, null, null, label = BedsideCopy.offAt(offAt.atEpochMs, zone))
        else -> Hero.None
    }
    val chips = buildList {
        for (step in steps) {
            if (step !== heroStep) {
                val d = shown(step) ?: continue
                add(Chip(chipIcon(d.device), if (d.off) BedsideCopy.OFF else d.value?.toString() ?: d.label.orEmpty(), off = d.off))
            }
            if (step is Step.AcSet && step.target.power && step.target.sleep) add(Chip(ChipIcon.MOON, BedsideCopy.SLEEP))
        }
        if (offAt != null && heroStep != null) add(offChip(offAt.atEpochMs, zone, ac = heroStep !is Step.AcSet))
    }
    return BedsideView(
        ClockSize.SMALL, weekday = false, chips, hero,
        if (yes) BedsideCopy.YES_HINT else null, yes, Tone.NORMAL, receipt = false,
        reserve = Reserve(yes = true, mark = true),
    )
}

/**
 * Sizes for [BedsideDock] in millimetres, kept here so the layout can be checked without a screen (BedsideTest).
 * Normal text takes [LINE] times its size in height; the clock and the value use a 1 em line box instead.
 */
object BedsideSizes {
    /** Mukta's line box per em: hhea ascent 1130 plus descent 532, per 1000 units. */
    const val LINE = 1.662f

    /** The widest 12-hour time, "10:00", is 2.35 em in Mukta Medium. */
    const val CLOCK_WIDTH_EM = 2.4f
    const val CLOCK_MIN_MM = 10f
    const val CLOCK_MAX_PORTRAIT_MM = 34f
    const val CLOCK_MAX_LANDSCAPE_MM = 40f
    const val SMALL_CLOCK_MM = 7f
    const val WEEKDAY_MM = 5f
    const val CAPTION_MM = 5.5f
    const val GAP_MM = 4f
    const val DISC_MM = 26f
    const val DISC_ACTIVE_MM = 34f
    /** The result mark (S7-7): 18 mm where the box allows, capped at 22% of the box, so a short box keeps about 13. */
    const val GLYPH_MM = 18f
    const val VALUE_MAX_MM = 36f

    const val CHIP_TEXT_MM = 4.6f
    const val CHIP_ICON_MM = 5.5f
    const val CHIP_PAD_X_MM = 2.4f
    const val CHIP_PAD_Y_MM = 1.2f
    const val CHIP_GAP_MM = 2f
    const val CHIP_ROW_MM = 2 * CHIP_PAD_Y_MM + CHIP_TEXT_MM * LINE

    /** The "Haan" pill (green by day, dim red at night): its word, its padding above and below, and so its height. */
    const val YES_TEXT_MM = 7f
    const val YES_PAD_Y_MM = 2.5f
    const val YES_PILL_MM = 2 * YES_PAD_Y_MM + YES_TEXT_MM * LINE

    /** A chip's width: padding, icon, gap and the text at Mukta's own advance widths (the border is drawn inside). */
    fun chipWidthMm(c: Chip) =
        2 * CHIP_PAD_X_MM + CHIP_ICON_MM + if (c.text.isEmpty()) 0f else 1.5f + widthEm(c.text, semibold = false) * CHIP_TEXT_MM + FIT_SLACK_MM

    /** How many rows [chips] wrap to across [wMm], as FlowRow wraps them. */
    fun chipRows(chips: List<Chip>, wMm: Float): Int {
        if (chips.isEmpty()) return 0
        var rows = 1
        var x = 0f
        for (c in chips) {
            val w = chipWidthMm(c)
            x = if (x == 0f) w else if (x + CHIP_GAP_MM + w <= wMm) x + CHIP_GAP_MM + w else { rows++; w }
        }
        return rows
    }

    fun chipsHeightMm(chips: List<Chip>, wMm: Float): Float {
        val rows = chipRows(chips, wMm)
        return if (rows == 0) 0f else rows * CHIP_ROW_MM + (rows - 1) * CHIP_GAP_MM
    }

    fun captionHeightMm(sizeMm: Float = CAPTION_MM) = sizeMm * LINE

    /** "Pakka" is larger than the other result words. */
    const val PAKKA_MM = 9f

    /** The gap above a line of words under the centre. */
    const val CAPTION_GAP_MM = 3f

    /** The receipt's text and icons, and the row it takes with its gap above (D12). */
    const val RECEIPT_TEXT_MM = 4.2f
    const val RECEIPT_ROW_MM = 2f + RECEIPT_TEXT_MM * LINE


    /** The demo pill's words, the gap between them and its padding at each side (the border is drawn inside). */
    const val DEMO_PILL_TEXT_MM = 4f
    const val DEMO_PILL_GAP_MM = 2f
    const val DEMO_PILL_PAD_X_MM = 3f

    /** The demo pill's width on one line: "Demo" in Semibold, then [words] in Regular, at Mukta's own advance widths. */
    fun demoPillWidthMm(words: List<String>): Float {
        val em = widthEm(DemoMode.DEMO, semibold = true) + words.sumOf { widthEm(it, semibold = false).toDouble() }.toFloat()
        return em * DEMO_PILL_TEXT_MM + words.size * DEMO_PILL_GAP_MM + 2 * DEMO_PILL_PAD_X_MM + FIT_SLACK_MM
    }

    /** The line kept for a result's words, at the size of "Pakka" (P1-05). */
    fun resultLineMm() = CAPTION_GAP_MM + captionHeightMm(PAKKA_MM)

    /** S7-7: the words of a beep or a send, larger than other lines but never as large as "Pakka". */
    const val RESULT_WORDS_MAX_MM = 7.5f

    /**
     * A beep's or a send's words ("AC ne beep kiya", "Bheja hai") on one line across [wMm]: the size that fills the
     * value's share of the width, at most [RESULT_WORDS_MAX_MM], never below [CAPTION_MM] (a longer line wraps).
     */
    fun resultWordsMm(text: String, wMm: Float): Float {
        val em = widthEm(text, semibold = true)
        return if (em == 0f) RESULT_WORDS_MAX_MM else (wMm * VALUE_WIDTH_SHARE / em).coerceIn(CAPTION_MM, RESULT_WORDS_MAX_MM)
    }

    /** S7-4: upright in the demo, the "Simulated result" line under the result's words, kept from Sending on. */
    fun demoResultLineMm() = 1.5f + CAPTION_MM * LINE

    /** Upright, the "Haan" pill, its hint, which wraps to two lines (P1-05), and the 'Phir boliye' pill under them. */
    fun yesBlockMm() = GAP_MM + YES_PILL_MM + CAPTION_GAP_MM + 2 * captionHeightMm() + CAPTION_GAP_MM + SAY_AGAIN_MM

    /** The 'Phir boliye' pill: caption-size words in a thin outline, at least 48 dp tall with its padding. */
    const val SAY_AGAIN_PAD_Y_MM = 2.5f
    const val SAY_AGAIN_MM = 2 * SAY_AGAIN_PAD_Y_MM + CAPTION_MM * LINE

    /** D6: the 'Phir se' pill: its word, its glyph, its padding, and so its height (about 19 mm) and width (about 45 mm). */
    const val RETRY_TEXT_MM = 8f
    const val RETRY_GLYPH_MM = 7f
    const val RETRY_PAD_X_MM = 6f
    const val RETRY_PAD_Y_MM = 3f
    const val RETRY_GAP_MM = 2f
    const val RETRY_PILL_MM = 2 * RETRY_PAD_Y_MM + RETRY_TEXT_MM * LINE

    fun retryPillWidthMm() =
        2 * RETRY_PAD_X_MM + RETRY_GLYPH_MM + RETRY_GAP_MM + widthEm(BedsideCopy.AGAIN, semibold = true) * RETRY_TEXT_MM + FIT_SLACK_MM

    /** The hint line (D6, D10): a small gap, then one line at the caption's size. */
    const val HINT_GAP_MM = 2f

    fun hintMm() = HINT_GAP_MM + captionHeightMm()

    /**
     * D5: one picture's width and height in a box [wMm] by [hMm]: upright a column of [n], each the full width and
     * at most 40 mm tall; on its side a row across the width, each at most 50 mm wide and the box's full height.
     */
    fun pickTileMm(n: Int, wMm: Float, hMm: Float, portrait: Boolean): Pair<Float, Float> {
        val k = n.coerceAtLeast(1)
        return if (portrait) wMm to minOf(PICK_UP_MAX_MM, (hMm - (k - 1) * GAP_MM) / k).coerceAtLeast(0f)
        else minOf(PICK_SIDE_MAX_MM, (wMm - (k - 1) * GAP_MM) / k).coerceAtLeast(0f) to hMm
    }

    const val PICK_UP_MAX_MM = 40f
    const val PICK_SIDE_MAX_MM = 50f

    /** D5: the device glyph in a picture [wMm] by [hMm], and its name under it. */
    fun pickGlyphMm(wMm: Float, hMm: Float) = minOf(18f, 0.5f * hMm, 0.4f * wMm)

    fun pickLabelMm(hMm: Float) = minOf(6f, 0.25f * hMm)

    /**
     * D5 on its side: the row above the pictures, with the small clock and the words. With the gap under it, it keeps the
     * pictures below the top corners, where a 3 s hold opens Settings (O2).
     */
    fun pickTopRowMm() = maxOf(SMALL_CLOCK_MM, captionHeightMm())

    /** The line under the listening button, at the live words' largest size (P1-05, D3). */
    fun wordsLineMm() = CAPTION_GAP_MM + LIVE_MAX_MM * LINE

    /** The round button: [DISC_MM] while waiting, larger while listening, never wider or taller than its box. */
    fun discMm(state: MicState, wMm: Float, hMm: Float) =
        minOf(if (state == MicState.WAITING) DISC_MM else DISC_ACTIVE_MM, wMm * 0.55f, hMm).coerceAtLeast(0f)

    /**
     * The large idle clock in a column [wMm] by [hMm]: as wide as the longest time allows, leaving room below for the
     * weekday, the chips and, upright by day, the button and its words.
     */
    fun idleClockMm(v: BedsideView, wMm: Float, hMm: Float, maxMm: Float, buttonMm: Float?, tileMm: Float = 0f): Float {
        val below = (if (v.weekday) WEEKDAY_MM * LINE else 0f) +
            (if (v.chips.isEmpty()) 0f else GAP_MM + chipsHeightMm(v.chips, wMm)) +
            (if (tileMm > 0f) GAP_MM + tileMm else 0f) +
            (if (buttonMm == null) 0f else 2 * GAP_MM + buttonMm + 3f + captionHeightMm())
        return minOf(wMm / CLOCK_WIDTH_EM, maxMm, hMm - below).coerceAtLeast(CLOCK_MIN_MM)
    }

    /** D11: the bedtime tile: its words, moon and padding, and so its height (about 12.3 mm) and width (about 43 mm). */
    const val TILE_TEXT_MM = 5f
    const val TILE_ICON_MM = 6f
    const val TILE_PAD_X_MM = 4f
    const val TILE_PAD_Y_MM = 2f
    const val TILE_GAP_MM = 1.5f
    const val TILE_MM = 2 * TILE_PAD_Y_MM + TILE_TEXT_MM * LINE

    fun tileWidthMm() = 2 * TILE_PAD_X_MM + TILE_ICON_MM + TILE_GAP_MM + widthEm(BedsideCopy.BEDTIME, semibold = false) * TILE_TEXT_MM + FIT_SLACK_MM

    /** D11 on its side by day: the gap above the tile, under the button's words. */
    const val TILE_ABOVE_MM = 3f

    /**
     * The button on its side, in the right half [colW] by [hMm], above its words (3 mm and a line) and, with the
     * bedtime [tile], the tile and the gap above it.
     */
    fun sideDiscMm(state: MicState, colW: Float, hMm: Float, tile: Boolean) =
        discMm(state, colW, hMm - 3f - captionHeightMm() - if (tile) TILE_ABOVE_MM + TILE_MM else 0f)

    /** The text under a device glyph: "26°", "band", or a label such as "awaaz kam"; null for the glyph alone. */
    fun valueText(h: Hero.Value): String? = when {
        h.off -> BedsideCopy.OFF
        h.value != null -> if (h.device == DeviceGlyph.AC) "${h.value}°" else "${h.value}"
        else -> h.label
    }

    /** Width in em, on the safe side: digits 0.6 em, the degree sign 0.4, other characters 0.58. */
    fun textWidthEm(t: String) = widthEm(t, semibold = true)

    /** The width of [t] in em, from Mukta's own advance widths; a character outside the table counts as 0.6 em. */
    fun widthEm(t: String, semibold: Boolean): Float = t.sumOf { c ->
        when (c) {
            in ' '..'~' -> (if (semibold) SEMIBOLD_ADVANCE else REGULAR_ADVANCE)[c - ' ']
            '°' -> if (semibold) 397 else 391
            else -> 600
        }
    } / 1000f

    /** Room left over in a width estimate, so a pixel of rounding never wraps a row the estimate kept. */
    private const val FIT_SLACK_MM = 0.3f

    /** Mukta Regular advance widths in 1/1000 em for the characters space to "~" (from the font file). */
    private val REGULAR_ADVANCE = intArrayOf(
        222, 247, 324, 620, 530, 820, 658, 185, 301, 301, 342, 562, 214, 280, 211, 375,
        575, 364, 483, 490, 536, 517, 524, 495, 505, 517, 223, 219, 496, 463, 496, 437,
        965, 590, 537, 559, 642, 501, 485, 618, 642, 251, 269, 576, 456, 811, 672, 686,
        523, 682, 537, 505, 501, 640, 574, 859, 545, 523, 511, 301, 331, 301, 516, 366,
        210, 489, 540, 442, 536, 504, 332, 541, 540, 246, 246, 467, 230, 824, 534, 538,
        531, 536, 372, 407, 364, 539, 463, 712, 448, 461, 411, 326, 219, 326, 586,
    )
    /** Mukta Semibold advance widths in 1/1000 em for the characters space to "~" (from the font file). */
    private val SEMIBOLD_ADVANCE = intArrayOf(
        228, 257, 351, 618, 545, 809, 675, 195, 306, 306, 362, 557, 230, 280, 226, 370,
        585, 394, 488, 496, 551, 525, 539, 495, 515, 532, 238, 235, 486, 453, 486, 439,
        965, 618, 559, 566, 650, 512, 493, 627, 648, 267, 283, 600, 464, 826, 671, 698,
        548, 696, 560, 526, 506, 654, 599, 861, 599, 566, 528, 298, 318, 298, 510, 371,
        213, 500, 558, 455, 554, 514, 357, 558, 560, 266, 263, 507, 249, 844, 554, 552,
        550, 554, 384, 425, 376, 554, 492, 743, 491, 500, 416, 325, 234, 325, 580,
    )


    /** The glyph row above the value text: smaller when the box is short. */
    fun glyphMm(text: String?, wMm: Float, hMm: Float) =
        if (text == null) minOf(26f, hMm, wMm * 0.4f) else minOf(GLYPH_MM, hMm * 0.22f)

    /** The value text in a box [wMm] by [hMm] (1 em line box), under a glyph row [glyphMm] tall and a 2 mm gap. */
    fun valueTextMm(text: String, wMm: Float, hMm: Float, glyphMm: Float) =
        minOf(wMm * VALUE_WIDTH_SHARE / textWidthEm(text), VALUE_MAX_MM, hMm - glyphMm - 2f).coerceAtLeast(0f)

    /** A value fills at most this share of its width, so it never touches the edges. */
    private const val VALUE_WIDTH_SHARE = 0.92f

    /** The live words (D3): one line, 9 mm at most, shrinking to 6 mm. */
    const val LIVE_MAX_MM = 9f
    const val LIVE_MIN_MM = 6f

    /**
     * The live words on one line across [wMm]: the size that fills [VALUE_WIDTH_SHARE] of the width, at most
     * [LIVE_MAX_MM]; if even [LIVE_MIN_MM] is too wide, the oldest words go behind "… " until the line fits.
     */
    fun liveLine(text: String, wMm: Float): Pair<String, Float> {
        val room = wMm * VALUE_WIDTH_SHARE
        val em = widthEm(text, semibold = true)
        val size = if (em == 0f) LIVE_MAX_MM else minOf(LIVE_MAX_MM, room / em)
        if (size >= LIVE_MIN_MM) return text to size
        val words = text.split(' ').filter { it.isNotEmpty() }
        for (k in 1 until words.size) {
            val line = "… " + words.drop(k).joinToString(" ")
            if (widthEm(line, semibold = true) * LIVE_MIN_MM <= room) return line to LIVE_MIN_MM
        }
        return words.lastOrNull().orEmpty() to LIVE_MIN_MM
    }
}
