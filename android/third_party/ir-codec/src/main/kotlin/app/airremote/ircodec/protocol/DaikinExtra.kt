// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the DAIKIN2, DAIKIN160 and DAIKIN176 A/C protocols from IRremoteESP8266 v2.9.0
// (src/ir_Daikin.h, src/ir_Daikin.cpp, src/IRac.cpp).
//   Copyright 2018-2022 crankyoldgit
//   Copyright 2019 pasna (IRDaikin160 class / Daikin176 class)
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors:
//   - Translated from C++ bitfield unions to explicit byte and bit operations in Kotlin.
//   - Only the setters used by IRac::daikin2(), IRac::daikin160() and IRac::daikin176() are
//     ported, called in the same order, with every optional feature (quiet, powerful, econo,
//     purify, mould, light, beep, sleep, clock) left at the value IRac uses when it is off.
//   - Timings are produced as a microsecond array instead of driving a GPIO pin.
package app.airremote.ircodec.protocol

import app.airremote.ircodec.AcCapabilities
import app.airremote.ircodec.AcEncoder
import app.airremote.ircodec.AcState
import app.airremote.ircodec.FanSpeed
import app.airremote.ircodec.IrFrame
import app.airremote.ircodec.Mode
import app.airremote.ircodec.VerticalVane

/**
 * Daikin 312-bit protocol (`DAIKIN2`): ARC477A1 remote; FTXZ25NV1B, FTXZ35NV1B and FTXZ50NV1B
 * units. Uses a 36.7 kHz carrier, unlike the rest of the family.
 */
object Daikin2 : AcEncoder {
    override val id = "daikin2"
    override val capabilities = DaikinCommon.capabilities

