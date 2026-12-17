// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the HAIER_AC, HAIER_AC_YRW02, HAIER_AC160 and HAIER_AC176 A/C protocols from
// IRremoteESP8266 v2.9.0 (src/ir_Haier.h, src/ir_Haier.cpp, src/IRac.cpp).
//   Copyright 2018-2021 crankyoldgit
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what IRac::haier(), IRac::haierYrwo2(), IRac::haier160() and
// IRac::haier176() use is ported (Celsius, horizontal swing middle, health, turbo, quiet,
// clean, sleep and light toggle off, no clock); timings are recorded instead of driving a
// GPIO pin.
package app.airremote.ircodec.irac

/** Sender shared by every Haier protocol: IRsend::sendHaierAC() with no repeat. */
internal object HaierSend {
    private const val HDR = 3000
    private const val HDR_GAP = 4300
    private const val BIT_MARK = 520
    private const val ONE_SPACE = 1650
    private const val ZERO_SPACE = 650
    private const val MIN_GAP = 150_000

    fun send(
        tx: IrSend,
        data: ByteArray,
        nbytes: Int,
    ) {
        tx.enableIROut(38_000)
        tx.mark(HDR)
        tx.space(HDR)
        tx.sendGeneric(
            HDR,
            HDR_GAP,
            BIT_MARK,
            ONE_SPACE,
            BIT_MARK,
            ZERO_SPACE,
            BIT_MARK,
            MIN_GAP,
            data,
            nbytes,
            38,
            true,
            0,
            50,
        )
    }
}

/** IRHaierAC. */
internal class HaierAc {
    private val raw = ByteArray(9)

    init {
        raw.set(0, PREFIX)
        raw.setBit(2, 5, true) // unknown
        raw.setBits(4, 0, 5, 12) // OffHours
        raw.setBits(1, 4, 4, DEF_TEMP - MIN_TEMP)
        raw.setBits(5, 6, 2, 3) // Fan
        raw.setBits(1, 0, 4, CMD_ON)
    }

    // Byte 1: Command:4 Temp:4@4. Byte 2: SwingV:2@6. Byte 4: Health@5. Byte 5: Fan:2@6.
    // Byte 6: Mode:3@5. Byte 7: Sleep@6.
    private fun setCommandBits(command: Int) = raw.setBits(1, 0, 4, command)

    fun setCommand(command: Int) {
        if (command in VALID_COMMANDS) setCommandBits(command)
    }

    private fun getFan(): Int =
        when (raw.bits(5, 6, 2)) {
            1 -> FAN_HIGH
            2 -> FAN_MED
            3 -> FAN_LOW
            else -> FAN_AUTO
        }

    fun setFan(speed: Int) {
        val newSpeed =
            when (speed) {
                FAN_LOW -> 3
                FAN_MED -> 2
                FAN_HIGH -> 1
                else -> FAN_AUTO
            }
        if (speed != getFan()) setCommandBits(CMD_FAN)
        raw.setBits(5, 6, 2, newSpeed)
    }

    fun setMode(mode: Int) {
        setCommandBits(CMD_MODE)
        raw.setBits(6, 5, 3, if (mode > FAN) AUTO else mode)
    }

    fun setTemp(degrees: Int) {
        val temp = degrees.clamp(MIN_TEMP, MAX_TEMP)
        val old = raw.bits(1, 4, 4) + MIN_TEMP
        if (old == temp) return
        setCommandBits(if (old > temp) CMD_TEMP_DOWN else CMD_TEMP_UP)
        raw.setBits(1, 4, 4, temp - MIN_TEMP)
    }

    fun setHealth(on: Boolean) {
        setCommandBits(CMD_HEALTH)
        raw.setBit(4, 5, on)
    }

    fun setSleep(on: Boolean) {
        setCommandBits(CMD_SLEEP)
        raw.setBit(7, 6, on)
    }

    fun setSwingV(state: Int) {
        if (state == raw.bits(2, 6, 2)) return
        if (state in SWING_V_OFF..SWING_V_CHG) {
            setCommandBits(CMD_SWING)
            raw.setBits(2, 6, 2, state)
        }
    }

    private fun fixedRaw(): ByteArray {
        raw.set(8, raw.sumBytes(0, 8))
        return raw
    }

