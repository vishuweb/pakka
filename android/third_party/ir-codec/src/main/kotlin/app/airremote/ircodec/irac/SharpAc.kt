// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the SHARP_AC A/C protocol from IRremoteESP8266 v2.9.0
// (src/ir_Sharp.h, src/ir_Sharp.cpp, src/IRac.cpp).
//   Copyright 2009 Ken Shirriff
//   Copyright 2017, 2019 David Conran
//   Copyright 2019 crankyoldgit
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what IRac::sharp() uses is ported (turbo, light toggle, ion and clean off);
// timings are recorded instead of driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRSharpAc. */
internal class SharpAc {
    private val raw = bytesOf(0xAA, 0x5A, 0xCF, 0x10, 0x00, 0x01, 0x00, 0x00, 0x08, 0x80, 0x00, 0xE0, 0x01)
    private var temp = raw.bits(4, 0, 4) + MIN_TEMP
    private var savedMode = raw.bits(6, 0, 2)
    private var savedFan = raw.bits(6, 4, 3)
    private var model = if (raw.bit(11, 4)) (if (raw.bit(4, 4)) A705 else A903) else A907

    // Byte 4: Temp:4 Model@4. Byte 5: PowerSpecial:4@4. Byte 6: Mode:2 Clean@3 Fan:3@4.
    // Byte 8: Swing:3. Byte 10: Special. Byte 11: Ion@2 Model2@4. Byte 12: Sum:4@4.
    private val mode get() = raw.bits(6, 0, 2)

    private fun setSpecialByte(value: Int) = raw.set(10, value)

    private fun setPowerSpecial(value: Int) = raw.setBits(5, 4, 4, value)

    private fun clearPowerSpecial() = setPowerSpecial(raw.bits(5, 4, 4) and POWER_ON)

    fun setModel(newModel: Int) {
        if (newModel == A705 || newModel == A903) {
            model = newModel
            raw.setBit(4, 4, true)
        } else {
            model = A907
            raw.setBit(4, 4, false)
        }
        raw.setBit(11, 4, model != A907)
        setMode(mode)
    }

    fun setPower(
        on: Boolean,
        prevOn: Boolean = true,
    ) {
        setPowerSpecial(if (on) (if (prevOn) POWER_ON else POWER_ON_FROM_OFF) else POWER_OFF)
        if (raw.bit(6, 3)) setClean(false)
        setSpecialByte(SPECIAL_POWER)
    }

    fun setTemp(
        value: Int,
        save: Boolean = true,
    ) {
        when (mode) {
            AUTO, DRY -> {
                raw.set(4, 0)
                return
            }

            else -> {
                raw.set(4, if (model == A705) 0xD0 else 0xC0)
            }
        }
        val degrees = value.clamp(MIN_TEMP, MAX_TEMP)
        if (save) temp = degrees
        raw.setBits(4, 0, 4, degrees - MIN_TEMP)
        setSpecialByte(SPECIAL_TEMP_ECONO)
        clearPowerSpecial()
    }

    fun setMode(
        newMode: Int,
        save: Boolean = true,
    ) {
        val realMode = if (newMode == HEAT && (model == A705 || model == A903)) FAN else newMode
        when (realMode) {
            AUTO, DRY -> {
                setFan(FAN_AUTO, false)
                raw.setBits(6, 0, 2, realMode)
            }

            COOL, HEAT -> {
                raw.setBits(6, 0, 2, realMode)
            }

            else -> {
                setFan(FAN_AUTO, false)
                raw.setBits(6, 0, 2, AUTO)
            }
        }
        setTemp(temp, false)
        if (save) savedMode = mode
        setSpecialByte(SPECIAL_POWER)
        clearPowerSpecial()
    }

    fun setFan(
        speed: Int,
        save: Boolean = true,
    ) {
        if (speed == FAN_AUTO || speed == FAN_MIN || speed == FAN_MED || speed == FAN_HIGH || speed == FAN_MAX) {
            raw.setBits(6, 4, 3, speed)
            if (save) savedFan = speed
        } else {
            raw.setBits(6, 4, 3, FAN_AUTO)
            savedFan = FAN_AUTO
        }
        setSpecialByte(SPECIAL_FAN)
        clearPowerSpecial()
    }

    fun setSwingV(
        position: Int,
        force: Boolean = false,
    ) {
        when (position) {
            SWING_V_COANDA -> {
                if (!force && mode != HEAT) {
                    setSwingV(SWING_V_LOW)
                    return
                }
                setSpecialByte(SPECIAL_SWING)
                raw.setBits(8, 0, 3, position)
            }

            SWING_V_HIGH, SWING_V_MID, SWING_V_LOW, SWING_V_TOGGLE, SWING_V_OFF, SWING_V_LAST -> {
                setSpecialByte(SPECIAL_SWING)
                raw.setBits(8, 0, 3, position)
            }

            SWING_V_IGNORE -> {
                raw.setBits(8, 0, 3, position)
            }
        }
    }

