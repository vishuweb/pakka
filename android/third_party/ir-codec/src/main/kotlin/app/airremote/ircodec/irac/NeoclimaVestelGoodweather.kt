// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the NEOCLIMA, VESTEL_AC and GOODWEATHER A/C protocols from IRremoteESP8266
// v2.9.0 (src/ir_Neoclima.*, src/ir_Vestel.*, src/ir_Goodweather.*, src/IRac.cpp).
//   Copyright 2019 David Conran
//   Copyright 2019-2020 David Conran (Neoclima)
//   Copyright 2018 Erdem U. Altinyurt (Vestel)
//   Copyright 2019 ribeirodanielf (Goodweather)
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what IRac::neoclima(), IRac::vestel() and IRac::goodweather() use is ported
// (Celsius, horizontal swing, turbo, econo, light, ion and sleep off, no clock); timings are
// recorded instead of driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRNeoclimaAc. */
internal class NeoclimaAc {
    private val raw =
        ByteArray(12).also {
            bytesOf(0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x6A, 0x00, 0x2A, 0xA5).copyInto(it)
        }

    // Byte 1: Ion@2. Byte 3: Light@0 Turbo@3 Econo@4. Byte 5: Button:5. Byte 7: Sleep@0 Power@1
    // SwingV:2@2 SwingH@4 Fan:2@5 UseFah@7. Byte 9: Temp:5 Mode:3@5. Byte 11: Sum.
    private fun setButton(button: Int) = raw.setBits(5, 0, 5, button)

    fun setPower(on: Boolean) {
        setButton(BUTTON_POWER)
        raw.setBit(7, 1, on)
    }

    fun setMode(mode: Int) {
        if (mode == DRY) setFan(FAN_LOW)
        raw.setBits(9, 5, 3, if (mode in AUTO..HEAT) mode else AUTO)
        setButton(BUTTON_MODE)
    }

    /** setTemp() in Celsius. */
    fun setTemp(temp: Int) {
        val oldTemp = raw.bits(9, 0, 5) + if (!raw.bit(7, 7)) MIN_TEMP_C else MIN_TEMP_F
        raw.setBit(7, 7, false)
        val newTemp = temp.clamp(MIN_TEMP_C, MAX_TEMP_C)
        if (oldTemp > newTemp) {
            setButton(BUTTON_TEMP_DOWN)
        } else if (newTemp > oldTemp) {
            setButton(BUTTON_TEMP_UP)
        }
        raw.setBits(9, 0, 5, newTemp - MIN_TEMP_C)
    }

    fun setFan(speed: Int) {
        setButton(BUTTON_FAN_SPEED)
        if (raw.bits(9, 5, 3) == DRY) {
            raw.setBits(7, 5, 2, FAN_LOW)
            return
        }
        raw.setBits(7, 5, 2, if (speed in FAN_AUTO..FAN_LOW) speed else FAN_AUTO)
    }

    fun setSwingV(on: Boolean) {
        setButton(BUTTON_SWING)
        raw.setBits(7, 2, 2, if (on) SWING_V_ON else SWING_V_OFF)
    }

    fun setSwingH(on: Boolean) {
        setButton(BUTTON_AIR_FLOW)
        raw.setBit(7, 4, !on)
    }

    fun setTurbo(on: Boolean) {
        setButton(BUTTON_TURBO)
        raw.setBit(3, 3, on)
    }

    fun setLight(on: Boolean) {
        setButton(BUTTON_LIGHT)
        raw.setBit(3, 0, on)
    }

    fun setEcono(on: Boolean) {
        setButton(BUTTON_ECONO)
        raw.setBit(3, 4, on)
    }

    fun setIon(on: Boolean) {
        setButton(BUTTON_ION)
        raw.setBit(1, 2, on)
    }

    fun setSleep(on: Boolean) {
        setButton(BUTTON_SLEEP)
        raw.setBit(7, 0, on)
    }

    private fun fixedRaw(): ByteArray {
        raw.set(11, raw.sumBytes(0, 11))
        return raw
    }

