// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the DAIKIN128 and DAIKIN64 A/C protocols from IRremoteESP8266 v2.9.0
// (src/ir_Daikin.h, src/ir_Daikin.cpp, src/IRac.cpp).
//   Copyright 2018-2022 crankyoldgit
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what IRac::daikin128() and IRac::daikin64() use is ported (quiet, powerful,
// econo, light toggle and sleep off, no clock); timings are recorded instead of driving a GPIO
// pin.
package app.airremote.ircodec.irac

/** IRDaikin128. */
internal class Daikin128 {
    private val raw = ByteArray(16)

    init {
        raw.set(0, 0x16)
        raw.set(7, 0x04)
        raw.set(8, 0xA1)
    }

    // Byte 1: Mode:4 Fan:4@4. Byte 6: Temp (BCD). Byte 7: SwingV@0 Sleep@1 Power@3 Sum1:4@4.
    // Byte 9: Ceiling@0 Econo@2 Wall@3. Byte 15: Sum2.
    private val mode get() = raw.bits(1, 0, 4)

    private val fan get() = raw.bits(1, 4, 4)

    fun setPowerToggle(toggle: Boolean) = raw.setBit(7, 3, toggle)

    fun setMode(newMode: Int) {
        raw.setBits(1, 0, 4, if (newMode in MODES) newMode else AUTO)
        setFan(fan)
        setEcono(raw.bit(9, 2))
    }

    fun setTemp(temp: Int) = raw.set(6, uint8ToBcd(temp.clamp(MIN_TEMP, MAX_TEMP)))

    fun setFan(speed: Int) {
        when (speed) {
            FAN_QUIET, FAN_POWERFUL -> raw.setBits(1, 4, 4, if (mode == AUTO) FAN_AUTO else speed)
            FAN_AUTO, FAN_HIGH, FAN_MED, FAN_LOW -> raw.setBits(1, 4, 4, speed)
            else -> raw.setBits(1, 4, 4, FAN_AUTO)
        }
    }

    fun setSwingVertical(on: Boolean) = raw.setBit(7, 0, on)

    fun setSleep(on: Boolean) = raw.setBit(7, 1, on)

    fun setEcono(on: Boolean) = raw.setBit(9, 2, on && (mode == COOL || mode == HEAT))

    fun setQuiet(on: Boolean) {
        if (on && (mode == COOL || mode == HEAT)) {
            setFan(FAN_QUIET)
        } else if (fan == FAN_QUIET) {
            setFan(FAN_AUTO)
        }
    }

    fun setPowerful(on: Boolean) {
        if (on && (mode == COOL || mode == HEAT)) {
            setFan(FAN_POWERFUL)
        } else if (fan == FAN_POWERFUL) {
            setFan(FAN_AUTO)
        }
    }

    fun setLightToggle(unit: Int) {
        raw.setBit(9, 0, unit == BIT_CEILING)
        raw.setBit(9, 3, unit == BIT_WALL)
    }

    private fun fixedRaw(): ByteArray {
        raw.setBits(7, 4, 4, raw.sumNibbles(0, 7, raw.u8(7) and 0x0F) and 0x0F)
        raw.set(15, raw.sumNibbles(8, 7))
        return raw
    }

    /** IRsend::sendDaikin128() with no repeat. */
    fun send(tx: IrSend) {
        val data = fixedRaw()
        tx.enableIROut(FREQ)
        repeat(2) {
            tx.mark(LEADER_MARK)
            tx.space(LEADER_SPACE)
        }
        tx.sendGeneric(
            HDR_MARK,
            HDR_SPACE,
            BIT_MARK,
            ONE_SPACE,
            BIT_MARK,
            ZERO_SPACE,
            BIT_MARK,
            GAP,
            data,
            8,
            FREQ,
            false,
            0,
            50,
        )
        tx.sendGeneric(0, 0, BIT_MARK, ONE_SPACE, BIT_MARK, ZERO_SPACE, HDR_MARK, GAP, data, 8, FREQ, false, 0, 50, 8)
    }

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val DRY = 0b00000001
        const val COOL = 0b00000010
        const val FAN = 0b00000100
        const val HEAT = 0b00001000
        const val AUTO = 0b00001010
        private val MODES = setOf(AUTO, COOL, HEAT, FAN, DRY)
        const val FAN_AUTO = 0b0001
        const val FAN_HIGH = 0b0010
        const val FAN_MED = 0b0100
        const val FAN_LOW = 0b1000
        const val FAN_POWERFUL = 0b0011
        const val FAN_QUIET = 0b1001
        const val MIN_TEMP = 16
        const val MAX_TEMP = 30
        const val BIT_WALL = 0b00001000
        const val BIT_CEILING = 0b00000001

        /** `kDaikinDry` and `kDaikinFanQuiet` of the 280-bit protocol, which IRac uses here. */
        private const val DAIKIN_DRY = 0b010
        private const val DAIKIN_FAN_QUIET = 0b1011
        const val FREQ = 38_000
        const val LEADER_MARK = 9800
        const val LEADER_SPACE = 9800
        const val HDR_MARK = 4600
        const val HDR_SPACE = 2500
        const val BIT_MARK = 350
        const val ONE_SPACE = 954
        const val ZERO_SPACE = 382
        const val GAP = 20300

        /** IRDaikin128::convertMode(), which maps dry to the 280-bit protocol's dry value. */
        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.COOL -> COOL
                StdMode.HEAT -> HEAT
                StdMode.DRY -> DAIKIN_DRY
                StdMode.FAN -> FAN
                else -> AUTO
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN -> DAIKIN_FAN_QUIET
                StdFan.LOW -> FAN_LOW
                StdFan.MEDIUM -> FAN_MED
                StdFan.HIGH -> FAN_HIGH
                StdFan.MAX -> FAN_POWERFUL
                else -> FAN_AUTO
            }

        /** IRac::daikin128() with every option off. [StdIn.power] is the power toggle. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = Daikin128()
            ac.setPowerToggle(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingVertical(i.swingv != StdSwingV.OFF)
            ac.setQuiet(false)
            ac.setLightToggle(0)
            ac.setPowerful(false)
            ac.setEcono(false)
            ac.setSleep(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRDaikin64. */
internal class Daikin64 {
    private val s = U64(0x7C16161607204216L)

    // Byte 1: Mode:4 Fan:4@4. Byte 6: Temp (BCD). Byte 7: SwingV@0 Sleep@1 Power@3 Sum:4@4.
    private val fan get() = s[12, 4]

    fun setPowerToggle(on: Boolean) = s.setBit(59, on)

    fun setTemp(temp: Int) {
        s[48, 8] = uint8ToBcd(temp.clamp(MIN_TEMP, MAX_TEMP))
    }

    fun setMode(mode: Int) {
        s[8, 4] = if (mode == FAN || mode == DRY || mode == COOL || mode == HEAT) mode else COOL
    }

    fun setFan(speed: Int) {
        s[12, 4] = if (speed in FANS) speed else FAN_AUTO
    }

    fun setTurbo(on: Boolean) {
        if (on) {
            setFan(FAN_TURBO)
        } else if (fan == FAN_TURBO) {
            setFan(FAN_AUTO)
        }
    }

    fun setQuiet(on: Boolean) {
        if (on) {
            setFan(FAN_QUIET)
        } else if (fan == FAN_QUIET) {
            setFan(FAN_AUTO)
        }
    }

    fun setSwingVertical(on: Boolean) = s.setBit(56, on)

    fun setSleep(on: Boolean) = s.setBit(57, on)

    private fun raw(): Long {
        var data = s.raw and ((1L shl 60) - 1)
        var result = 0
        while (data != 0L) {
            result += (data and 0xF).toInt()
            data = data ushr 4
        }
        s[60, 4] = result and 0xF
        return s.raw
    }

    /** IRsend::sendDaikin64() with no repeat. */
    fun send(tx: IrSend) {
        val data = raw()
        tx.enableIROut(Daikin128.FREQ)
        repeat(2) {
            tx.mark(Daikin128.LEADER_MARK)
            tx.space(Daikin128.LEADER_SPACE)
        }
        tx.sendGeneric(
            Daikin128.HDR_MARK,
            Daikin128.HDR_SPACE,
            Daikin128.BIT_MARK,
            Daikin128.ONE_SPACE,
            Daikin128.BIT_MARK,
            Daikin128.ZERO_SPACE,
            Daikin128.BIT_MARK,
            Daikin128.GAP,
            data,
            64,
            Daikin128.FREQ,
            false,
            0,
            50,
        )
        tx.mark(Daikin128.HDR_MARK)
        tx.space(100_000)
    }

    fun hex(): String = raw().hex16()

    companion object {
        const val DRY = 0b0001
        const val COOL = 0b0010
        const val FAN = 0b0100
        const val HEAT = 0b1000
        const val FAN_AUTO = 0b0001
        const val FAN_LOW = 0b1000
        const val FAN_MED = 0b0100
        const val FAN_HIGH = 0b0010
        const val FAN_QUIET = 0b1001
        const val FAN_TURBO = 0b0011
        private val FANS = setOf(FAN_QUIET, FAN_TURBO, FAN_AUTO, FAN_HIGH, FAN_MED, FAN_LOW)
        const val MIN_TEMP = 16
        const val MAX_TEMP = 30

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.DRY -> DRY
                StdMode.FAN -> FAN
                StdMode.HEAT -> HEAT
                else -> COOL
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN -> FAN_QUIET
                StdFan.LOW -> FAN_LOW
                StdFan.MEDIUM -> FAN_MED
                StdFan.HIGH -> FAN_HIGH
                StdFan.MAX -> FAN_TURBO
                else -> FAN_AUTO
            }

        /** IRac::daikin64() with turbo, quiet and sleep off, no clock. [StdIn.power] is the power toggle. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = Daikin64()
            ac.setPowerToggle(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingVertical(i.swingv != StdSwingV.OFF)
            ac.setTurbo(false)
            ac.setQuiet(false)
            ac.setSleep(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}
