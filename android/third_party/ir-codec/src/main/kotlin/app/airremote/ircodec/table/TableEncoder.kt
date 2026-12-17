// SPDX-License-Identifier: LGPL-2.1-only
package app.airremote.ircodec.table

import app.airremote.ircodec.AcCapabilities
import app.airremote.ircodec.AcEncoder
import app.airremote.ircodec.AcState
import app.airremote.ircodec.FanSpeed
import app.airremote.ircodec.IrFrame
import app.airremote.ircodec.Mode
import app.airremote.ircodec.VerticalVane
import kotlin.math.abs

/**
 * Plays back a [CodeTable]. Captures rarely cover every combination, so a setting the table
 * lacks falls back to the closest one it has: the closest fan speed, then the vane (swing first),
 * then the closest temperature. Capabilities only offer what the main mode (cool when present)
 * covers, so the controls the user sees match the codes that exist.
 */
class TableEncoder(
    val info: CodeTableInfo,
    load: () -> CodeTable,
) : AcEncoder {
    constructor(table: CodeTable) : this(table.info, { table })

    override val id: String get() = info.id

    /** The codes, read on first use. */
    val table: CodeTable by lazy { load().also { check(it.id == info.id) { "loaded ${it.id} for ${info.id}" } } }

    private val mainMode: Mode by lazy {
        if (table.cells.keys.any { it.mode == Mode.COOL }) {
            Mode.COOL
        } else {
            table.cells.keys
                .first()
                .mode
        }
    }

    override val capabilities: AcCapabilities by lazy {
        val main = table.cells.keys.filter { it.mode == mainMode }
        val temperatures = main.mapNotNull { it.temperatureC }.ifEmpty { listOf(DEFAULT_TEMPERATURE) }
        val modes = Mode.entries.filter { mode -> table.cells.keys.any { it.mode == mode } }
        AcCapabilities(
            minTemperatureC = temperatures.min(),
            maxTemperatureC = temperatures.max(),
            modes = modes,
            fanSpeeds = FanSpeed.entries.filter { fan -> main.any { it.fan == fan } },
            vanes = VerticalVane.entries.filter { vane -> main.any { it.vane == vane } },
            modesWithoutTemperature =
                modes
                    .filter { mode ->
                        table.cells.keys
                            .filter { it.mode == mode }
                            .mapNotNull { it.temperatureC }
                            .distinct()
                            .size <= 1
                    }.toSet(),
        )
    }

    override fun encode(state: AcState): IrFrame =
        IrFrame(
            table.carrierHz,
            if (state.power) table.cells.getValue(cellFor(state)) else table.off,
        )

    /** The cell sent for [state] when the unit is on. */
    fun cellFor(state: AcState): TableKey {
        val keys = table.cells.keys
        val mode = if (keys.any { it.mode == state.mode }) state.mode else mainMode
        val inMode = keys.filter { it.mode == mode }
        val fan = inMode.map { it.fan }.distinct().minWith(compareBy({ abs(it.level - state.fan.level) }, { it.level }))
        val withFan = inMode.filter { it.fan == fan }
        val vanes = withFan.map { it.vane }.distinct()
        val vane =
            when {
                state.vane in vanes -> state.vane
                VerticalVane.SWING in vanes -> VerticalVane.SWING
                else -> vanes.minBy { it.ordinal }
            }
        val withVane = withFan.filter { it.vane == vane }
        return withVane.firstOrNull { it.temperatureC == state.temperatureC }
            ?: withVane.firstOrNull { it.temperatureC == null }
            ?: withVane.minWith(compareBy({ abs(it.temperatureC!! - state.temperatureC) }, { it.temperatureC }))
    }

    override fun toString(): String = id

    private companion object {
        const val DEFAULT_TEMPERATURE = 25
    }
}