    /** IRsend::sendNeoclima() with no repeat. */
    fun send(tx: IrSend) {
        tx.enableIROut(38)
        tx.sendGeneric(
            HDR_MARK,
            HDR_SPACE,
            BIT_MARK,
            ONE_SPACE,
            BIT_MARK,
            ZERO_SPACE,
            BIT_MARK,
            HDR_SPACE,
            fixedRaw(),
            12,
            38_000,
            false,
            0,
            50,
        )
        tx.mark(BIT_MARK)
        tx.space(100_000)
    }

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val BUTTON_POWER = 0x00
        const val BUTTON_MODE = 0x01
        const val BUTTON_TEMP_UP = 0x02
        const val BUTTON_TEMP_DOWN = 0x03
        const val BUTTON_SWING = 0x04
        const val BUTTON_FAN_SPEED = 0x05
        const val BUTTON_AIR_FLOW = 0x07
        const val BUTTON_SLEEP = 0x09
        const val BUTTON_TURBO = 0x0A
        const val BUTTON_LIGHT = 0x0B
        const val BUTTON_ECONO = 0x0D
        const val BUTTON_ION = 0x14
        const val SWING_V_ON = 0b01
        const val SWING_V_OFF = 0b10
        const val FAN_AUTO = 0b00
        const val FAN_HIGH = 0b01
        const val FAN_MED = 0b10
        const val FAN_LOW = 0b11
        const val MIN_TEMP_C = 16
        const val MAX_TEMP_C = 32
        const val MIN_TEMP_F = 61
        const val AUTO = 0b000
        const val COOL = 0b001
        const val DRY = 0b010
        const val FAN = 0b011
        const val HEAT = 0b100
        private const val HDR_MARK = 6112
        private const val HDR_SPACE = 7391
        private const val BIT_MARK = 537
        private const val ONE_SPACE = 1651
        private const val ZERO_SPACE = 571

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

        /** IRac::neoclima() in Celsius with horizontal swing and every option off. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = NeoclimaAc()
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingV(i.swingv != StdSwingV.OFF)
            ac.setSwingH(false)
            ac.setTurbo(false)
            ac.setLight(false)
            ac.setEcono(false)
            ac.setIon(false)
            ac.setSleep(false)
            ac.setPower(i.power)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRVestelAc. */
internal class VestelAc {
    private val cmd = U64(STATE_DEFAULT)
    private val time = U64(TIME_STATE_DEFAULT)

    // Command word: Signature:12 CmdSum:8@12 Swing:4@20 TurboSleep:4@24 Temp:4@36 Fan:4@40
    // Mode:3@44 Ion@50 Power:2@52 UseCmd@54. Time word: TimeSum:8@12.
    fun setPower(on: Boolean) {
        cmd[52, 2] = if (on) 0b11 else 0b00
        cmd.setBit(54, true)
    }

    fun setTemp(temp: Int) {
        cmd[36, 4] = temp.clamp(MIN_TEMP_C, MAX_TEMP) - MIN_TEMP_H
        cmd.setBit(54, true)
    }

    fun setFan(fan: Int) {
        cmd[40, 4] = if (fan in FANS) fan else FAN_AUTO
        cmd.setBit(54, true)
    }

    fun setMode(mode: Int) {
        cmd[44, 3] = if (mode in AUTO..HEAT) mode else AUTO
        cmd.setBit(54, true)
    }

    fun setSwing(on: Boolean) {
        cmd[20, 4] = if (on) SWING else 0xF
        cmd.setBit(54, true)
    }

    fun setTurbo(on: Boolean) {
        cmd[24, 4] = if (on) TURBO else NORMAL
        cmd.setBit(54, true)
    }

    fun setSleep(on: Boolean) {
        cmd[24, 4] = if (on) SLEEP else NORMAL
        cmd.setBit(54, true)
    }

    fun setIon(on: Boolean) {
        cmd.setBit(50, on)
        cmd.setBit(54, true)
    }

    private fun raw(): Long {
        cmd[12, 8] = calcChecksum(cmd.raw)
        time[12, 8] = calcChecksum(time.raw)
        return if (cmd.bit(54)) cmd.raw else time.raw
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
            raw(),
            BITS,
            38,
            false,
            0,
            50,
        )

    fun hex(): String = raw().hex16()