    private const val STATE_LENGTH = 39
    private const val SECTION1_LENGTH = 20
    private const val SECTION2_LENGTH = STATE_LENGTH - SECTION1_LENGTH
    private const val FREQ_HZ = 36_700
    private const val LEADER_MARK = 10_024
    private const val LEADER_SPACE = 25_180
    private const val UNUSED_TIME = 0x600 // kDaikinUnusedTime
    private const val SWING_V_AUTO = 0xF
    private const val SWING_V_OFF = 0xE
    private const val SWING_H_AUTO = 0xBE
    private const val LIGHT_OFF = 3
    private const val BEEP_OFF = 3
    private val leader =
        BitTiming(
            headerMark = LEADER_MARK,
            headerSpace = LEADER_SPACE,
            oneMark = 0,
            oneSpace = 0,
            zeroMark = 0,
            zeroSpace = 0,
            footerMark = 0,
            gap = 0,
        )
    private val timing =
        BitTiming(
            headerMark = 3500,
            headerSpace = 1728,
            oneMark = 460,
            oneSpace = 1270,
            zeroMark = 460,
            zeroSpace = 420,
            footerMark = 460,
            gap = LEADER_MARK + LEADER_SPACE,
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

    /** Builds the 39-byte state like IRac::daikin2() with horizontal swing off. */
    internal fun state(
        power: Boolean,
        mode: Mode,
        temperatureC: Int,
        fan: FanSpeed,
        swingV: Boolean,
    ): ByteArray {
        val raw = reset()
        raw.setBits(25, 0, 1, if (power) 1 else 0) // setPower: Power
        raw.setBits(6, 7, 1, if (power) 0 else 1) // setPower: Power2
        setMode(raw, DaikinCommon.convertMode(mode))
        setTemp(raw, temperatureC)
        raw.setBits(28, 4, 4, DaikinCommon.fanBits(DaikinCommon.nativeFan(fan))) // setFan
        raw.setBits(18, 0, 4, if (swingV) SWING_V_AUTO else SWING_V_OFF) // setSwingVertical
        // IRac::daikin2() passes swingh kOff, which convertSwingH() maps to its default (auto).
        raw[17] = SWING_H_AUTO.toByte() // setSwingHorizontal
        raw.setBits(33, 5, 1, 0) // setQuiet(false)
        raw.setBits(7, 4, 2, LIGHT_OFF) // setLight(3)
        raw.setBits(33, 0, 1, 0) // setPowerful(false)
        raw.setBits(36, 2, 1, 0) // setEcono(false)
        raw.setBits(36, 4, 1, 0) // setPurify(false)
        raw.setBits(8, 3, 1, 0) // setMold(false)
        raw.setBits(8, 5, 1, 1) // setClean(true), hardwired on by IRac
        raw.setBits(7, 6, 2, BEEP_OFF) // setBeep(3)
        checksum(raw)
        return raw
    }

    /** IRDaikin2::setMode(). */
    private fun setMode(
        raw: ByteArray,
        desired: Int,
    ) {
        val mode =
            when (desired) {
                DaikinCommon.MODE_COOL, DaikinCommon.MODE_HEAT, DaikinCommon.MODE_FAN, DaikinCommon.MODE_DRY -> desired
                else -> DaikinCommon.MODE_AUTO
            }
        raw.setBits(25, 4, 3, mode)
        if (mode == DaikinCommon.MODE_COOL) setTemp(raw, raw.getBits(26, 1, 6))
        // setHumidity(getHumidity()): the humidity byte is always 0 here, so it stays off.
        raw[27] = 0
        raw.setBits(26, 7, 1, 0)
        setTemp(raw, raw.getBits(26, 1, 6))
    }

    /** IRDaikin2::setTemp(). Humidity is never enabled, so its override never applies. */
    private fun setTemp(
        raw: ByteArray,
        desired: Int,
    ) {
        val cooling = raw.getBits(25, 4, 3) == DaikinCommon.MODE_COOL
        val min = if (cooling) DaikinCommon.MIN_COOL_TEMP_2 else DaikinCommon.MIN_TEMP
        raw.setBits(26, 1, 6, maxOf(min, desired).coerceAtMost(DaikinCommon.MAX_TEMP))
    }

    /** IRDaikin2::stateReset(). */
    private fun reset(): ByteArray {
        val raw = ByteArray(STATE_LENGTH)
        raw[0] = 0x11
        raw[1] = 0xDA.toByte()
        raw[2] = 0x27
        raw[4] = 0x01
        raw[6] = 0xC0.toByte()
        raw[7] = 0x70
        raw[8] = 0x08
        raw[9] = 0x0C
        raw[10] = 0x80.toByte()
        raw[11] = 0x04
        raw[12] = 0xB0.toByte()
        raw[13] = 0x16
        raw[14] = 0x24
        raw[17] = 0xBE.toByte()
        raw[18] = 0xD0.toByte()
        raw[20] = 0x11
        raw[21] = 0xDA.toByte()
        raw[22] = 0x27
        raw[25] = 0x08
        raw[28] = 0xA0.toByte()
        raw[35] = 0xC1.toByte()
        raw[36] = 0x80.toByte()
        raw[37] = 0x60
        // disableOnTimer(), disableOffTimer() and disableSleepTimer().
        setOnTime(raw, UNUSED_TIME)
        raw.setBits(25, 1, 1, 0) // OnTimer
        raw.setBits(36, 5, 1, 0) // SleepTimer
        setOffTime(raw, UNUSED_TIME)
        raw.setBits(25, 2, 1, 0) // OffTimer
        checksum(raw)
        return raw
    }

    /** OnTime: 12 bits starting at byte 30 bit 0. */
    private fun setOnTime(
        raw: ByteArray,
        minutes: Int,
    ) {
        raw[30] = (minutes and 0xFF).toByte()
        raw.setBits(31, 0, 4, minutes ushr 8)
    }

    /** OffTime: 12 bits starting at byte 31 bit 4. */
    private fun setOffTime(
        raw: ByteArray,
        minutes: Int,
    ) {
        raw.setBits(31, 4, 4, minutes and 0xF)
        raw[32] = (minutes ushr 4).toByte()
    }

    /** IRDaikin2::checksum(). */
    private fun checksum(raw: ByteArray) {
        raw[SECTION1_LENGTH - 1] = raw.sumBytes(0, SECTION1_LENGTH - 1)
        raw[STATE_LENGTH - 1] = raw.sumBytes(SECTION1_LENGTH, SECTION2_LENGTH - 1)
    }

    /** IRsend::sendDaikin2(). */
    internal fun frame(raw: ByteArray): IrFrame {
        val out = PulseBuilder()
        out.generic(leader, 0L, 0)
        out.generic(timing, raw, 0, SECTION1_LENGTH)
        out.generic(timing, raw, SECTION1_LENGTH, SECTION2_LENGTH)
        return IrFrame(FREQ_HZ, out.build())
    }
}

/** Daikin 160-bit protocol (`DAIKIN160`): ARC423A5 remote. */
object Daikin160 : AcEncoder {
    override val id = "daikin160"
    override val capabilities = DaikinCommon.capabilities

