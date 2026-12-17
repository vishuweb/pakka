// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the Daikin A/C protocols from IRremoteESP8266 v2.9.0
// (src/ir_Daikin.h, src/ir_Daikin.cpp, src/IRac.cpp).
//   Copyright 2016 sillyfrog
//   Copyright 2017 sillyfrog, crankyoldgit
//   Copyright 2018-2022 crankyoldgit
//   Copyright 2019 pasna (IRDaikin160 class / Daikin176 class)
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors:
//   - Translated from C++ bitfield unions to explicit byte and bit operations in Kotlin.
//   - Only the setters used by IRac::daikin(), IRac::daikin152() and IRac::daikin216() are
//     ported, called in the same order, with quiet, powerful, econo and mould always off.
//   - Timings are produced as a microsecond array instead of driving a GPIO pin.
package app.airremote.ircodec.protocol

import app.airremote.ircodec.AcCapabilities
import app.airremote.ircodec.AcEncoder
import app.airremote.ircodec.AcState
import app.airremote.ircodec.FanSpeed
import app.airremote.ircodec.IrFrame
import app.airremote.ircodec.Mode
import app.airremote.ircodec.VerticalVane

/** Constants shared by the Daikin family (`kDaikin*` in ir_Daikin.h). */
internal object DaikinCommon {
    const val MODE_AUTO = 0b000
    const val MODE_DRY = 0b010
    const val MODE_COOL = 0b011
    const val MODE_HEAT = 0b100
    const val MODE_FAN = 0b110
    const val MIN_TEMP = 10
    const val MAX_TEMP = 32
    const val MIN_COOL_TEMP_2 = 18 // kDaikin2MinCoolTemp
    const val FAN_MIN = 1
    const val FAN_MAX = 5
    const val FAN_AUTO = 0b1010
    const val FAN_QUIET = 0b1011
    const val SWING_ON = 0b1111
    const val SWING_OFF = 0b0000

    /** IRDaikinESP::convertMode(). */
    fun convertMode(mode: Mode): Int =
        when (mode) {
            Mode.COOL -> MODE_COOL
            Mode.HEAT -> MODE_HEAT
            Mode.DRY -> MODE_DRY
            Mode.FAN -> MODE_FAN
            Mode.AUTO -> MODE_AUTO
        }

    /** App fan speed to the native value accepted by IRDaikin*::setFan(). */
    fun nativeFan(fan: FanSpeed): Int = if (fan == FanSpeed.AUTO) FAN_AUTO else fan.level

    /** Body of IRDaikin*::setFan(): 1-5 map to 3-7, auto and quiet pass through. */
    fun fanBits(fan: Int): Int =
        when {
            fan == FAN_QUIET || fan == FAN_AUTO -> fan
            fan < FAN_MIN || fan > FAN_MAX -> FAN_AUTO
            else -> 2 + fan
        }

    /** IRDaikin*::setMode() mode validation. */
    fun validMode(mode: Int): Int =
        when (mode) {
            MODE_AUTO, MODE_COOL, MODE_HEAT, MODE_FAN, MODE_DRY -> mode
            else -> MODE_AUTO
        }

    fun swingBits(on: Boolean): Int = if (on) SWING_ON else SWING_OFF

    val capabilities =
        AcCapabilities(
            // The remotes allow 18-32 in cooling; the protocol accepts down to 10 for heating.
            minTemperatureC = 18,
            maxTemperatureC = 32,
            modes = listOf(Mode.COOL, Mode.HEAT, Mode.FAN, Mode.DRY, Mode.AUTO),
            fanSpeeds = FanSpeed.entries.toList(),
            vanes = listOf(VerticalVane.SWING, VerticalVane.STOP),
        )
}

/**
 * Daikin 280-bit protocol (`DAIKIN`): ARC433**, ARC466A12/A33 and ARC443A5 remotes; M series
 * and FTXM-M units.
 */
object Daikin : AcEncoder {
    override val id = "daikin"
    override val capabilities = DaikinCommon.capabilities

