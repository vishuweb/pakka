// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the PANASONIC_AC and PANASONIC_AC32 A/C protocols from IRremoteESP8266 v2.9.0
// (src/ir_Panasonic.h, src/ir_Panasonic.cpp, src/IRac.cpp).
//   Copyright 2015 Kristian Lauszus
//   Copyright 2017, 2018 David Conran
//   Copyright 2018 David Conran
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ to Kotlin; only what
// IRac::panasonic() and IRac::panasonic32() use is ported (horizontal swing off or auto as IRac
// maps it, quiet, powerful and ion off, no clock); timings are recorded instead of driving a
// GPIO pin.
package app.airremote.ircodec.irac

/** IRPanasonicAc. */
internal class PanasonicAc {
    private val raw = KNOWN_GOOD_STATE.copyOf()
    private var temp = 25
    private var swingh = SWING_H_MIDDLE

    fun setModel(model: Int) {
        if (model !in LKE..RKR) return
        raw.set(13, raw.u8(13) and 0xF0)
        raw.set(17, 0x00)
        raw.set(21, raw.u8(21) and 0b11101111)
        raw.set(23, 0x81)
        raw.set(25, 0x00)
        when (model) {
            LKE -> {
                raw.set(13, raw.u8(13) or 0x02)
                raw.set(17, 0x06)
            }

            DKE -> {
                raw.set(23, 0x01)
                raw.set(25, 0x06)
                setSwingHorizontal(swingh)
            }

            NKE -> {
                raw.set(17, 0x06)
            }

            CKP -> {
                raw.set(21, raw.u8(21) or 0x10)
                raw.set(23, 0x01)
            }

            RKR -> {
                raw.set(13, raw.u8(13) or 0x08)
                raw.set(23, 0x89)
            }
        }
        setIon(getIon())
    }

    private fun getModel(): Int {
        if (raw.u8(23) == 0x89) return RKR
        if (raw.u8(17) == 0x00) {
            if (raw.u8(21) and 0x10 != 0 && raw.u8(23) and 0x01 != 0) return CKP
            if (raw.u8(23) and 0x80 != 0) return JKE
        }
        if (raw.u8(17) == 0x06 && raw.u8(13) and 0x0F == 0x02) return LKE
        if (raw.u8(23) == 0x01) return DKE
        if (raw.u8(17) == 0x06) return NKE
        return UNKNOWN
    }

    fun setPower(on: Boolean) = raw.setBit(13, 0, on)

    fun setMode(desired: Int) {
        var mode = AUTO
        when (desired) {
            FAN -> {
                setTemp(FAN_MODE_TEMP, false)
                mode = desired
            }

            AUTO, COOL, HEAT, DRY -> {
                mode = desired
                setTemp(temp)
            }
        }
        raw.set(13, raw.u8(13) and 0x0F)
        raw.setBits(13, 4, 3, mode)
    }

    fun setTemp(
        celsius: Int,
        remember: Boolean = true,
    ) {
        val t = celsius.clamp(MIN_TEMP, MAX_TEMP)
        if (remember) temp = t
        raw.setBits(14, 1, 5, t)
    }

    fun setSwingVertical(desired: Int) {
        val elevation = if (desired != SWING_V_AUTO) desired.clamp(SWING_V_HIGHEST, SWING_V_LOWEST) else desired
        raw.setBits(16, 0, 4, elevation)
    }

    fun setSwingHorizontal(desired: Int) {
        if (desired !in SWING_H_VALUES) return
        swingh = desired
        val direction =
            when (getModel()) {
                DKE, RKR -> desired
                NKE, LKE -> SWING_H_MIDDLE
                else -> return
            }
        raw.setBits(17, 0, 4, direction)
    }

    fun setFan(speed: Int) {
        if (speed in FANS) raw.setBits(16, 4, 4, speed + FAN_DELTA) else setFan(FAN_AUTO)
    }

    private fun quietOffset() = if (getModel() == RKR || getModel() == CKP) POWERFUL_OFFSET else QUIET_OFFSET

    private fun powerfulOffset() = if (getModel() == RKR || getModel() == CKP) QUIET_OFFSET else POWERFUL_OFFSET

    fun setQuiet(on: Boolean) {
        val offset = quietOffset()
        if (on) setPowerful(false)
        raw.setBit(21, offset, on)
    }