    private const val STATE_LENGTH = 20
    private const val SECTION1_LENGTH = 7
    private const val SECTION2_LENGTH = STATE_LENGTH - SECTION1_LENGTH
    private const val FREQ_HZ = 38_000
    private const val SWING_V_AUTO = 0xF
    private const val SWING_V_MIDDLE = 0x3
    private val timing =
        BitTiming(
            headerMark = 5000,
            headerSpace = 2145,
            oneMark = 342,
            oneSpace = 1786,
            zeroMark = 342,
            zeroSpace = 700,
            footerMark = 342,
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
            ),
        )

    /**
     * Builds the 20-byte state like IRac::daikin160(). The protocol has no "vane off" value
     * (IRac maps swingv kOff to auto), so a stopped vane is sent as the middle position (kMiddle).
     */
    internal fun state(
        power: Boolean,
        mode: Mode,
        temperatureC: Int,
        fan: FanSpeed,
        swingV: Boolean,
    ): ByteArray {
        val raw = reset()
        raw.setBits(12, 0, 1, if (power) 1 else 0) // setPower
        raw.setBits(12, 4, 3, DaikinCommon.validMode(DaikinCommon.convertMode(mode))) // setMode
        val degrees = temperatureC.coerceIn(DaikinCommon.MIN_TEMP, DaikinCommon.MAX_TEMP)
        raw.setBits(16, 1, 6, degrees - 10) // setTemp
        raw.setBits(17, 0, 4, DaikinCommon.fanBits(DaikinCommon.nativeFan(fan))) // setFan
        raw.setBits(13, 4, 4, if (swingV) SWING_V_AUTO else SWING_V_MIDDLE) // setSwingVertical
        checksum(raw)
        return raw
    }

    /** IRDaikin160::stateReset(). */
    private fun reset(): ByteArray {
        val raw = ByteArray(STATE_LENGTH)
        raw[0] = 0x11
        raw[1] = 0xDA.toByte()
        raw[2] = 0x27
        raw[3] = 0xF0.toByte()
        raw[4] = 0x0D
        raw[7] = 0x11
        raw[8] = 0xDA.toByte()
        raw[9] = 0x27
        raw[11] = 0xD3.toByte()
        raw[12] = 0x30
        raw[13] = 0x11
        raw[16] = 0x1E
        raw[17] = 0x0A
        raw[18] = 0x08
        return raw
    }

    /** IRDaikin160::checksum(). */
    private fun checksum(raw: ByteArray) {
        raw[SECTION1_LENGTH - 1] = raw.sumBytes(0, SECTION1_LENGTH - 1)
        raw[STATE_LENGTH - 1] = raw.sumBytes(SECTION1_LENGTH, SECTION2_LENGTH - 1)
    }

    /** IRsend::sendDaikin160(). */
    internal fun frame(raw: ByteArray): IrFrame {
        val out = PulseBuilder()
        out.generic(timing, raw, 0, SECTION1_LENGTH)
        out.generic(timing, raw, SECTION1_LENGTH, SECTION2_LENGTH)
        return IrFrame(FREQ_HZ, out.build())
    }
}

/**
 * Daikin 176-bit protocol (`DAIKIN176`): BRC4C151 and BRC4C153 remotes; FFQ35B8V1B units. Has only
 * two fan speeds and a horizontal louvre, which the app's swing control drives.
 */
object Daikin176 : AcEncoder {
    override val id = "daikin176"
    override val capabilities =
        AcCapabilities(
            minTemperatureC = 18,
            maxTemperatureC = 32,
            modes = listOf(Mode.COOL, Mode.HEAT, Mode.FAN, Mode.DRY, Mode.AUTO),
            fanSpeeds = listOf(FanSpeed.SPEED_1, FanSpeed.SPEED_2),
            vanes = listOf(VerticalVane.SWING, VerticalVane.STOP),
            // setTemp() forces 17 C in dry and fan modes.
            modesWithoutTemperature = setOf(Mode.FAN, Mode.DRY),
        )

    private const val STATE_LENGTH = 22
    private const val SECTION1_LENGTH = 7
    private const val SECTION2_LENGTH = STATE_LENGTH - SECTION1_LENGTH
    private const val FREQ_HZ = 38_000
    private const val MODE_FAN = 0b000
    private const val MODE_HEAT = 0b001
    private const val MODE_COOL = 0b010
    private const val MODE_AUTO = 0b011
    private const val MODE_DRY = 0b111
    private const val MODE_BUTTON = 0b00000100
    private const val DRY_FAN_TEMP = 17
    private const val FAN_MIN = 1
    private const val FAN_MAX = 3
    private const val SWING_H_AUTO = 0x5
    private const val SWING_H_OFF = 0x6
    private val timing =
        BitTiming(
            headerMark = 5070,
            headerSpace = 2140,
            oneMark = 370,
            oneSpace = 1780,
            zeroMark = 370,
            zeroSpace = 710,
            footerMark = 370,
            gap = 29_410,
        )