    private const val STATE_LENGTH = 35
    private const val SECTION1_LENGTH = 8
    private const val SECTION2_LENGTH = 8
    private const val SECTION3_LENGTH = STATE_LENGTH - SECTION1_LENGTH - SECTION2_LENGTH
    private const val HEADER_BITS = 5
    private const val FREQ_HZ = 38_000
    private const val BIT_MARK = 428
    private const val ZERO_SPACE = 428
    private val timing =
        BitTiming(
            headerMark = 3650,
            headerSpace = 1623,
            oneMark = BIT_MARK,
            oneSpace = 1280,
            zeroMark = BIT_MARK,
            zeroSpace = ZERO_SPACE,
            footerMark = BIT_MARK,
            gap = ZERO_SPACE + 29_000,
        )

    override fun encode(state: AcState): IrFrame =
        frame(
            state(
                power = state.power,
                mode = state.mode,
                temperatureC = state.temperatureC,
                fan = state.fan,
                swingV = state.vane == VerticalVane.SWING,
                swingH = false,
            ),
        )

    /** Builds the 35-byte state like IRac::daikin(). */
    internal fun state(
        power: Boolean,
        mode: Mode,
        temperatureC: Int,
        fan: FanSpeed,
        swingV: Boolean,
        swingH: Boolean,
    ): ByteArray {
        val raw = reset()
        raw.setBits(21, 0, 1, if (power) 1 else 0) // setPower
        raw.setBits(21, 4, 3, DaikinCommon.validMode(DaikinCommon.convertMode(mode))) // setMode
        val degrees = temperatureC.coerceIn(DaikinCommon.MIN_TEMP, DaikinCommon.MAX_TEMP)
        raw[22] = (degrees * 2).toByte() // setTemp, in half degrees
        raw.setBits(24, 4, 4, DaikinCommon.fanBits(DaikinCommon.nativeFan(fan))) // setFan
        raw.setBits(24, 0, 4, DaikinCommon.swingBits(swingV)) // setSwingVertical
        raw.setBits(25, 0, 4, DaikinCommon.swingBits(swingH)) // setSwingHorizontal
        raw.setBits(29, 5, 1, 0) // setQuiet(false)
        raw.setBits(29, 0, 1, 0) // setPowerful(false)
        raw.setBits(32, 2, 1, 0) // setEcono(false)
        raw.setBits(33, 1, 1, 0) // setMold(false)
        checksum(raw)
        return raw
    }

    /** IRDaikinESP::stateReset(). */
    private fun reset(): ByteArray {
        val raw = ByteArray(STATE_LENGTH)
        raw[0] = 0x11
        raw[1] = 0xDA.toByte()
        raw[2] = 0x27
        raw[4] = 0xC5.toByte()
        raw[8] = 0x11
        raw[9] = 0xDA.toByte()
        raw[10] = 0x27
        raw[12] = 0x42
        raw[16] = 0x11
        raw[17] = 0xDA.toByte()
        raw[18] = 0x27
        raw[21] = 0x49
        raw[22] = 0x1E
        raw[24] = 0xB0.toByte()
        raw[27] = 0x06
        raw[28] = 0x60
        raw[31] = 0xC0.toByte()
        checksum(raw)
        return raw
    }

    /** IRDaikinESP::checksum(). */
    private fun checksum(raw: ByteArray) {
        raw[SECTION1_LENGTH - 1] = raw.sumBytes(0, SECTION1_LENGTH - 1)
        raw[SECTION1_LENGTH + SECTION2_LENGTH - 1] =
            raw.sumBytes(SECTION1_LENGTH, SECTION2_LENGTH - 1)
        raw[STATE_LENGTH - 1] =
            raw.sumBytes(SECTION1_LENGTH + SECTION2_LENGTH, SECTION3_LENGTH - 1)
    }

