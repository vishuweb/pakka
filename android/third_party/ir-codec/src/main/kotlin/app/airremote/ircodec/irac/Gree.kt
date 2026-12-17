// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the GREE and KELVINATOR A/C protocols from IRremoteESP8266 v2.9.0
// (src/ir_Gree.h, src/ir_Gree.cpp, src/ir_Kelvinator.h, src/ir_Kelvinator.cpp, src/IRac.cpp).
//   Copyright 2016-2022 David Conran
//   Copyright 2017 Ville Skyttä (scop)
//   Copyright 2017, 2018 David Conran
//   Copyright 2016 David Conran (Kelvinator)
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what IRac::gree() and IRac::kelvinator() use is ported (Celsius, horizontal
// swing, iFeel, turbo, econo, x-fan, quiet, ion filter and sleep off, display light on);
// timings are recorded instead of driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRKelvinatorAC. */
internal class KelvinatorAc {
    private val raw =
        ByteArray(16).apply {
            set(3, 0x50)
            set(11, 0x70)
        }

    // Byte 0: Mode:3 Power:1 BasicFan:2 SwingAuto:1. Byte 1: Temp:4. Byte 2: Turbo@4 Light@5
    // IonFilter@6 XFan@7. Byte 4: SwingV:4 SwingH@4. Byte 12: Quiet@7. Byte 14: Fan:3@4.
    fun setPower(on: Boolean) = raw.setBit(0, 3, on)

    fun setTemp(degrees: Int) {
        raw.setBits(1, 0, 4, degrees.clamp(MIN_TEMP, MAX_TEMP) - MIN_TEMP)
    }

    fun setFan(speed: Int) {
        val fan = minOf(FAN_MAX, speed)
        if (fan != raw.bits(14, 4, 3)) {
            raw.setBits(0, 4, 2, minOf(BASIC_FAN_MAX, fan))
            raw.setBits(14, 4, 3, fan)
            setTurbo(false)
        }
    }

    fun setMode(mode: Int) {
        when (mode) {
            AUTO, DRY -> {
                setTemp(AUTO_TEMP)
                raw.setBits(0, 0, 3, mode)
            }

            HEAT, COOL, FAN -> {
                raw.setBits(0, 0, 3, mode)
            }

            else -> {
                setTemp(AUTO_TEMP)
                raw.setBits(0, 0, 3, AUTO)
            }
        }
    }

    fun setSwingVertical(
        automatic: Boolean,
        position: Int,
    ) {
        raw.setBit(0, 6, automatic || raw.bit(4, 4))
        val valid = if (automatic) AUTO_POSITIONS else FIXED_POSITIONS
        val fallback = if (automatic) SWING_V_AUTO else SWING_V_OFF
        raw.setBits(4, 0, 4, if (position in valid) position else fallback)
    }

    fun setSwingHorizontal(on: Boolean) {
        raw.setBit(4, 4, on)
        raw.setBit(0, 6, on || raw.bits(4, 0, 1) == 1)
    }

    fun setQuiet(on: Boolean) = raw.setBit(12, 7, on)

    fun setIonFilter(on: Boolean) = raw.setBit(2, 6, on)

    fun setLight(on: Boolean) = raw.setBit(2, 5, on)

    fun setXFan(on: Boolean) = raw.setBit(2, 7, on)

    fun setTurbo(on: Boolean) = raw.setBit(2, 4, on)

    private fun fixedRaw(): ByteArray {
        val mode = raw.bits(0, 0, 3)
        if (mode != COOL && mode != DRY) setXFan(false)
        raw[8] = raw[0]
        raw[9] = raw[1]
        raw[10] = raw[2]
        raw.setBits(7, 4, 4, calcBlockChecksum(raw, 0))
        raw.setBits(15, 4, 4, calcBlockChecksum(raw, 8))
        return raw
    }

    fun send(tx: IrSend) = sendKelvinator(tx, fixedRaw())

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val AUTO = 0
        const val COOL = 1
        const val DRY = 2
        const val FAN = 3
        const val HEAT = 4
        const val BASIC_FAN_MAX = 3
        const val FAN_MAX = 5
        const val MIN_TEMP = 16
        const val MAX_TEMP = 30
        const val AUTO_TEMP = 25
        const val SWING_V_OFF = 0b0000
        const val SWING_V_AUTO = 0b0001
        const val SWING_V_HIGHEST = 0b0010
        const val SWING_V_UPPER_MIDDLE = 0b0011
        const val SWING_V_MIDDLE = 0b0100
        const val SWING_V_LOWER_MIDDLE = 0b0101
        const val SWING_V_LOWEST = 0b0110
        const val SWING_V_LOW_AUTO = 0b0111
        const val SWING_V_MIDDLE_AUTO = 0b1001
        const val SWING_V_HIGH_AUTO = 0b1011
        private val FIXED_POSITIONS =
            setOf(SWING_V_HIGHEST, SWING_V_UPPER_MIDDLE, SWING_V_MIDDLE, SWING_V_LOWER_MIDDLE, SWING_V_LOWEST)
        private val AUTO_POSITIONS = setOf(SWING_V_AUTO, SWING_V_LOW_AUTO, SWING_V_MIDDLE_AUTO, SWING_V_HIGH_AUTO)

        private const val TICK = 85
        private const val HDR_MARK = 106 * TICK
        private const val HDR_SPACE = 53 * TICK
        private const val BIT_MARK = 8 * TICK
        private const val ONE_SPACE = 18 * TICK
        private const val ZERO_SPACE = 6 * TICK
        private const val GAP_SPACE = 235 * TICK
        private const val CMD_FOOTER = 2L
        private const val CHECKSUM_START = 10

        /** IRKelvinatorAC::calcBlockChecksum() over the 8 bytes starting at [from]. */
        fun calcBlockChecksum(
            block: ByteArray,
            from: Int,
            length: Int = 8,
        ): Int {
            var sum = CHECKSUM_START
            var i = 0
            while (i < 4 && i < length - 1) {
                sum += block.u8(from + i) and 0xF
                i++
            }
            for (j in 4 until length - 1) sum += block.u8(from + j) ushr 4
            return sum and 0xF
        }

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.COOL -> COOL
                StdMode.HEAT -> HEAT
                StdMode.DRY -> DRY
                StdMode.FAN -> FAN
                else -> AUTO
            }

        fun convertSwingV(swingv: StdSwingV): Int =
            when (swingv) {
                StdSwingV.HIGHEST -> SWING_V_HIGHEST
                StdSwingV.HIGH -> SWING_V_HIGH_AUTO
                StdSwingV.MIDDLE -> SWING_V_MIDDLE
                StdSwingV.LOW -> SWING_V_LOW_AUTO
                StdSwingV.LOWEST -> SWING_V_LOWEST
                else -> SWING_V_AUTO
            }

        /** IRsend::sendKelvinator() with no repeat. */
        fun sendKelvinator(
            tx: IrSend,
            data: ByteArray,
        ) {
            for (half in listOf(0, 8)) {
                tx.sendGeneric(
                    HDR_MARK,
                    HDR_SPACE,
                    BIT_MARK,
                    ONE_SPACE,
                    BIT_MARK,
                    ZERO_SPACE,
                    0,
                    0,
                    data,
                    4,
                    38,
                    false,
                    0,
                    50,
                    half,
                )
                tx.sendGeneric(
                    0,
                    0,
                    BIT_MARK,
                    ONE_SPACE,
                    BIT_MARK,
                    ZERO_SPACE,
                    BIT_MARK,
                    GAP_SPACE,
                    CMD_FOOTER,
                    3,
                    38,
                    false,
                    0,
                    50,
                )
                tx.sendGeneric(
                    0,
                    0,
                    BIT_MARK,
                    ONE_SPACE,
                    BIT_MARK,
                    ZERO_SPACE,
                    BIT_MARK,
                    GAP_SPACE * 2,
                    data,
                    4,
                    38,
                    false,
                    0,
                    50,
                    half + 4,
                )
            }
        }

        /** IRac::kelvinator() with horizontal swing, quiet, turbo, ion filter and x-fan off, light on. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = KelvinatorAc()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(i.fan.code)
            ac.setSwingVertical(i.swingv == StdSwingV.AUTO, convertSwingV(i.swingv))
            ac.setSwingHorizontal(false)
            ac.setQuiet(false)
            ac.setTurbo(false)
            ac.setLight(true)
            ac.setIonFilter(false)
            ac.setXFan(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRGreeAC. */
internal class GreeAc(
    model: Int,
) {
    private val raw = ByteArray(8)
    private val model = if (model in YAW1F..YX1FSF) model else YAW1F

    init {
        raw.setBits(1, 0, 4, 9) // Temp
        raw.setBit(2, 5, true) // Light
        raw.setBits(3, 4, 4, 5) // unknown1
        raw.setBits(5, 3, 3, 4) // unknown2
    }

    // Byte 0: Mode:3 Power:1 Fan:2 SwingAuto:1 Sleep:1. Byte 1: Temp:4. Byte 2: Turbo@4 Light@5
    // ModelA@6 Xfan@7. Byte 3: TempExtraDegreeF@2 UseFahrenheit@3. Byte 4: SwingV:4 SwingH:3@4.
    // Byte 5: IFeel@2. Byte 7: Econo@2 Sum:4@4.
    private val mode get() = raw.bits(0, 0, 3)

    fun setPower(on: Boolean) {
        raw.setBit(0, 3, on)
        raw.setBit(2, 6, on && model == YAW1F)
    }

    fun setTemp(temp: Int) {
        raw.setBit(3, 3, false) // setUseFahrenheit(false)
        var safe = temp.toFloat().coerceIn(MIN_TEMP_C.toFloat(), MAX_TEMP_C.toFloat())
        if (mode == AUTO) safe = 25f
        raw.setBits(1, 0, 4, (safe - MIN_TEMP_C).toInt())
        raw.setBits(3, 2, 1, (safe * 2).toInt() and 1)
    }

    fun setFan(speed: Int) {
        var fan = minOf(FAN_MAX, speed)
        if (mode == DRY) fan = 1
        raw.setBits(0, 4, 2, fan)
    }

    fun setMode(newMode: Int) {
        var m = newMode
        when (m) {
            AUTO -> {
                setTemp(25)
            }

            DRY -> {
                setFan(1)
            }

            COOL, FAN, ECONO, HEAT -> {}

            else -> {
                m = AUTO
            }
        }
        raw.setBits(0, 0, 3, m)
    }

    fun setLight(on: Boolean) = raw.setBit(2, 5, on)

    fun setIFeel(on: Boolean) = raw.setBit(5, 2, on)

    fun setXFan(on: Boolean) = raw.setBit(2, 7, on)

    fun setSleep(on: Boolean) = raw.setBit(0, 7, on)

    fun setTurbo(on: Boolean) = raw.setBit(2, 4, on)

    fun setEcono(on: Boolean) {
        raw.setBit(7, 2, on)
        if (on && model == YX1FSF) setMode(ECONO)
    }

    fun setSwingVertical(
        automatic: Boolean,
        position: Int,
    ) {
        raw.setBit(0, 6, automatic)
        val valid = if (automatic) AUTO_POSITIONS else FIXED_POSITIONS
        val fallback = if (automatic) SWING_AUTO else SWING_LAST_POS
        raw.setBits(4, 0, 4, if (position in valid) position else fallback)
    }

    fun setSwingHorizontal(position: Int) {
        raw.setBits(4, 4, 3, if (position <= SWING_H_MAX_RIGHT) position else SWING_H_OFF)
    }

    private fun fixedRaw(): ByteArray {
        setPower(raw.bit(0, 3))
        raw.setBits(7, 4, 4, KelvinatorAc.calcBlockChecksum(raw, 0))
        return raw
    }

    fun send(tx: IrSend) = sendGree(tx, fixedRaw())

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val YAW1F = 1
        const val YBOFB = 2
        const val YX1FSF = 3
        const val AUTO = 0
        const val COOL = 1
        const val DRY = 2
        const val FAN = 3
        const val HEAT = 4
        const val ECONO = 5
        const val FAN_AUTO = 0
        const val FAN_MIN = 1
        const val FAN_MAX = 3
        const val MIN_TEMP_C = 16
        const val MAX_TEMP_C = 30
        const val SWING_LAST_POS = 0b0000
        const val SWING_AUTO = 0b0001
        const val SWING_UP = 0b0010
        const val SWING_MIDDLE_UP = 0b0011
        const val SWING_MIDDLE = 0b0100
        const val SWING_MIDDLE_DOWN = 0b0101
        const val SWING_DOWN = 0b0110
        const val SWING_DOWN_AUTO = 0b0111
        const val SWING_MIDDLE_AUTO = 0b1001
        const val SWING_UP_AUTO = 0b1011
        const val SWING_H_OFF = 0b000
        const val SWING_H_MAX_RIGHT = 0b110
        private val FIXED_POSITIONS =
            setOf(SWING_LAST_POS, SWING_UP, SWING_MIDDLE_UP, SWING_MIDDLE, SWING_MIDDLE_DOWN, SWING_DOWN)
        private val AUTO_POSITIONS = setOf(SWING_AUTO, SWING_DOWN_AUTO, SWING_MIDDLE_AUTO, SWING_UP_AUTO)
        private const val HDR_MARK = 9000
        private const val HDR_SPACE = 4500
        private const val BIT_MARK = 620
        private const val ONE_SPACE = 1600
        private const val ZERO_SPACE = 540
        private const val MSG_SPACE = 19980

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
                StdFan.LOW, StdFan.MEDIUM -> FAN_MAX - 1
                StdFan.HIGH, StdFan.MAX -> FAN_MAX
                else -> FAN_AUTO
            }

        fun convertSwingV(swingv: StdSwingV): Int =
            when (swingv) {
                StdSwingV.OFF -> SWING_LAST_POS
                StdSwingV.HIGHEST -> SWING_UP
                StdSwingV.HIGH -> SWING_MIDDLE_UP
                StdSwingV.MIDDLE -> SWING_MIDDLE
                StdSwingV.LOW -> SWING_MIDDLE_DOWN
                StdSwingV.LOWEST -> SWING_DOWN
                else -> SWING_AUTO
            }

        /** IRsend::sendGree() for an 8-byte state with no repeat. */
        fun sendGree(
            tx: IrSend,
            data: ByteArray,
        ) {
            tx.sendGeneric(
                HDR_MARK,
                HDR_SPACE,
                BIT_MARK,
                ONE_SPACE,
                BIT_MARK,
                ZERO_SPACE,
                0,
                0,
                data,
                4,
                38,
                false,
                0,
                50,
            )
            tx.sendGeneric(
                0,
                0,
                BIT_MARK,
                ONE_SPACE,
                BIT_MARK,
                ZERO_SPACE,
                BIT_MARK,
                MSG_SPACE,
                0b010L,
                3,
                38,
                false,
                0,
                50,
            )
            tx.sendGeneric(
                0,
                0,
                BIT_MARK,
                ONE_SPACE,
                BIT_MARK,
                ZERO_SPACE,
                BIT_MARK,
                MSG_SPACE,
                data,
                4,
                38,
                false,
                0,
                50,
                4,
            )
        }

        /** IRac::gree() in Celsius with horizontal swing, iFeel, turbo, econo, x-fan and sleep off, light on. */
        fun irac(
            model: Int,
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = GreeAc(model)
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingVertical(i.swingv == StdSwingV.AUTO, convertSwingV(i.swingv))
            ac.setSwingHorizontal(SWING_H_OFF)
            ac.setIFeel(false)
            ac.setLight(true)
            ac.setTurbo(false)
            ac.setEcono(false)
            ac.setXFan(false)
            ac.setSleep(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}
