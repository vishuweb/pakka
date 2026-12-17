package app.pakka.core.ir

import app.airremote.ircodec.FanSpeed
import app.airremote.ircodec.Mode
import app.airremote.ircodec.VerticalVane
import app.airremote.ircodec.catalog.Catalog
import app.pakka.core.model.AcField
import app.pakka.core.model.AcMode
import app.pakka.core.model.AcState
import app.pakka.core.model.FanLevel
import app.airremote.ircodec.AcEncoder as CodecEncoder
import app.airremote.ircodec.AcState as CodecState

/**
 * The AC families Pakka can send, as adapters over the vendored IR codec (`:ir-codec`, LGPL-2.1).
 * Order follows research 02 §3: LG, Voltas, Daikin, Coolix/Midea, Gree, Samsung.
 */
object Encoders {
    val all: List<AcEncoder> = listOf(
        CodecAc("LG", "lg-ge6711ar2853m"),
        CodecAc("LG2", "lg-akb75215403"),
        CodecAc("VOLTAS", "voltas-unknown"),
        CodecAc("VOLTAS_122LZF", "voltas-122lzf"),
        CodecAc("DAIKIN280", "daikin"),
        CodecAc("COOLIX", "coolix", swingIsToggle = true),
        CodecAc("MIDEA", "midea", swingIsToggle = true),
        CodecAc("GREE", "gree-yaw1f"),
        CodecAc("SAMSUNG_AC", "samsung-ac"),
    )

    /** Families whose power is a toggle. Metadata only: no encoder is offered, so none is ever swept or sent. */
    val toggleOnly: Set<String> = setOf("WHIRLPOOL", "DAIKIN64", "DAIKIN128", "HITACHI_AC1", "PANASONIC_AC32")

    private val byIds = all.associateBy { it.id }

    fun byId(id: String): AcEncoder = requireNotNull(byIds[id]) { "unknown AC encoder $id" }

    /** Encoders a pairing sweep may use: no toggles, and a comfort frame no longer than [capUs]. */
    fun sweepable(capUs: Long): List<AcEncoder> =
        all.filter { !it.isToggle && it.id !in toggleOnly && it.encode(AcState.COMFORT).durationUs <= capUs }
}

/**
 * Maps Pakka's [AcState] onto one codec code set. Swing is sent only where the codec sends it as
 * an absolute setting; where it is a toggle (Coolix, Midea) the vane is always left alone. Fan
 * LOW and HIGH are the codec's lowest and highest speeds and MID the middle one; AUTO falls back
 * to MID on a protocol without an automatic speed. Sleep and timers are not carried.
 */
private class CodecAc(
    override val id: String,
    codecId: String,
    swingIsToggle: Boolean = false,
) : AcEncoder {
    private val codec: CodecEncoder = requireNotNull(Catalog.encoder(codecId)) { "codec has no $codecId" }
    private val caps = codec.capabilities
    private val levels = caps.fanSpeeds.filter { it != FanSpeed.AUTO }
    private val swingSupported =
        !swingIsToggle && VerticalVane.SWING in caps.vanes && VerticalVane.STOP in caps.vanes
    private val idleVane = if (VerticalVane.STOP in caps.vanes) VerticalVane.STOP else caps.vanes.first()

    override val isToggle: Boolean = false

    override val supports: Set<AcField> = buildSet {
        add(AcField.POWER)
        if (AcMode.entries.all { mode(it) in caps.modes }) add(AcField.MODE)
        add(AcField.TEMP)
        if (levels.size >= 2) add(AcField.FAN)
        if (swingSupported) add(AcField.SWING)
    }

    private val comfort by lazy { encode(AcState.COMFORT) }
    override val carrierHz: Int get() = comfort.carrierHz
    override val frameMs: Int get() = ((comfort.durationUs + 999) / 1000).toInt()
    override val discreteOff: IrPattern? by lazy { encode(AcState.COMFORT.copy(power = false)) }

    override fun encode(state: AcState): IrPattern {
        require(state.tempC in caps.minTemperatureC..caps.maxTemperatureC) { "$id: ${state.tempC} C out of range" }
        val mode = mode(state.mode)
        require(mode in caps.modes) { "$id: no ${state.mode} mode" }
        val frame = codec.encode(
            CodecState(
                power = state.power,
                mode = mode,
                temperatureC = state.tempC,
                fan = fan(state.fan),
                vane = if (state.swing && swingSupported) VerticalVane.SWING else idleVane,
            ),
            null,
        )
        return IrPattern(frame.carrierHz, frame.pattern)
    }

    private fun mode(m: AcMode): Mode = when (m) {
        AcMode.COOL -> Mode.COOL
        AcMode.DRY -> Mode.DRY
        AcMode.FAN -> Mode.FAN
    }

    private fun fan(f: FanLevel): FanSpeed {
        if (levels.isEmpty()) return FanSpeed.AUTO
        val mid = levels[(levels.size - 1) / 2]
        return when (f) {
            FanLevel.AUTO -> if (FanSpeed.AUTO in caps.fanSpeeds) FanSpeed.AUTO else mid
            FanLevel.LOW -> levels.first()
            FanLevel.MID -> mid
            FanLevel.HIGH -> levels.last()
        }
    }

    override fun toString(): String = "AcEncoder($id)"
}