    /** IRsend::sendDaikin() for a full-length state. */
    internal fun frame(raw: ByteArray): IrFrame {
        val out = PulseBuilder()
        out.generic(timing.copy(headerMark = 0, headerSpace = 0), 0L, HEADER_BITS)
        out.generic(timing, raw, 0, SECTION1_LENGTH)
        out.generic(timing, raw, SECTION1_LENGTH, SECTION2_LENGTH)
        out.generic(timing, raw, SECTION1_LENGTH + SECTION2_LENGTH, SECTION3_LENGTH)
        return IrFrame(FREQ_HZ, out.build())
    }
}

/** Daikin 216-bit protocol (`DAIKIN216`): ARC433B69 and ARC484A4 remotes; FTQ60TV16U2 units. */
object Daikin216 : AcEncoder {
    override val id = "daikin216"
    override val capabilities = DaikinCommon.capabilities

    private const val STATE_LENGTH = 27
    private const val SECTION1_LENGTH = 8
    private const val SECTION2_LENGTH = STATE_LENGTH - SECTION1_LENGTH
    private const val FREQ_HZ = 38_000
    private val timing =
        BitTiming(
            headerMark = 3440,
            headerSpace = 1750,
            oneMark = 420,
            oneSpace = 1300,
            zeroMark = 420,
            zeroSpace = 450,
            footerMark = 420,
            gap = 29_650,
        )

    override fun encode(state: AcState): IrFrame =
        frame(
            state(
                power = state.power,
                mode = state.mode,
                temperatureC = state.temperatureC,
                fan = state.fan,
                swingV = state.vane == VerticalVane.SWING,
                swingH = false,
            ),
        )

    /** Builds the 27-byte state like IRac::daikin216(). */
    internal fun state(
        power: Boolean,
        mode: Mode,
        temperatureC: Int,
        fan: FanSpeed,
        swingV: Boolean,
        swingH: Boolean,
    ): ByteArray {
        val raw = reset()
        raw.setBits(13, 0, 1, if (power) 1 else 0)
        raw.setBits(13, 4, 3, DaikinCommon.validMode(DaikinCommon.convertMode(mode)))
        raw.setBits(14, 1, 6, temperatureC.coerceIn(DaikinCommon.MIN_TEMP, DaikinCommon.MAX_TEMP))
        raw.setBits(16, 4, 4, DaikinCommon.fanBits(DaikinCommon.nativeFan(fan)))
        raw.setBits(16, 0, 4, DaikinCommon.swingBits(swingV))
        raw.setBits(17, 0, 4, DaikinCommon.swingBits(swingH))
        // setQuiet(false) only resets a quiet fan to auto; the app never selects quiet.
        raw.setBits(21, 0, 1, 0) // setPowerful(false)
        checksum(raw)
        return raw
    }

    /** IRDaikin216::stateReset(). */
    private fun reset(): ByteArray {
        val raw = ByteArray(STATE_LENGTH)
        raw[0] = 0x11
        raw[1] = 0xDA.toByte()
        raw[2] = 0x27
        raw[3] = 0xF0.toByte()
        raw[8] = 0x11
        raw[9] = 0xDA.toByte()
        raw[10] = 0x27
        raw[23] = 0xC0.toByte()
        return raw
    }

    /** IRDaikin216::checksum(). */
    private fun checksum(raw: ByteArray) {
        raw[SECTION1_LENGTH - 1] = raw.sumBytes(0, SECTION1_LENGTH - 1)
        raw[STATE_LENGTH - 1] = raw.sumBytes(SECTION1_LENGTH, SECTION2_LENGTH - 1)
    }

    /** IRsend::sendDaikin216(). */
    internal fun frame(raw: ByteArray): IrFrame {
        val out = PulseBuilder()
        out.generic(timing, raw, 0, SECTION1_LENGTH)
        out.generic(timing, raw, SECTION1_LENGTH, SECTION2_LENGTH)
        return IrFrame(FREQ_HZ, out.build())
    }
}

/** Daikin 152-bit protocol (`DAIKIN152`): ARC480A5 remote. No horizontal swing. */
object Daikin152 : AcEncoder {
    override val id = "daikin152"
    override val capabilities = DaikinCommon.capabilities