    companion object {
        const val MIN_TEMP_H = 16
        const val MIN_TEMP_C = 18
        const val MAX_TEMP = 30
        const val AUTO = 0
        const val COOL = 1
        const val DRY = 2
        const val FAN = 3
        const val HEAT = 4
        const val FAN_AUTO = 1
        const val FAN_LOW = 5
        const val FAN_MED = 9
        const val FAN_HIGH = 0xB
        private val FANS = setOf(FAN_LOW, FAN_MED, FAN_HIGH, 0xC, 0xD, FAN_AUTO)
        const val NORMAL = 1
        const val SLEEP = 3
        const val TURBO = 7
        const val SWING = 0xA
        private const val STATE_DEFAULT = 0x0F00D9001FEF201L
        private const val TIME_STATE_DEFAULT = 0x201L
        private const val BITS = 56
        private const val HDR_MARK = 3110
        private const val HDR_SPACE = 9066
        private const val BIT_MARK = 520
        private const val ONE_SPACE = 1535
        private const val ZERO_SPACE = 480

        fun calcChecksum(state: Long): Int = 0xFF - countBits(state ushr 20, 44, true, 2)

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

        /** IRac::vestel() with turbo, ion and sleep off, no clock. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = VestelAc()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwing(i.swingv != StdSwingV.OFF)
            ac.setTurbo(false)
            ac.setIon(false)
            ac.setSleep(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRGoodweatherAc. */
internal class GoodweatherAc {
    private val s = U64(0xD50000000000L)

    // Byte 1: Light@0 Turbo@3. Byte 2: Command:4. Byte 3: Sleep@0 Power@1 Swing:2@2 Fan:2@5.
    // Byte 4: Temp:4 Mode:3@5.
    private fun setCommand(command: Int) {
        s[16, 4] = command
    }

    private val temp get() = s[32, 4] + TEMP_MIN

    fun setPower(on: Boolean) {
        setCommand(CMD_POWER)
        s.setBit(25, on)
    }

    fun setTemp(value: Int) {
        val newTemp = value.clamp(TEMP_MIN, TEMP_MAX)
        if (newTemp > temp) setCommand(CMD_UP_TEMP)
        if (newTemp < temp) setCommand(CMD_DOWN_TEMP)
        s[32, 4] = newTemp - TEMP_MIN
    }

    fun setFan(speed: Int) {
        setCommand(CMD_FAN)
        s[29, 2] = if (speed in FAN_AUTO..FAN_LOW) speed else FAN_AUTO
    }

    fun setMode(mode: Int) {
        setCommand(CMD_MODE)
        s[37, 3] = if (mode in AUTO..HEAT) mode else AUTO
    }

    fun setLight(toggle: Boolean) {
        setCommand(CMD_LIGHT)
        s.setBit(8, toggle)
    }

    fun setSleep(toggle: Boolean) {
        setCommand(CMD_SLEEP)
        s.setBit(24, toggle)
    }

    fun setTurbo(toggle: Boolean) {
        setCommand(CMD_TURBO)
        s.setBit(11, toggle)
    }

    fun setSwing(speed: Int) {
        setCommand(CMD_SWING)
        s[26, 2] = if (speed == SWING_OFF || speed == SWING_SLOW || speed == SWING_FAST) speed else SWING_OFF
    }

    /** IRsend::sendGoodweather() with no repeat: every byte, LSB first, then its inverse. */
    fun send(tx: IrSend) {
        tx.enableIROut(38)
        tx.mark(HDR_MARK)
        tx.space(HDR_SPACE)
        var i = 0
        while (i < BITS) {
            val chunk = ((s.raw ushr i) and 0xFF).toInt()
            val both = ((chunk.inv() shl 8) or chunk) and 0xFFFF
            tx.sendData(BIT_MARK, ONE_SPACE, BIT_MARK, ZERO_SPACE, both.toLong(), 16, false)
            i += 8
        }
        tx.mark(BIT_MARK)
        tx.space(HDR_SPACE)
        tx.mark(BIT_MARK)
        tx.space(100_000)
    }

    fun hex(): String = s.raw.hex16()

    companion object {
        const val AUTO = 0b000
        const val COOL = 0b001
        const val DRY = 0b010
        const val FAN = 0b011
        const val HEAT = 0b100
        const val SWING_FAST = 0b00
        const val SWING_SLOW = 0b01
        const val SWING_OFF = 0b10
        const val FAN_AUTO = 0b00
        const val FAN_HIGH = 0b01
        const val FAN_MED = 0b10
        const val FAN_LOW = 0b11
        const val TEMP_MIN = 16
        const val TEMP_MAX = 31
        const val CMD_POWER = 0x00
        const val CMD_MODE = 0x01
        const val CMD_UP_TEMP = 0x02
        const val CMD_DOWN_TEMP = 0x03
        const val CMD_SWING = 0x04
        const val CMD_FAN = 0x05
        const val CMD_SLEEP = 0x09
        const val CMD_TURBO = 0x0A
        const val CMD_LIGHT = 0x0B
        private const val BITS = 48
        private const val BIT_MARK = 580
        private const val ONE_SPACE = 580
        private const val ZERO_SPACE = 1860
        private const val HDR_MARK = 6820
        private const val HDR_SPACE = 6820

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

        /** IRac::goodweather() with turbo, light toggle and sleep off. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = GoodweatherAc()
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwing(if (i.swingv == StdSwingV.OFF) SWING_OFF else SWING_SLOW)
            ac.setTurbo(false)
            ac.setLight(false)
            ac.setSleep(false)
            ac.setPower(i.power)
            ac.send(tx)
            return ac.hex()
        }
    }
}
