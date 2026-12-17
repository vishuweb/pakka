// SPDX-License-Identifier: LGPL-2.1-only
//
// Adapts the IRac ports to the public AcEncoder API, including a port of
// IRremoteESP8266 v2.9.0 `IRac::handleToggles()` and the previous-state arguments
// `IRac::sendAc()` derives (src/IRac.cpp).
//   Copyright 2019-2022 David Conran
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated to Kotlin for AirRemote's AcState model.
package app.airremote.ircodec.irac

import app.airremote.ircodec.AcCapabilities
import app.airremote.ircodec.AcEncoder
import app.airremote.ircodec.AcState
import app.airremote.ircodec.FanSpeed
import app.airremote.ircodec.IrFrame
import app.airremote.ircodec.Mode
import app.airremote.ircodec.VerticalVane

/** Which settings a protocol sends as "press this button" toggles (`IRac::handleToggles()`). */
internal enum class Toggles(
    val power: Boolean,
    val swing: Boolean,
) {
    NONE(false, false),
    POWER(true, false),
    SWING(false, true),
    POWER_AND_SWING(true, true),
}

/**
 * One IRac-driven code set. [capabilities] are derived by encoding probe states, so the app only
 * offers settings that change what is transmitted (see [probeCapabilities]).
 */
internal class IracEncoder(
    override val id: String,
    /** Vector file name, e.g. `GREE-YAW1F`. */
    val codeSet: String,
    private val toggles: Toggles,
    private val run: (StdIn, IrSend) -> String,
    private val unsupportedModes: Set<Mode> = emptySet(),
) : AcEncoder {
    private val probed: Probed by lazy { probeCapabilities() }

    override val capabilities: AcCapabilities get() = probed.capabilities

    override fun encode(state: AcState): IrFrame = encode(state, null)

    override fun encode(
        state: AcState,
        previous: AcState?,
    ): IrFrame {
        val tx = IrSend()
        run(input(state, previous, probed.fans), tx)
        return tx.toFrame()
    }

    /** `IRac::handleToggles()` plus the previous-state arguments `IRac::sendAc()` passes. */
    private fun input(
        state: AcState,
        previous: AcState?,
        fans: Map<FanSpeed, StdFan>,
    ): StdIn {
        val desired = std(state, fans)
        val prev = previous?.let { std(it, fans) }
        var power = desired.power
        var swingv = desired.swingv
        if (prev != null) {
            if (toggles.power) power = desired.power xor prev.power
            if (toggles.swing) {
                val changed = (desired.swingv == StdSwingV.OFF) xor (prev.swingv == StdSwingV.OFF)
                swingv = if (changed) StdSwingV.AUTO else StdSwingV.OFF
            }
        }
        return desired.copy(
            power = power,
            swingv = swingv,
            prevPower = prev?.power ?: !power,
            prevSwingv = prev?.swingv ?: StdSwingV.OFF,
            powerToggle = prev != null && power != prev.power,
            swingToggle = prev != null && swingv != prev.swingv,
        )
    }

    private fun std(
        state: AcState,
        fans: Map<FanSpeed, StdFan>,
    ) = StdIn(
        power = state.power,
        mode = MODES.getValue(state.mode),
        degrees = state.temperatureC,
        fan = fans[state.fan] ?: StdFan.AUTO,
        swingv = VANES.getValue(state.vane),
    )

    private class Probed(
        val capabilities: AcCapabilities,
        val fans: Map<FanSpeed, StdFan>,
    )

    /**
     * Encodes probe states (power on, cooling, no previous state) and keeps every mode, fan
     * speed, vane position and temperature that changes the transmission.
     */
    private fun probeCapabilities(): Probed {
        fun frame(
            mode: StdMode = StdMode.COOL,
            degrees: Int = 25,
            fan: StdFan = StdFan.AUTO,
            swingv: StdSwingV = StdSwingV.AUTO,
        ): IrFrame {
            val tx = IrSend()
            run(StdIn(true, mode, degrees, fan, swingv), tx)
            return tx.toFrame()
        }

        // Fan speeds: distinct levels in increasing order. A level that sends the same as auto is
        // dropped (quiet or turbo that IRac resets to auto), unless it is a plain low, medium or
        // high speed, in which case the protocol has no auto speed and auto is dropped instead.
        val auto = frame()
        val levels = ArrayList<Pair<StdFan, IrFrame>>()
        var autoIsLevel = false
        for (fan in FAN_LEVELS) {
            val f = frame(fan = fan)
            if (f == auto) {
                if (fan in PLAIN_LEVELS && levels.none { it.second == f }) {
                    autoIsLevel = true
                    levels += fan to f
                }
                continue
            }
            if (levels.none { it.second == f }) levels += fan to f
        }
        val fans = LinkedHashMap<FanSpeed, StdFan>()
        if (!autoIsLevel) fans[FanSpeed.AUTO] = StdFan.AUTO
        levels.forEachIndexed { index, (fan, _) -> fans[FanSpeed.entries.first { it.level == index + 1 }] = fan }

        val vanes = ArrayList<Pair<VerticalVane, IrFrame>>()
        for ((vane, swingv) in VANES) {
            val f = frame(swingv = swingv)
            if (vanes.none { it.second == f }) vanes += vane to f
        }

        // Auto comes right after cool: protocols map modes they lack to their auto (or cool)
        // mode, so a later mode that sends the same frames as auto is not really supported.
        val modes = ArrayList<Pair<Mode, List<IrFrame>>>()
        for (mode in MODE_ORDER - unsupportedModes) {
            val f = listOf(18, 25, 30).map { frame(mode = MODES.getValue(mode), degrees = it, swingv = StdSwingV.OFF) }
            if (modes.none { it.second == f }) modes += mode to f
        }

        fun temp(t: Int) = frame(degrees = t, swingv = StdSwingV.OFF)
        var min = MIN_TEMP
        while (min < 25 && temp(min) == temp(min + 1)) min++
        var max = MAX_TEMP
        while (max > 25 && temp(max) == temp(max - 1)) max--
        val withoutTemp =
            modes.map { it.first }.filter { mode ->
                frame(MODES.getValue(mode), min, swingv = StdSwingV.OFF) ==
                    frame(MODES.getValue(mode), max, swingv = StdSwingV.OFF)
            }
        return Probed(
            AcCapabilities(
                minTemperatureC = min,
                maxTemperatureC = max,
                modes = modes.map { it.first },
                fanSpeeds = fans.keys.toList(),
                vanes = vanes.map { it.first },
                modesWithoutTemperature = withoutTemp.toSet(),
            ),
            fans,
        )
    }

    override fun toString(): String = "IracEncoder($id)"

    private companion object {
        val MODES =
            mapOf(
                Mode.COOL to StdMode.COOL,
                Mode.HEAT to StdMode.HEAT,
                Mode.DRY to StdMode.DRY,
                Mode.FAN to StdMode.FAN,
                Mode.AUTO to StdMode.AUTO,
            )
        val MODE_ORDER = listOf(Mode.COOL, Mode.AUTO, Mode.HEAT, Mode.DRY, Mode.FAN)
        val VANES =
            linkedMapOf(
                VerticalVane.SWING to StdSwingV.AUTO,
                VerticalVane.STOP to StdSwingV.OFF,
                VerticalVane.HIGH to StdSwingV.HIGHEST,
                VerticalVane.MIDDLE to StdSwingV.MIDDLE,
                VerticalVane.LOW to StdSwingV.LOWEST,
            )
        val FAN_LEVELS = listOf(StdFan.MIN, StdFan.LOW, StdFan.MEDIUM, StdFan.HIGH, StdFan.MAX)
        val PLAIN_LEVELS = setOf(StdFan.LOW, StdFan.MEDIUM, StdFan.HIGH)
        const val MIN_TEMP = 16
        const val MAX_TEMP = 32
    }
}