    private const val STATE_LENGTH = 19
    private const val LEADER_BITS = 5
    private const val FREQ_HZ = 38_000
    private const val FAN_TEMP = 0x60 // kDaikin152FanTemp
    private const val DRY_TEMP = DaikinCommon.MIN_COOL_TEMP_2 // kDaikin152DryTemp
    private val timing =
        BitTiming(
            headerMark = 3492,
            headerSpace = 1718,
            oneMark = 433,
            oneSpace = 1529,
            zeroMark = 433,
            zeroSpace = 433,
            footerMark = 433,
            gap = 25_182,
        )

    override fun encode(state: AcState): IrFrame =
        frame(
            state(
                power = state.power,
                mode = state.mode,
                temperatureC = state.temperatureC,
                fan = state.fan,
                swingV = state.vane == VerticalVane.SWING,
            ),
        )

    /** Builds the 19-byte state like IRac::daikin152(). */
    internal fun state(
        power: Boolean,
        mode: Mode,
        temperatureC: Int,
        fan: FanSpeed,
        swingV: Boolean,
    ): ByteArray {
        val raw = reset()
        raw.setBits(5, 0, 1, if (power) 1 else 0)
        setMode(raw, DaikinCommon.convertMode(mode))
        setTemp(raw, temperatureC)
        raw.setBits(8, 4, 4, DaikinCommon.fanBits(DaikinCommon.nativeFan(fan)))
        raw.setBits(8, 0, 4, DaikinCommon.swingBits(swingV))
        raw.setBits(13, 5, 1, 0) // setQuiet(false)
        raw.setBits(13, 0, 1, 0) // setPowerful(false)
        raw.setBits(16, 2, 1, 0) // setEcono(false)
        raw[STATE_LENGTH - 1] = raw.sumBytes(0, STATE_LENGTH - 1)
        return raw
    }

    /** IRDaikin152::setMode(): fan and dry modes also force a special temperature. */
    private fun setMode(
        raw: ByteArray,
        mode: Int,
    ) {
        when (mode) {
            DaikinCommon.MODE_FAN -> {
                setTemp(raw, FAN_TEMP)
            }

            DaikinCommon.MODE_DRY -> {
                setTemp(raw, DRY_TEMP)
            }

            DaikinCommon.MODE_AUTO, DaikinCommon.MODE_COOL, DaikinCommon.MODE_HEAT -> {
                // No special temperature for these modes.
            }

            else -> {
                raw.setBits(5, 4, 3, DaikinCommon.MODE_AUTO)
                return
            }
        }
        raw.setBits(5, 4, 3, mode)
    }

    /** IRDaikin152::setTemp(): the lower bound depends on the current mode. */
    private fun setTemp(
        raw: ByteArray,
        temp: Int,
    ) {
        val heating = raw.getBits(5, 4, 3) == DaikinCommon.MODE_HEAT
        val min = if (heating) DaikinCommon.MIN_TEMP else DaikinCommon.MIN_COOL_TEMP_2
        var degrees = maxOf(temp, min).coerceAtMost(DaikinCommon.MAX_TEMP)
        if (temp == FAN_TEMP) degrees = temp
        raw.setBits(6, 1, 7, degrees)
    }

    /** IRDaikin152::stateReset(). */
    private fun reset(): ByteArray {
        val raw = ByteArray(STATE_LENGTH)
        raw[0] = 0x11
        raw[1] = 0xDA.toByte()
        raw[2] = 0x27
        raw[15] = 0xC5.toByte()
        return raw
    }

    /** IRsend::sendDaikin152(). */
    internal fun frame(raw: ByteArray): IrFrame {
        val out = PulseBuilder()
        out.generic(timing.copy(headerMark = 0, headerSpace = 0), 0L, LEADER_BITS)
        out.generic(timing, raw)
        return IrFrame(FREQ_HZ, out.build())
    }
}
