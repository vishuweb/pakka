package app.pakka.ui.dock

import app.pakka.core.model.Plan
import app.pakka.core.model.Step
import java.time.Instant
import java.time.ZoneId

enum class DeviceGlyph { AC, AC_OFF, TV, FAN, PHONE_WRENCH }

/** [RETRY]: the circular arrow on the 'Phir se' pill (D6), a request, not a result. */
enum class StateGlyph { MIC, BUTTON_RING, IR_ARCS, SOUND_WAVE, DISPLAY_TICK, OUTLINED_ARROW, CROSS, RETRY }

/** One device in the left rail with its modifiers: an off-bar, fan pips, a moon, an off-time clock. */
data class RailItem(
    val device: DeviceGlyph,
    val off: Boolean = false,
    val pips: Int? = null,
    val moon: Boolean = false,
    val clockHour: Int? = null,
)

sealed interface Centre {
    /** [idle]: the idle tone (not confirmed yet, or night idle). */
    data class Digits(val value: Int, val idle: Boolean) : Centre
    data class ListenBar(val segments: Int) : Centre
    data class Pips(val level: Int) : Centre
    data object Cross : Centre
    data class Qr(val text: String) : Centre
    data object Empty : Centre
}

/** What the dock draws for one state. [voice] is the copy-deck line the state plays (UI-UX §5.2), if any. */
data class DockView(
    val rail: List<RailItem>,
    val state: StateGlyph?,
    val centre: Centre,
    val receipt: Boolean,
    val voice: String?,
)

/** UI-UX §7: the §4.2 table as a pure function. */
fun render(s: DockUiState, night: Boolean, zone: ZoneId): DockView = when (s) {
    is DockUiState.IdleDay -> DockView(listOf(RailItem(DeviceGlyph.AC)), null, digits(s.setpoint, idle = false), false, null)
    is DockUiState.IdleNight -> DockView(
        listOf(RailItem(if (s.acOff) DeviceGlyph.AC_OFF else DeviceGlyph.AC, moon = true)),
        null,
        if (s.acOff) Centre.Empty else digits(s.setpoint, idle = true),
        false,
        null,
    )
    is DockUiState.Listening -> DockView(emptyList(), StateGlyph.MIC, Centre.ListenBar(s.segments.coerceIn(0, 4)), false, null)
    is DockUiState.ReadBack -> DockView(railFor(s.plan, zone), null, centreFor(s.plan), false, null)
    is DockUiState.WaitingYes -> DockView(railFor(s.plan, zone), StateGlyph.BUTTON_RING, centreFor(s.plan), false, null)
    is DockUiState.Sending -> DockView(listOf(RailItem(s.device)), StateGlyph.IR_ARCS, digits(s.target, idle = true), false, null)
    is DockUiState.Acknowledged ->
        result(s.device, StateGlyph.SOUND_WAVE, digits(s.value, idle = false), if (s.device == DeviceGlyph.TV) "V10" else "V08")
    is DockUiState.Verified -> result(DeviceGlyph.AC, StateGlyph.DISPLAY_TICK, Centre.Digits(s.value, false), "V07")
    is DockUiState.SentUnconfirmed -> result(
        s.device,
        StateGlyph.OUTLINED_ARROW,
        when {
            s.level == null -> Centre.Empty
            s.device == DeviceGlyph.FAN -> Centre.Pips(s.level)
            else -> Centre.Digits(s.level, idle = true)
        },
        "V09",
    )
    is DockUiState.Failed -> result(s.device, StateGlyph.CROSS, Centre.Cross, if (night) "V13" else "V12")
    DockUiState.Chup -> DockView(emptyList(), null, Centre.Empty, false, "V18")
    // D10: the AC and the setting it will be sent again, in the idle tone: not a result, so no receipt.
    is DockUiState.Picking -> DockView(s.choices.map { RailItem(pickGlyph(it)) }, null, Centre.Empty, receipt = false, voice = "V36")
    is DockUiState.PowerBack -> DockView(listOf(RailItem(DeviceGlyph.AC)), null, Centre.Digits(s.setpoint, idle = true), receipt = false, voice = null)
    is DockUiState.SetupNeeded -> DockView(listOf(RailItem(DeviceGlyph.PHONE_WRENCH)), null, s.qr?.let { Centre.Qr(it) } ?: Centre.Empty, false, "V22")
}

private fun result(d: DeviceGlyph, g: StateGlyph, c: Centre, voice: String) = DockView(listOf(RailItem(d)), g, c, true, voice)

private fun digits(v: Int?, idle: Boolean): Centre = if (v == null) Centre.Empty else Centre.Digits(v, idle)

/** Rail items in the plan's order; an off-time puts its clock on the AC item. */
private fun railFor(p: Plan, zone: ZoneId): List<RailItem> {
    val items = ArrayList<RailItem>()
    var offHour: Int? = null
    for (step in p.steps) when (step) {
        is Step.TvPower -> items += RailItem(DeviceGlyph.TV, off = !step.on)
        is Step.TvVolume, is Step.TvFav, Step.TvFix -> items += RailItem(DeviceGlyph.TV)
        is Step.FanSpeed -> items += RailItem(DeviceGlyph.FAN, pips = step.level)
        is Step.FanPower -> items += RailItem(DeviceGlyph.FAN, off = !step.on)
        is Step.AcSet -> items += if (step.target.power) RailItem(DeviceGlyph.AC, moon = step.target.sleep) else RailItem(DeviceGlyph.AC_OFF)
        is Step.AcOffAt -> offHour = Instant.ofEpochMilli(step.atEpochMs).atZone(zone).hour.let { h -> if (h % 12 == 0) 12 else h % 12 }
    }
    if (offHour != null) {
        val i = items.indexOfLast { it.device == DeviceGlyph.AC }
        if (i >= 0) items[i] = items[i].copy(clockHour = offHour) else items += RailItem(DeviceGlyph.AC, clockHour = offHour)
    }
    return items
}

private fun centreFor(p: Plan): Centre {
    val ac = p.steps.filterIsInstance<Step.AcSet>().lastOrNull()?.target
    return if (ac != null && ac.power) Centre.Digits(ac.tempC, idle = false) else Centre.Empty
}
