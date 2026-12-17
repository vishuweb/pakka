// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the MITSUBISHI_AC, MITSUBISHI136 and MITSUBISHI112 A/C protocols from
// IRremoteESP8266 v2.9.0 (src/ir_Mitsubishi.h, src/ir_Mitsubishi.cpp, src/IRac.cpp).
//   Copyright 2009 Ken Shirriff
//   Copyright 2017-2021 David Conran
//   Copyright 2018 Denes Varga
//   Copyright 2019 Mark Kuchel
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what IRac::mitsubishi(), IRac::mitsubishi136() and IRac::mitsubishi112() use
// is ported (horizontal vane middle or auto as IRac maps an "off" setting, quiet off, no
// clock); timings are recorded instead of driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRMitsubishiAC (144-bit). */
internal class MitsubishiAc {
    private val raw =
        ByteArray(18).also {
            bytesOf(0x23, 0xCB, 0x26, 0x01, 0x00, 0x20, 0x08, 0x06, 0x30, 0x45, 0x67).copyInto(it)
        }

    // Byte 5: Power@5. Byte 6: Mode:3@3. Byte 7: Temp:4 HalfDegree@4. Byte 8: WideVane:4@4.
    // Byte 9: Fan:3 Vane:3@3 VaneBit@6 FanAuto@7. Byte 15: iSave10C@5. Byte 16: VaneLeft:3@3.
    fun setPower(on: Boolean) = raw.setBit(5, 5, on)

    fun setTemp(degrees: Float) {
        val celsius = minOf(maxOf(degrees, MIN_TEMP), MAX_TEMP)
        val halfDegrees = (celsius * 2).toInt() and 0xFF
        raw.setBits(7, 4, 1, halfDegrees and 1)
        raw.setBits(7, 0, 4, (halfDegrees / 2 - MIN_TEMP).toInt())
        setISave10C(false)
    }

    fun setFan(speed: Int) {
        var fan = speed
        if (fan > FAN_SILENT) fan = FAN_MAX
        raw.setBit(9, 7, fan == FAN_AUTO)
        if (fan >= FAN_MAX) fan--
        raw.setBits(9, 0, 3, fan)
    }

    fun setMode(mode: Int) {
        val modeByte =
            when (mode) {
                AUTO -> 0b00110000
                COOL -> 0b00110110
                DRY -> 0b00110010
                HEAT -> 0b00110000
                FAN -> 0b00110111
                else -> -1
            }
        if (modeByte < 0) {
            raw.set(8, 0b00110000)
            raw.setBits(6, 3, 3, AUTO)
            return
        }
        raw.set(8, modeByte)
        raw.setBits(6, 3, 3, mode)
        if (mode != HEAT) setISave10C(false)
    }

    fun setISave10C(on: Boolean) {
        if (on) {
            setMode(HEAT)
            setTemp(MIN_TEMP)
        }
        raw.setBit(15, 5, on)
    }

    fun setVane(position: Int) {
        raw.setBit(9, 6, true)
        raw.setBits(9, 3, 3, minOf(position, VANE_SWING))
    }

    fun setVaneLeft(position: Int) = raw.setBits(16, 3, 3, minOf(position, VANE_SWING))

    fun setWideVane(position: Int) = raw.setBits(8, 4, 4, minOf(position, WIDE_VANE_AUTO))

    private fun fixedRaw(): ByteArray {
        raw.set(17, raw.sumBytes(0, 17))
        return raw
    }