    fun setPowerful(on: Boolean) {
        val offset = powerfulOffset()
        if (on) setQuiet(false)
        raw.setBit(21, offset, on)
    }

    private fun getIon(): Boolean = getModel() == DKE && raw.bit(ION_FILTER_BYTE, 0)

    fun setIon(on: Boolean) {
        if (getModel() == DKE) raw.setBit(ION_FILTER_BYTE, 0, on)
    }

    private fun fixedRaw(): ByteArray {
        raw.set(STATE_LENGTH - 1, raw.sumBytes(0, STATE_LENGTH - 1, CHECKSUM_INIT))
        return raw
    }

    /** IRsend::sendPanasonicAC() with no repeat. */
    fun send(tx: IrSend) {
        val data = fixedRaw()
        tx.sendGeneric(
            HDR_MARK,
            HDR_SPACE,
            BIT_MARK,
            ONE_SPACE,
            BIT_MARK,
            ZERO_SPACE,
            BIT_MARK,
            SECTION_GAP,
            data,
            SECTION1_LENGTH,
            FREQ,
            false,
            0,
            50,
        )
        tx.sendGeneric(
            HDR_MARK,
            HDR_SPACE,
            BIT_MARK,
            ONE_SPACE,
            BIT_MARK,
            ZERO_SPACE,
            BIT_MARK,
            100_000,
            data,
            STATE_LENGTH - SECTION1_LENGTH,
            FREQ,
            false,
            0,
            50,
            SECTION1_LENGTH,
        )
    }

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val UNKNOWN = 0
        const val LKE = 1
        const val NKE = 2
        const val DKE = 3
        const val JKE = 4
        const val CKP = 5
        const val RKR = 6
        const val AUTO = 0
        const val DRY = 2
        const val COOL = 3
        const val HEAT = 4
        const val FAN = 6
        const val FAN_MIN = 0
        const val FAN_LOW = 1
        const val FAN_MED = 2
        const val FAN_HIGH = 3
        const val FAN_MAX = 4
        const val FAN_AUTO = 7
        private val FANS = setOf(FAN_MIN, FAN_LOW, FAN_MED, FAN_HIGH, FAN_MAX, FAN_AUTO)
        private const val FAN_DELTA = 3
        const val MIN_TEMP = 16
        const val MAX_TEMP = 30
        const val FAN_MODE_TEMP = 27
        private const val QUIET_OFFSET = 0
        private const val POWERFUL_OFFSET = 5
        const val SWING_V_HIGHEST = 0x1
        const val SWING_V_LOWEST = 0x5
        const val SWING_V_AUTO = 0xF
        const val SWING_H_MIDDLE = 0x6
        const val SWING_H_AUTO = 0xD
        private val SWING_H_VALUES = setOf(0xD, 0x6, 0x9, 0xA, 0xB, 0xC)
        private const val CHECKSUM_INIT = 0xF4
        private const val ION_FILTER_BYTE = 22
        private const val STATE_LENGTH = 27
        private const val SECTION1_LENGTH = 8
        private const val FREQ = 36_700
        private const val HDR_MARK = 3456
        private const val HDR_SPACE = 1728
        private const val BIT_MARK = 432
        private const val ONE_SPACE = 1296
        private const val ZERO_SPACE = 432
        private const val SECTION_GAP = 10_000
        private val KNOWN_GOOD_STATE =
            bytesOf(
                0x02,
                0x20,
                0xE0,
                0x04,
                0x00,
                0x00,
                0x00,
                0x06,
                0x02,
                0x20,
                0xE0,
                0x04,
                0x00,
                0x00,
                0x00,
                0x80,
                0x00,
                0x00,
                0x00,
                0x0E,
                0xE0,
                0x00,
                0x00,
                0x81,
                0x00,
                0x00,
                0x00,
            )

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
                StdFan.MEDIUM -> FAN_MED
                StdFan.HIGH -> FAN_HIGH
                StdFan.MAX -> FAN_MAX
                else -> FAN_AUTO
            }

        fun convertSwingV(position: StdSwingV): Int =
            when (position) {
                StdSwingV.HIGHEST, StdSwingV.HIGH, StdSwingV.MIDDLE, StdSwingV.LOW, StdSwingV.LOWEST -> position.code
                else -> SWING_V_AUTO
            }

        /** IRac::panasonic() with horizontal swing off (mapped to auto), quiet, powerful and ion off. */
        fun irac(
            model: Int,
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = PanasonicAc()
            ac.setModel(model)
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingVertical(convertSwingV(i.swingv))
            ac.setSwingHorizontal(SWING_H_AUTO)
            ac.setQuiet(false)
            ac.setPowerful(false)
            ac.setIon(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRPanasonicAc32. */
internal class PanasonicAc32 {
    private val s = U64(KNOWN_GOOD)

    // Byte 0: SwingH@3 SwingV:3@4. Byte 2: Temp:4 Fan:4@4. Byte 3: Mode:3 PowerToggle@3.
    fun setPowerToggle(on: Boolean) = s.setBit(27, !on)

    fun setTemp(degrees: Int) {
        s[16, 4] = degrees.clamp(PanasonicAc.MIN_TEMP, PanasonicAc.MAX_TEMP) - (PanasonicAc.MIN_TEMP - 1)
    }

    fun setMode(mode: Int) {
        s[24, 3] = if (mode in MODES) mode else AUTO
    }

    fun setFan(speed: Int) {
        s[20, 4] = if (speed in FANS) speed else FAN_AUTO
    }

    fun setSwingHorizontal(on: Boolean) = s.setBit(3, on)

    fun setSwingVertical(pos: Int) {
        s[4, 3] = if (pos != SWING_V_AUTO) pos.clamp(PanasonicAc.SWING_V_HIGHEST, PanasonicAc.SWING_V_LOWEST) else pos
    }

    /** IRsend::sendPanasonicAC32() for a full 32-bit message with no repeat. */
    fun send(tx: IrSend) {
        val data = s.raw
        for (section in 0 until 2) {
            var sectionData = (data ushr (16 * (2 - section - 1))) and 0xFFFF
            var expanded = 0L
            repeat(8) {
                val firstByte = sectionData ushr 56
                repeat(2) { expanded = (expanded shl 8) or firstByte }
                sectionData = sectionData shl 8
            }
            tx.sendGeneric(
                HDR_MARK,
                HDR_SPACE,
                BIT_MARK,
                ONE_SPACE,
                BIT_MARK,
                ZERO_SPACE,
                0,
                0,
                expanded,
                32,
                FREQ,
                false,
                1,
                50,
            )
            tx.sendGeneric(HDR_MARK, HDR_SPACE, 0, 0, 0, 0, BIT_MARK, SECTION_GAP, data, 0, FREQ, true, 0, 50)
        }
    }

    fun hex(): String = s.raw.hex16()

    companion object {
        const val FAN = 1
        const val COOL = 2
        const val DRY = 3
        const val HEAT = 4
        const val AUTO = 6
        private val MODES = setOf(AUTO, COOL, DRY, HEAT, FAN)
        const val FAN_MIN = 2
        const val FAN_LOW = 3
        const val FAN_MED = 4
        const val FAN_HIGH = 5
        const val FAN_MAX = 6
        const val FAN_AUTO = 0xF
        private val FANS = setOf(FAN_MIN, FAN_LOW, FAN_MED, FAN_HIGH, FAN_MAX, FAN_AUTO)
        const val SWING_V_AUTO = 0x7
        private const val KNOWN_GOOD = 0x0AF136FCL
        private const val FREQ = 36_700
        private const val HDR_MARK = 3543
        private const val BIT_MARK = 920
        private const val HDR_SPACE = 3450
        private const val ONE_SPACE = 2575
        private const val ZERO_SPACE = 828
        private const val SECTION_GAP = 13946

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
                StdFan.MEDIUM -> FAN_MED
                StdFan.HIGH -> FAN_HIGH
                StdFan.MAX -> FAN_MAX
                else -> FAN_AUTO
            }

        fun convertSwingV(position: StdSwingV): Int =
            when (position) {
                StdSwingV.HIGHEST, StdSwingV.HIGH, StdSwingV.MIDDLE, StdSwingV.LOW, StdSwingV.LOWEST -> position.code
                else -> SWING_V_AUTO
            }

        /** IRac::panasonic32() with horizontal swing off. [StdIn.power] is the power toggle. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = PanasonicAc32()
            ac.setPowerToggle(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingVertical(convertSwingV(i.swingv))
            ac.setSwingHorizontal(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}