    fun send(tx: IrSend) = HaierSend.send(tx, fixedRaw(), 9)

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val PREFIX = 0b10100101
        const val MIN_TEMP = 16
        const val DEF_TEMP = 25
        const val MAX_TEMP = 30
        const val CMD_OFF = 0b0000
        const val CMD_ON = 0b0001
        const val CMD_MODE = 0b0010
        const val CMD_FAN = 0b0011
        const val CMD_TEMP_UP = 0b0110
        const val CMD_TEMP_DOWN = 0b0111
        const val CMD_SLEEP = 0b1000
        const val CMD_HEALTH = 0b1100
        const val CMD_SWING = 0b1101
        private val VALID_COMMANDS =
            setOf(0b0000, 0b0001, 0b0010, 0b0011, 0b0110, 0b0111, 0b1000, 0b1001, 0b1010, 0b1100, 0b1101)
        const val SWING_V_OFF = 0b00
        const val SWING_V_UP = 0b01
        const val SWING_V_DOWN = 0b10
        const val SWING_V_CHG = 0b11
        const val AUTO = 0
        const val COOL = 1
        const val DRY = 2
        const val HEAT = 3
        const val FAN = 4
        const val FAN_AUTO = 0
        const val FAN_LOW = 1
        const val FAN_MED = 2
        const val FAN_HIGH = 3

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.COOL -> COOL
                StdMode.HEAT -> HEAT
                StdMode.DRY -> DRY
                StdMode.FAN -> FAN
                else -> AUTO
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN, StdFan.LOW -> FAN_LOW
                StdFan.MEDIUM -> FAN_MED
                StdFan.HIGH, StdFan.MAX -> FAN_HIGH
                else -> FAN_AUTO
            }

        fun convertSwingV(position: StdSwingV): Int =
            when (position) {
                StdSwingV.HIGHEST, StdSwingV.HIGH, StdSwingV.MIDDLE -> SWING_V_UP
                StdSwingV.LOW, StdSwingV.LOWEST -> SWING_V_DOWN
                StdSwingV.OFF -> SWING_V_OFF
                else -> SWING_V_CHG
            }

        /** IRac::haier() with health and sleep off and no clock. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = HaierAc()
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingV(convertSwingV(i.swingv))
            ac.setHealth(false)
            ac.setSleep(false)
            ac.setCommand(if (i.power) CMD_ON else CMD_OFF)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/**
 * IRHaierAC176, IRHaierACYRW02 (its first 14 bytes) and IRHaierAC160, which share the layout of
 * their first 14 bytes. [ac160] selects the 160-bit variant's extra fields.
 */
