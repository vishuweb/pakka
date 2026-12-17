// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the BOSCH144 and EUROM A/C protocols from IRremoteESP8266 v2.9.0
// (src/ir_Bosch.*, src/ir_Eurom.*, src/IRac.cpp).
//   Copyright 2022 David Conran, Copyright 2022 Nico Thien (Bosch)
//   Copyright 2025 GottemHams (Eurom)
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what IRac::bosch144() and IRac::eurom() use is ported (Celsius, quiet and
// sleep off, no timers); timings are recorded instead of driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRBosch144AC. */
internal class Bosch144Ac {
    private val raw = DEFAULT_STATE.copyOf()
    private var powerFlag = true

    // Bytes 2/8: Fan:3@5. Bytes 4/10: Mode:2@2 Temp:4@4. Byte 13: ModeS3@0 FanS3:6@1.
    // Byte 14: TempS4@5 Quiet@7. Byte 15: UseFahrenheit@0 TempS3@4. Byte 17: checksum.
    fun setPower(on: Boolean) {
        powerFlag = on
    }

    private fun setTempRaw(code: Int) {
        raw.setBits(4, 4, 4, code ushr 2)
        raw.setBits(10, 4, 4, code ushr 2)
        raw.setBits(15, 4, 1, code ushr 1)
        raw.setBits(14, 5, 1, code)
    }

    /** setTemp() in Celsius. */
    fun setTemp(temp: Int) {
        setTempRaw(CELSIUS_MAP[temp.clamp(CELSIUS_MIN, CELSIUS_MAX) - CELSIUS_MIN])
        raw.setBit(15, 0, false)
    }

    fun setFan(speed: Int) {
        raw.setBits(2, 5, 3, speed ushr 6)
        raw.setBits(8, 5, 3, speed ushr 6)
        raw.setBits(13, 1, 6, speed and 0b111111)
    }

    fun setMode(mode: Int) {
        raw.setBits(4, 2, 2, mode ushr 1)
        raw.setBits(10, 2, 2, mode ushr 1)
        raw.setBits(13, 0, 1, mode and 0b1)
        if (mode == AUTO || mode == DRY) {
            raw.setBits(2, 5, 3, 0)
            raw.setBits(8, 5, 3, 0)
            raw.setBits(13, 1, 6, FAN_AUTO0)
        }
    }

    fun setQuiet(on: Boolean) {
        raw.setBit(14, 7, on)
        if (on) setFan(FAN_AUTO)
    }

    private fun fixedRaw(): ByteArray {
        for (i in 0..10 step 2) raw.set(i + 1, raw.u8(i).inv())
        raw.set(17, raw.sumBytes(12, 5))
        return raw
    }

    /** IRsend::sendBosch144() with no repeat. "Off" is a fixed 96-bit message. */
    fun send(tx: IrSend) {
        val data = if (powerFlag) fixedRaw() else OFF
        tx.enableIROut(38_000)
        var offset = 0
        while (offset < data.size) {
            tx.sendGeneric(
                HDR_MARK,
                HDR_SPACE,
                BIT_MARK,
                ONE_SPACE,
                BIT_MARK,
                ZERO_SPACE,
                BIT_MARK,
                FOOTER_SPACE,
                data,
                6,
                38_000,
                true,
                0,
                50,
                offset,
            )
            offset += 6
        }
        tx.space(100_000)
    }

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val COOL = 0b000
        const val DRY = 0b011
        const val AUTO = 0b101
        const val HEAT = 0b110
        const val FAN = 0b010
        const val FAN_20 = 0b111001010
        const val FAN_40 = 0b100010100
        const val FAN_60 = 0b010011110
        const val FAN_80 = 0b001101000
        const val FAN_100 = 0b001110010
        const val FAN_AUTO = 0b101110011
        const val FAN_AUTO0 = 0b000110011
        const val CELSIUS_MIN = 16
        const val CELSIUS_MAX = 30
        private val CELSIUS_MAP =
            intArrayOf(
                0b000010,
                0b000000,
                0b000100,
                0b001100,
                0b001000,
                0b011000,
                0b011100,
                0b010100,
                0b010000,
                0b110000,
                0b110100,
                0b100100,
                0b100000,
                0b101000,
                0b101100,
            )
        private val OFF = bytesOf(0xB2, 0x4D, 0x7B, 0x84, 0xE0, 0x1F, 0xB2, 0x4D, 0x7B, 0x84, 0xE0, 0x1F)
        private val DEFAULT_STATE =
            bytesOf(
                0xB2,
                0x4D,
                0x1F,
                0xE0,
                0xC8,
                0x37,
                0xB2,
                0x4D,
                0x1F,
                0xE0,
                0xC8,
                0x37,
                0xD5,
                0x65,
                0x00,
                0x00,
                0x00,
                0x3A,
            )
        private const val HDR_MARK = 4366
        private const val BIT_MARK = 502
        private const val HDR_SPACE = 4415
        private const val ONE_SPACE = 1645
        private const val ZERO_SPACE = 571
        private const val FOOTER_SPACE = 5235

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
                StdFan.MIN -> FAN_20
                StdFan.LOW -> FAN_40
                StdFan.MEDIUM -> FAN_60
                StdFan.HIGH -> FAN_80
                StdFan.MAX -> FAN_100
                else -> FAN_AUTO
            }

        /** IRac::bosch144() in Celsius with quiet off. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = Bosch144Ac()
            ac.setPower(i.power)
            if (!i.power) {
                ac.send(tx)
                return ac.hex()
            }
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setMode(convertMode(i.mode))
            ac.setQuiet(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IREuromAc. */
internal class EuromAc {
    private val raw = ByteArray(12)
    private var stateMode = COOL
    private var stateCelsius = 23

    init {
        raw.set(0, 0x18)
        raw.set(1, 0x27)
        setTemp(stateCelsius)
        raw.set(3, POWER_SWING_DISABLED)
        setSleep(false)
        raw.set(6, 0x00)
        raw.set(7, OFF_TIMER) // setOffTimer(0)
        raw.set(8, OFF_TIMER_DISABLED)
        raw.set(9, 0x80)
        setFan(FAN_LOW)
    }

    // Byte 2: Mode_Celsius. Byte 3: Power_Swing. Byte 4: Fahrenheit. Byte 5: Sleep_OnTimer.
    // Byte 10: Fan. Byte 11: Checksum.
    private fun modeCelsiusByte(
        mode: Int,
        celsius: Int,
    ): Int = if (celsius >= MAX_TEMP_C) mode or MAX_TEMP_FLAG else (mode or ((celsius - MIN_TEMP_C) shl 4)) and 0xFF

    fun setPower(on: Boolean) = raw.set(3, if (on) raw.u8(3) or POWER_ON else raw.u8(3) and SWING_ON)

    fun setMode(mode: Int) {
        when (mode) {
            COOL, HEAT -> {
                stateMode = mode
                raw.set(2, modeCelsiusByte(mode, stateCelsius))
            }

            DEHUMIDIFY, VENTILATE -> {
                stateMode = mode
                raw.set(2, mode)
            }
        }
    }

    /** setTemp() in Celsius. */
    fun setTemp(degrees: Int) {
        if (stateMode != COOL && stateMode != HEAT) return
        raw.set(4, FAHRENHEIT_DISABLED)
        val tempC = degrees.clamp(MIN_TEMP_C, MAX_TEMP_C)
        stateCelsius = tempC
        raw.set(2, modeCelsiusByte(stateMode, tempC))
    }

    fun setFan(speed: Int) {
        if (speed == FAN_LOW || speed == FAN_MED || speed == FAN_HIGH) raw.set(10, speed)
    }

    fun setSwing(on: Boolean) = raw.set(3, if (on) raw.u8(3) or SWING_ON else raw.u8(3) and POWER_ON)

    /** setSleep() with no on timer. */
    fun setSleep(on: Boolean) = raw.set(5, if (on) SLEEP_ENABLED else SLEEP_ON_TIMER_DISABLED)

    private fun fixedRaw(): ByteArray {
        raw.set(11, raw.sumNibbles(1, 10) - raw.sumNibbles(0, 1))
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
            SPACE_GAP,
            fixedRaw(),
            12,
            38_000,
            true,
            0,
            50,
        )

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val COOL = 0x01
        const val DEHUMIDIFY = 0x72
        const val VENTILATE = 0x73
        const val HEAT = 0x04
        const val MAX_TEMP_FLAG = 0x08
        const val MIN_TEMP_C = 16
        const val MAX_TEMP_C = 32
        const val FAHRENHEIT_DISABLED = 0x00
        const val POWER_SWING_DISABLED = 0x00
        const val POWER_ON = 0x80
        const val SWING_ON = 0x40
        const val SLEEP_ON_TIMER_DISABLED = 0x00
        const val SLEEP_ENABLED = 0x40
        const val OFF_TIMER_DISABLED = 0x00
        const val OFF_TIMER = 0x80
        const val FAN_LOW = 0x10
        const val FAN_MED = 0x20
        const val FAN_HIGH = 0x40
        private const val HDR_MARK = 3257
        private const val BIT_MARK = 454
        private const val HDR_SPACE = 3187
        private const val ONE_SPACE = 1162
        private const val ZERO_SPACE = 355
        private const val SPACE_GAP = 50058

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.COOL -> COOL
                StdMode.HEAT -> HEAT
                StdMode.DRY -> DEHUMIDIFY
                else -> VENTILATE
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.HIGH, StdFan.MAX -> FAN_HIGH
                StdFan.MEDIUM -> FAN_MED
                else -> FAN_LOW
            }

        /** IRac::eurom() in Celsius with sleep off. Only an automatic swing swings. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = EuromAc()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwing(i.swingv == StdSwingV.AUTO)
            ac.setSleep(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}