    fun setIon(on: Boolean) {
        raw.setBit(11, 2, on)
        clearPowerSpecial()
        if (on) setSpecialByte(SPECIAL_SWING)
    }

    fun setLightToggle(on: Boolean) {
        if (model != A907) {
            if (on) setSpecialByte(SPECIAL_TEMP_ECONO)
            setPowerSpecial(if (on) POWER_SET_SPECIAL_ON else POWER_SET_SPECIAL_OFF)
        }
    }

    fun setClean(on: Boolean) {
        if (on) {
            setMode(DRY, false)
            setPower(true, false)
        } else {
            setMode(savedMode, false)
            setFan(savedFan, false)
        }
        raw.setBit(6, 3, on)
        clearPowerSpecial()
    }

    private fun fixedRaw(): ByteArray {
        var x = raw.xorBytes(0, 12)
        x = x xor (raw.u8(12) and 0xF)
        x = x xor (x ushr 4)
        raw.setBits(12, 4, 4, x and 0xF)
        return raw
    }

    fun send(tx: IrSend) =
        tx.sendGeneric(
            HDR_MARK,
            HDR_SPACE,
            BIT_MARK,
            ONE_SPACE,
            BIT_MARK,
            ZERO_SPACE,
            BIT_MARK,
            100_000,
            fixedRaw(),
            13,
            38_000,
            false,
            0,
            50,
        )

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val A907 = 1
        const val A705 = 2
        const val A903 = 3
        const val MIN_TEMP = 15
        const val MAX_TEMP = 30
        const val POWER_ON_FROM_OFF = 1
        const val POWER_OFF = 2
        const val POWER_ON = 3
        const val POWER_SET_SPECIAL_ON = 6
        const val POWER_SET_SPECIAL_OFF = 7
        const val AUTO = 0b00
        const val FAN = 0b00
        const val DRY = 0b11
        const val COOL = 0b10
        const val HEAT = 0b01
        const val FAN_AUTO = 0b010
        const val FAN_MIN = 0b100
        const val FAN_MED = 0b011
        const val FAN_A705_LOW = 0b011
        const val FAN_HIGH = 0b101
        const val FAN_A705_MED = 0b101
        const val FAN_MAX = 0b111
        const val SWING_V_IGNORE = 0b000
        const val SWING_V_HIGH = 0b001
        const val SWING_V_OFF = 0b010
        const val SWING_V_MID = 0b011
        const val SWING_V_LOW = 0b100
        const val SWING_V_LAST = 0b101
        const val SWING_V_COANDA = 0b110
        const val SWING_V_TOGGLE = 0b111
        const val SPECIAL_POWER = 0x00
        const val SPECIAL_TEMP_ECONO = 0x04
        const val SPECIAL_FAN = 0x05
        const val SPECIAL_SWING = 0x06
        private const val HDR_MARK = 3800
        private const val HDR_SPACE = 1900
        private const val BIT_MARK = 470
        private const val ZERO_SPACE = 500
        private const val ONE_SPACE = 1400

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.COOL -> COOL
                StdMode.HEAT -> HEAT
                StdMode.DRY -> DRY
                else -> AUTO
            }

        fun convertFan(
            speed: StdFan,
            model: Int,
        ): Int {
            if (model == A705 || model == A903) {
                if (speed == StdFan.LOW) return FAN_A705_LOW
                if (speed == StdFan.MEDIUM) return FAN_A705_MED
            }
            return when (speed) {
                StdFan.MIN, StdFan.LOW -> FAN_MIN
                StdFan.MEDIUM -> FAN_MED
                StdFan.HIGH -> FAN_HIGH
                StdFan.MAX -> FAN_MAX
                else -> FAN_AUTO
            }
        }

        fun convertSwingV(position: StdSwingV): Int =
            when (position) {
                StdSwingV.HIGHEST, StdSwingV.HIGH -> SWING_V_HIGH
                StdSwingV.MIDDLE -> SWING_V_MID
                StdSwingV.LOW -> SWING_V_LOW
                StdSwingV.LOWEST -> SWING_V_COANDA
                StdSwingV.AUTO -> SWING_V_TOGGLE
                StdSwingV.OFF -> SWING_V_OFF
                else -> SWING_V_IGNORE
            }

        /** IRac::sharp() with turbo, light toggle, ion and clean off. */
        fun irac(
            model: Int,
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = SharpAc()
            ac.setModel(model)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan, model))
            if (i.swingv != i.prevSwingv) ac.setSwingV(convertSwingV(i.swingv))
            ac.setIon(false)
            ac.setLightToggle(false)
            ac.setMode(convertMode(i.mode))
            ac.setClean(false)
            ac.setPower(i.power, i.prevPower)
            ac.send(tx)
            return ac.hex()
        }
    }
}