internal class HaierAc176(
    private val ac160: Boolean,
) {
    private val raw = ByteArray(if (ac160) 20 else 22)

    init {
        raw.set(0, MODEL_A)
        raw.setBits(1, 4, 4, DEF_TEMP_C - MIN_TEMP_C)
        if (ac160) {
            raw.set(14, AC160_PREFIX)
            setClean(false)
        } else {
            raw.set(14, AC176_PREFIX)
            raw.setBit(3, 1, true) // Health
        }
        setFan(FAN_AUTO)
        raw.setBit(4, 6, true) // Power
        raw.setBits(12, 0, 5, BUTTON_POWER)
    }

    // Byte 1: SwingV:4 Temp:4@4. Byte 2: SwingH:3@5. Byte 3: Health@1. Byte 4: Power@6
    // AuxHeating@7 (160). Byte 5: Fan:3@5. Byte 6: Turbo@6 Quiet@7. Byte 7: Mode:3@5.
    // Byte 8: Sleep@7. Byte 10: ExtraDegreeF@0 Clean@4 (160) UseFahrenheit@5. Byte 12: Button:5.
    // 176: byte 16 Fan2:2@6. 160: byte 15 Clean2@6, byte 16 Fan2:3@5.
    private var button: Int
        get() = raw.bits(12, 0, 5)
        set(value) = raw.setBits(12, 0, 5, value)

    private val mode get() = raw.bits(7, 5, 3)

    fun setModel(model: Int) {
        button = BUTTON_CFAB
        raw.set(0, if (model == V9014557_B) MODEL_B else MODEL_A)
    }

    fun setMode(newMode: Int) {
        when (newMode) {
            AUTO, DRY, FAN -> {
                raw.setBit(6, 6, false)
                raw.setBit(6, 7, false)
                button = BUTTON_MODE
                raw.setBits(7, 5, 3, newMode)
            }

            COOL, HEAT -> {
                button = BUTTON_MODE
                raw.setBits(7, 5, 3, newMode)
            }

            else -> {
                setMode(AUTO)
            }
        }
        if (ac160) raw.setBit(4, 7, mode == HEAT)
    }

    fun setUseFahrenheit(on: Boolean) = raw.setBit(10, 5, on)

    /** setTemp() in Celsius; IRac never asks for Fahrenheit here. */
    fun setTemp(degree: Int) {
        val useF = raw.bit(10, 5)
        val old = if (!useF) raw.bits(1, 4, 4) + MIN_TEMP_C else fahrenheitTemp()
        if (old == degree) return
        button = if (!useF) (if (old > degree) BUTTON_TEMP_DOWN else BUTTON_TEMP_UP) else BUTTON_CFAB
        raw.setBit(10, 5, false)
        raw.setBits(1, 4, 4, degree.clamp(MIN_TEMP_C, MAX_TEMP_C) - MIN_TEMP_C)
    }

    private fun fahrenheitTemp(): Int {
        var degree = (raw.bits(1, 4, 4) * 2 + MIN_TEMP_F + raw.bits(10, 0, 1)) and 0xFF
        if (degree >= 77) degree--
        if (degree >= 79) degree--
        return degree
    }

    fun setHealth(on: Boolean) {
        button = BUTTON_HEALTH
        raw.setBit(3, 1, on)
    }

    fun setPower(on: Boolean) {
        button = BUTTON_POWER
        raw.setBit(4, 6, on)
    }

    fun setSleep(on: Boolean) {
        button = BUTTON_SLEEP
        raw.setBit(8, 7, on)
    }

    fun setTurbo(on: Boolean) {
        if (mode == COOL || mode == HEAT) {
            raw.setBit(6, 6, on)
            button = BUTTON_TURBO
            if (on) raw.setBit(6, 7, false)
        }
    }

    fun setQuiet(on: Boolean) {
        if (mode == COOL || mode == HEAT) {
            raw.setBit(6, 7, on)
            button = BUTTON_TURBO
            if (on) raw.setBit(6, 6, false)
        }
    }

    fun setFan(speed: Int) {
        if (speed == FAN_LOW || speed == FAN_MED || speed == FAN_HIGH || speed == FAN_AUTO) {
            raw.setBits(5, 5, 3, speed)
            val fan2 = if (speed == FAN_AUTO) 0 else speed
            if (ac160) raw.setBits(16, 5, 3, fan2) else raw.setBits(16, 6, 2, fan2)
            button = BUTTON_FAN
        }
    }

    /** IRHaierAC176::setSwingV() or IRHaierAC160::setSwingV(). */
    fun setSwingV(pos: Int) {
        if (ac160) {
            if (pos in AC160_SWING_V_VALUES) {
                button = BUTTON_SWING_V
                raw.setBits(1, 0, 4, pos)
            }
            return
        }
        if (pos !in SWING_V_VALUES) return
        button = BUTTON_SWING_V
        var newPos = pos
        if (pos == SWING_V_MIDDLE && mode == HEAT) newPos = SWING_V_BOTTOM
        if (pos == SWING_V_BOTTOM && mode != HEAT) newPos = SWING_V_MIDDLE
        raw.setBits(1, 0, 4, newPos)
    }

    fun setSwingH(pos: Int) {
        if (pos in SWING_H_VALUES) {
            button = BUTTON_SWING_H
            raw.setBits(2, 5, 3, pos)
        }
    }

    fun setClean(on: Boolean) {
        button = BUTTON_CLEAN
        raw.setBit(10, 4, on)
        raw.setBit(15, 6, on)
    }

    fun setLightToggle(on: Boolean) {
        button = if (on) BUTTON_LIGHT else BUTTON_POWER
    }

    private fun fixedRaw(): ByteArray {
        raw.set(13, raw.sumBytes(0, 13))
        raw.set(raw.size - 1, raw.sumBytes(14, raw.size - 14 - 1))
        return raw
    }

    fun send(
        tx: IrSend,
        nbytes: Int = raw.size,
    ) = HaierSend.send(tx, fixedRaw(), nbytes)

    fun hex(nbytes: Int = raw.size): String = fixedRaw().hex(nbytes)

    companion object {
        const val V9014557_A = 1
        const val V9014557_B = 2
        const val MODEL_A = 0xA6
        const val MODEL_B = 0x59
        const val AC176_PREFIX = 0xB7
        const val AC160_PREFIX = 0xB5
        const val MIN_TEMP_C = 16
        const val MAX_TEMP_C = 30
        const val MIN_TEMP_F = 60
        const val DEF_TEMP_C = 25
        const val SWING_V_OFF = 0x0
        const val SWING_V_TOP = 0x1
        const val SWING_V_MIDDLE = 0x2
        const val SWING_V_BOTTOM = 0x3
        const val SWING_V_DOWN = 0xA
        const val SWING_V_AUTO = 0xC
        private val SWING_V_VALUES =
            setOf(SWING_V_OFF, SWING_V_AUTO, SWING_V_TOP, SWING_V_MIDDLE, SWING_V_BOTTOM, SWING_V_DOWN)
        const val AC160_SWING_V_OFF = 0b0000
        const val AC160_SWING_V_TOP = 0b0001
        const val AC160_SWING_V_HIGH = 0b0100
        const val AC160_SWING_V_MIDDLE = 0b0110
        const val AC160_SWING_V_LOW = 0b1000
        const val AC160_SWING_V_LOWEST = 0b0011
        const val AC160_SWING_V_AUTO = 0b1100
        private val AC160_SWING_V_VALUES = setOf(0b0000, 0b0001, 0b0010, 0b0100, 0b0110, 0b1000, 0b0011, 0b1100)
        const val SWING_H_MIDDLE = 0x0
        private val SWING_H_VALUES = setOf(0x0, 0x3, 0x4, 0x5, 0x6, 0x7)
        const val FAN_HIGH = 0b001
        const val FAN_MED = 0b010
        const val FAN_LOW = 0b011
        const val FAN_AUTO = 0b101
        const val AUTO = 0b000
        const val COOL = 0b001
        const val DRY = 0b010
        const val HEAT = 0b100
        const val FAN = 0b110
        const val BUTTON_TEMP_UP = 0b00000
        const val BUTTON_TEMP_DOWN = 0b00001
        const val BUTTON_SWING_V = 0b00010
        const val BUTTON_SWING_H = 0b00011
        const val BUTTON_FAN = 0b00100
        const val BUTTON_POWER = 0b00101
        const val BUTTON_MODE = 0b00110
        const val BUTTON_HEALTH = 0b00111
        const val BUTTON_TURBO = 0b01000
        const val BUTTON_SLEEP = 0b01011
        const val BUTTON_LIGHT = 0b10101
        const val BUTTON_CLEAN = 0b11001
        const val BUTTON_CFAB = 0b11010

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.COOL -> COOL
                StdMode.HEAT -> HEAT
                StdMode.DRY -> DRY
                StdMode.FAN -> FAN
                else -> AUTO
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN, StdFan.LOW -> FAN_LOW
                StdFan.MEDIUM -> FAN_MED
                StdFan.HIGH, StdFan.MAX -> FAN_HIGH
                else -> FAN_AUTO
            }

        fun convertSwingV(position: StdSwingV): Int =
            when (position) {
                StdSwingV.HIGHEST, StdSwingV.HIGH -> SWING_V_TOP
                StdSwingV.MIDDLE -> SWING_V_MIDDLE
                StdSwingV.LOW -> SWING_V_DOWN
                StdSwingV.LOWEST -> SWING_V_BOTTOM
                StdSwingV.OFF -> SWING_V_OFF
                else -> SWING_V_AUTO
            }

        fun convertSwingV160(position: StdSwingV): Int =
            when (position) {
                StdSwingV.HIGHEST -> AC160_SWING_V_TOP
                StdSwingV.HIGH -> AC160_SWING_V_HIGH
                StdSwingV.MIDDLE -> AC160_SWING_V_MIDDLE
                StdSwingV.LOW -> AC160_SWING_V_LOW
                StdSwingV.LOWEST -> AC160_SWING_V_LOWEST
                StdSwingV.OFF -> AC160_SWING_V_OFF
                else -> AC160_SWING_V_AUTO
            }

        private fun common(
            ac: HaierAc176,
            i: StdIn,
        ) {
            ac.setMode(convertMode(i.mode))
            ac.setUseFahrenheit(false)
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
        }

        /** IRac::haier176() in Celsius with horizontal swing middle and options off. */
        fun irac176(
            model: Int,
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = HaierAc176(ac160 = false)
            ac.setModel(model)
            common(ac, i)
            ac.setSwingV(convertSwingV(i.swingv))
            ac.setSwingH(SWING_H_MIDDLE)
            ac.setQuiet(false)
            ac.setTurbo(false)
            ac.setHealth(false)
            ac.setSleep(false)
            ac.setPower(i.power)
            ac.send(tx)
            return ac.hex()
        }

        /** IRac::haierYrwo2(): the 176-bit class sending its first 14 bytes. */
        fun iracYrw02(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = HaierAc176(ac160 = false)
            common(ac, i)
            ac.setSwingV(convertSwingV(i.swingv))
            ac.setSwingH(SWING_H_MIDDLE)
            ac.setQuiet(false)
            ac.setTurbo(false)
            ac.setHealth(false)
            ac.setSleep(false)
            ac.setPower(i.power)
            ac.send(tx, 14)
            return ac.hex(14)
        }

        /** IRac::haier160() in Celsius with options off and the light left as it is. */
        fun irac160(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = HaierAc176(ac160 = true)
            common(ac, i)
            ac.setSwingV(convertSwingV160(i.swingv))
            ac.setQuiet(false)
            ac.setTurbo(false)
            ac.setHealth(false)
            ac.setClean(false)
            ac.setSleep(false)
            ac.setPower(i.power)
            ac.setLightToggle(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}