    /** IRsend::sendMitsubishiAC() with the default single repeat. */
    fun send(tx: IrSend) =
        tx.sendGeneric(
            HDR_MARK,
            HDR_SPACE,
            BIT_MARK,
            ONE_SPACE,
            BIT_MARK,
            ZERO_SPACE,
            RPT_MARK,
            RPT_SPACE,
            fixedRaw(),
            18,
            38,
            false,
            1,
            50,
        )

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val AUTO = 0b100
        const val COOL = 0b011
        const val DRY = 0b010
        const val HEAT = 0b001
        const val FAN = 0b111
        const val FAN_AUTO = 0
        const val FAN_MAX = 5
        const val FAN_REAL_MAX = 4
        const val FAN_SILENT = 6
        const val MIN_TEMP = 16.0f
        const val MAX_TEMP = 31.0f
        const val VANE_AUTO = 0b000
        const val VANE_HIGHEST = 0b001
        const val VANE_HIGH = 0b010
        const val VANE_MIDDLE = 0b011
        const val VANE_LOW = 0b100
        const val VANE_LOWEST = 0b101
        const val VANE_SWING = 0b111
        const val WIDE_VANE_MIDDLE = 0b0011
        const val WIDE_VANE_AUTO = 0b1000
        private const val HDR_MARK = 3400
        private const val HDR_SPACE = 1750
        private const val BIT_MARK = 450
        private const val ONE_SPACE = 1300
        private const val ZERO_SPACE = 420
        private const val RPT_MARK = 440
        private const val RPT_SPACE = 15500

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
                StdFan.MIN -> FAN_SILENT
                StdFan.LOW -> FAN_REAL_MAX - 3
                StdFan.MEDIUM -> FAN_REAL_MAX - 2
                StdFan.HIGH -> FAN_REAL_MAX - 1
                StdFan.MAX -> FAN_REAL_MAX
                else -> FAN_AUTO
            }

        fun convertSwingV(position: StdSwingV): Int =
            when (position) {
                StdSwingV.HIGHEST -> VANE_HIGHEST
                StdSwingV.HIGH -> VANE_HIGH
                StdSwingV.MIDDLE -> VANE_MIDDLE
                StdSwingV.LOW -> VANE_LOW
                StdSwingV.LOWEST -> VANE_LOWEST
                StdSwingV.AUTO -> VANE_SWING
                else -> VANE_AUTO
            }

        /** IRac::mitsubishi() with horizontal swing off (mapped to the middle), no quiet or clock. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = MitsubishiAc()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees.toFloat())
            ac.setFan(convertFan(i.fan))
            ac.setVane(convertSwingV(i.swingv))
            ac.setVaneLeft(convertSwingV(i.swingv))
            ac.setWideVane(WIDE_VANE_MIDDLE)
            ac.setISave10C(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRMitsubishi136. */
internal class Mitsubishi136 {
    private val raw = ByteArray(17).also { bytesOf(0x23, 0xCB, 0x26, 0x21, 0x00, 0x40, 0xC2, 0xC7, 0x04).copyInto(it) }

    // Byte 5: Power@6. Byte 6: Mode:3 Temp:4@4. Byte 7: Fan:2@1 SwingV:4@4.
    fun setPower(on: Boolean) = raw.setBit(5, 6, on)

    fun setTemp(degrees: Int) =
        raw.setBits(
            6,
            4,
            4,
            (degrees.clamp(MIN_TEMP, MAX_TEMP) - MitsubishiAc.MIN_TEMP).toInt(),
        )

    fun setFan(speed: Int) = raw.setBits(7, 1, 2, minOf(speed, FAN_MAX))

    fun setMode(mode: Int) = raw.setBits(6, 0, 3, if (mode in MODES) mode else AUTO)

    fun setSwingV(position: Int) = raw.setBits(7, 4, 4, if (position in SWING_V_VALUES) position else SWING_V_AUTO)

    fun setQuiet(on: Boolean) {
        if (on) {
            setFan(FAN_QUIET)
        } else if (raw.bits(7, 1, 2) == FAN_QUIET) {
            setFan(FAN_LOW)
        }
    }

    private fun fixedRaw(): ByteArray {
        for (i in 0 until 6) raw.set(POWER_BYTE + 6 + i, raw.u8(POWER_BYTE + i).inv())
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
            17,
            38,
            false,
            0,
            50,
        )

    fun hex(): String = fixedRaw().hex()

    companion object {
        private const val POWER_BYTE = 5
        const val MIN_TEMP = 17
        const val MAX_TEMP = 30
        const val FAN = 0b000
        const val COOL = 0b001
        const val HEAT = 0b010
        const val AUTO = 0b011
        const val DRY = 0b101
        private val MODES = setOf(FAN, COOL, HEAT, AUTO, DRY)
        const val SWING_V_LOWEST = 0b0000
        const val SWING_V_LOW = 0b0001
        const val SWING_V_HIGH = 0b0010
        const val SWING_V_HIGHEST = 0b0011
        const val SWING_V_AUTO = 0b1100
        private val SWING_V_VALUES = setOf(SWING_V_LOWEST, SWING_V_LOW, SWING_V_HIGH, SWING_V_HIGHEST, SWING_V_AUTO)
        const val FAN_MIN = 0b00
        const val FAN_LOW = 0b01
        const val FAN_MED = 0b10
        const val FAN_MAX = 0b11
        const val FAN_QUIET = FAN_MIN
        private const val HDR_MARK = 3324
        private const val HDR_SPACE = 1474
        private const val BIT_MARK = 467
        private const val ONE_SPACE = 1137
        private const val ZERO_SPACE = 351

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
                StdFan.MIN -> FAN_MIN
                StdFan.LOW -> FAN_LOW
                StdFan.HIGH, StdFan.MAX -> FAN_MAX
                else -> FAN_MED
            }

        fun convertSwingV(position: StdSwingV): Int =
            when (position) {
                StdSwingV.HIGHEST -> SWING_V_HIGHEST
                StdSwingV.HIGH, StdSwingV.MIDDLE -> SWING_V_HIGH
                StdSwingV.LOW -> SWING_V_LOW
                StdSwingV.LOWEST -> SWING_V_LOWEST
                else -> SWING_V_AUTO
            }