    override fun encode(state: AcState): IrFrame =
        frame(
            state(
                power = state.power,
                mode = state.mode,
                temperatureC = state.temperatureC,
                fan = state.fan,
                swing = state.vane == VerticalVane.SWING,
            ),
        )

    /** IRDaikin176::convertMode(). */
    private fun convertMode(mode: Mode): Int =
        when (mode) {
            Mode.DRY -> MODE_DRY
            Mode.HEAT -> MODE_HEAT
            Mode.FAN -> MODE_FAN
            Mode.AUTO -> MODE_AUTO
            Mode.COOL -> MODE_COOL
        }

    /** App fan speed to the native value: speed 1 is low, anything higher is the top speed. */
    private fun nativeFan(fan: FanSpeed): Int = if (fan == FanSpeed.SPEED_1) FAN_MIN else FAN_MAX

    /** Builds the 22-byte state like IRac::daikin176(). */
    internal fun state(
        power: Boolean,
        mode: Mode,
        temperatureC: Int,
        fan: FanSpeed,
        swing: Boolean,
    ): ByteArray {
        val raw = reset()
        var savedTemp = raw.getBits(17, 1, 6) + 9 // _saved_temp = getTemp() in stateReset()
        // setPower()
        raw[13] = 0
        raw.setBits(14, 0, 1, if (power) 1 else 0)
        // setMode(); every converted mode is valid.
        val native = convertMode(mode)
        raw.setBits(14, 4, 3, native)
        val altMode =
            when (native) {
                MODE_DRY -> 2
                MODE_FAN -> 6
                else -> 7
            }
        raw.setBits(12, 4, 3, altMode)
        savedTemp = setTemp(raw, savedTemp)
        raw[13] = MODE_BUTTON.toByte()
        // setTemp()
        setTemp(raw, temperatureC)
        // setFan(); nativeFan() only returns valid speeds.
        raw.setBits(18, 4, 4, nativeFan(fan))
        raw[13] = 0
        // setSwingHorizontal(convertSwingH()): swing maps to auto, stopped to off.
        raw.setBits(18, 0, 4, if (swing) SWING_H_AUTO else SWING_H_OFF)
        checksum(raw)
        return raw
    }

    /** IRDaikin176::setTemp(). Returns the new `_saved_temp`. */
    private fun setTemp(
        raw: ByteArray,
        temp: Int,
    ): Int {
        val saved = temp.coerceIn(DaikinCommon.MIN_TEMP, DaikinCommon.MAX_TEMP)
        val degrees =
            when (raw.getBits(14, 4, 3)) {
                MODE_DRY, MODE_FAN -> DRY_FAN_TEMP
                else -> saved
            }
        raw.setBits(17, 1, 6, degrees - 9)
        raw[13] = 0
        return saved
    }

    /** IRDaikin176::stateReset(). */
    private fun reset(): ByteArray {
        val raw = ByteArray(STATE_LENGTH)
        raw[0] = 0x11
        raw[1] = 0xDA.toByte()
        raw[2] = 0x17
        raw[3] = 0x18
        raw[4] = 0x04
        raw[7] = 0x11
        raw[8] = 0xDA.toByte()
        raw[9] = 0x17
        raw[10] = 0x18
        raw[12] = 0x73
        raw[14] = 0x20
        raw[18] = 0x16
        raw[20] = 0x20
        return raw
    }

    /** IRDaikin176::checksum(). */
    private fun checksum(raw: ByteArray) {
        raw[SECTION1_LENGTH - 1] = raw.sumBytes(0, SECTION1_LENGTH - 1)
        raw[STATE_LENGTH - 1] = raw.sumBytes(SECTION1_LENGTH, SECTION2_LENGTH - 1)
    }

    /** IRsend::sendDaikin176(). */
    internal fun frame(raw: ByteArray): IrFrame {
        val out = PulseBuilder()
        out.generic(timing, raw, 0, SECTION1_LENGTH)
        out.generic(timing, raw, SECTION1_LENGTH, SECTION2_LENGTH)
        return IrFrame(FREQ_HZ, out.build())
    }
}