        /** IRac::mitsubishi136() with quiet off. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = Mitsubishi136()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingV(convertSwingV(i.swingv))
            ac.setQuiet(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRMitsubishi112. */
internal class Mitsubishi112 {
    private val raw = bytesOf(0x23, 0xCB, 0x26, 0x01, 0x00, 0x24, 0x03, 0x0B, 0x10, 0x00, 0x00, 0x00, 0x30, 0x00)

    // Byte 5: Power@2. Byte 6: Mode:3. Byte 7: Temp:4. Byte 8: Fan:3 SwingV:3@3. Byte 12: SwingH:4@2.
    fun setPower(on: Boolean) = raw.setBit(5, 2, on)

    fun setTemp(degrees: Int) =
        raw.setBits(
            7,
            0,
            4,
            (MitsubishiAc.MAX_TEMP - degrees.clamp(MIN_TEMP, MAX_TEMP)).toInt(),
        )

    fun setFan(speed: Int) = raw.setBits(8, 0, 3, if (speed in FANS) speed else FAN_MAX)

    fun setMode(mode: Int) = raw.setBits(6, 0, 3, if (mode in MODES) mode else AUTO)

    fun setSwingV(position: Int) = raw.setBits(8, 3, 3, if (position in SWING_V_VALUES) position else SWING_V_AUTO)

    fun setSwingH(position: Int) = raw.setBits(12, 2, 4, if (position in SWING_H_VALUES) position else SWING_H_AUTO)

    fun setQuiet(on: Boolean) {
        if (on) {
            setFan(FAN_QUIET)
        } else if (raw.bits(8, 0, 3) == FAN_QUIET) {
            setFan(FAN_LOW)
        }
    }

    private fun fixedRaw(): ByteArray {
        val sum = if (raw.u8(3) == 0x02) raw.sumBytes(0, 13, 0xF) else raw.sumBytes(0, 13)
        raw.set(13, sum)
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
            14,
            38,
            false,
            0,
            50,
        )

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val COOL = 0b011
        const val HEAT = 0b001
        const val AUTO = 0b111
        const val DRY = 0b010
        private val MODES = setOf(COOL, HEAT, AUTO, DRY)
        const val MIN_TEMP = 16
        const val MAX_TEMP = 31
        const val FAN_MIN = 0b010
        const val FAN_LOW = 0b011
        const val FAN_MED = 0b101
        const val FAN_MAX = 0b000
        const val FAN_QUIET = FAN_MIN
        private val FANS = setOf(FAN_MIN, FAN_LOW, FAN_MED, FAN_MAX)
        const val SWING_V_LOWEST = 0b101
        const val SWING_V_LOW = 0b100
        const val SWING_V_MIDDLE = 0b011
        const val SWING_V_HIGH = 0b010
        const val SWING_V_HIGHEST = 0b001
        const val SWING_V_AUTO = 0b111
        private val SWING_V_VALUES =
            setOf(SWING_V_LOWEST, SWING_V_LOW, SWING_V_MIDDLE, SWING_V_HIGH, SWING_V_HIGHEST, SWING_V_AUTO)
        const val SWING_H_AUTO = 0b1100
        private val SWING_H_VALUES = setOf(0b0001, 0b0010, 0b0011, 0b0100, 0b0101, 0b1000, 0b1100)
        private const val HDR_MARK = 3450
        private const val HDR_SPACE = 1696
        private const val BIT_MARK = 450
        private const val ONE_SPACE = 1250
        private const val ZERO_SPACE = 385

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.COOL -> COOL
                StdMode.HEAT -> HEAT
                StdMode.DRY -> DRY
                else -> AUTO
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN -> FAN_MIN
                StdFan.LOW -> FAN_LOW
                StdFan.MEDIUM -> FAN_MED
                StdFan.HIGH, StdFan.MAX -> FAN_MAX
                else -> FAN_MED
            }

        fun convertSwingV(position: StdSwingV): Int =
            when (position) {
                StdSwingV.HIGHEST -> SWING_V_HIGHEST
                StdSwingV.HIGH -> SWING_V_HIGH
                StdSwingV.MIDDLE -> SWING_V_MIDDLE
                StdSwingV.LOW -> SWING_V_LOW
                StdSwingV.LOWEST -> SWING_V_LOWEST
                else -> SWING_V_AUTO
            }

        /** IRac::mitsubishi112() with horizontal swing off (mapped to auto) and quiet off. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = Mitsubishi112()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingV(convertSwingV(i.swingv))
            ac.setSwingH(SWING_H_AUTO)
            ac.setQuiet(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}
