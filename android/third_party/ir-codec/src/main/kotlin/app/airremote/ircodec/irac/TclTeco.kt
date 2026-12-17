// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the TCL112AC and TECO A/C protocols from IRremoteESP8266 v2.9.0
// (src/ir_Tcl.h, src/ir_Tcl.cpp, src/ir_Teco.h, src/ir_Teco.cpp, src/IRac.cpp).
//   Copyright 2019, 2021 David Conran
//   Copyright 2019, 2021, 2022 David Conran
//   Copyright 2019 Fabien Valthier (Teco)
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what IRac::tcl112() and IRac::teco() use is ported (horizontal swing, quiet,
// turbo, econo, health and sleep off; TCL display light on, Teco light bit off); timings are
// recorded instead of driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRTcl112Ac. */
internal class Tcl112Ac(
    model: Int,
) {
    private val raw = bytesOf(0x23, 0xCB, 0x26, 0x01, 0x00, 0x24, 0x03, 0x07, 0x40, 0x00, 0x00, 0x00, 0x00, 0x03)

    init {
        raw.setBit(12, 7, model != GZ055BE1) // setModel(): isTcl
    }

    // Byte 3: MsgType:2. Byte 5: Power@2 Quiet@5 Light@6 Econo@7. Byte 6: Mode:4 Health@4
    // Turbo@5. Byte 7: Temp:4. Byte 8: Fan:3 SwingV:3@3. Byte 12: SwingH@3 HalfDegree@5 isTcl@7.
    fun setPower(on: Boolean) = raw.setBit(5, 2, on)

    fun setMode(mode: Int) {
        when (mode) {
            FAN -> {
                setFan(FAN_HIGH)
                raw.setBits(6, 0, 4, mode)
            }

            AUTO, COOL, HEAT, DRY -> {
                raw.setBits(6, 0, 4, mode)
            }

            else -> {
                raw.setBits(6, 0, 4, AUTO)
            }
        }
    }

    fun setTemp(celsius: Float) {
        val safe = minOf(maxOf(celsius, TEMP_MIN), TEMP_MAX)
        val halfDegrees = (safe * 2).toInt() and 0xFF
        raw.setBits(12, 5, 1, halfDegrees and 1)
        raw.setBits(7, 0, 4, (TEMP_MAX - halfDegrees / 2).toInt())
    }

    fun setFan(speed: Int) {
        raw.setBits(8, 0, 3, if (speed in FANS) speed else FAN_AUTO)
    }

    fun setSwingVertical(setting: Int) {
        if (setting in SWING_V_VALUES) raw.setBits(8, 3, 3, setting)
    }

    fun setSwingHorizontal(on: Boolean) = raw.setBit(12, 3, on)

    fun setTurbo(on: Boolean) {
        raw.setBit(6, 5, on)
        if (on) {
            raw.setBits(8, 0, 3, FAN_HIGH)
            raw.setBits(8, 3, 3, SWING_V_ON)
        }
    }

    fun setLight(on: Boolean) = raw.setBit(5, 6, !on)

    fun setEcono(on: Boolean) = raw.setBit(5, 7, on)

    fun setHealth(on: Boolean) = raw.setBit(6, 4, on)

    private fun fixedRaw(): ByteArray {
        val sum = if (raw.u8(3) == 0x02) raw.sumBytes(0, 13, 0xF) else raw.sumBytes(0, 13)
        raw.set(13, sum)
        return raw
    }

    /** IRTcl112Ac::send(): quiet never changes, so only the state message is sent. */
    fun send(tx: IrSend) {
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
            38_000,
            false,
            0,
            50,
        )
    }

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val TAC09CHSD = 1
        const val GZ055BE1 = 2
        const val HEAT = 1
        const val DRY = 2
        const val COOL = 3
        const val FAN = 7
        const val AUTO = 8
        const val FAN_AUTO = 0b000
        const val FAN_MIN = 0b001
        const val FAN_LOW = 0b010
        const val FAN_MED = 0b011
        const val FAN_HIGH = 0b101
        private val FANS = setOf(FAN_AUTO, FAN_MIN, FAN_LOW, FAN_MED, FAN_HIGH)
        const val TEMP_MAX = 31.0f
        const val TEMP_MIN = 16.0f
        const val SWING_V_OFF = 0b000
        const val SWING_V_HIGHEST = 0b001
        const val SWING_V_HIGH = 0b010
        const val SWING_V_MIDDLE = 0b011
        const val SWING_V_LOW = 0b100
        const val SWING_V_LOWEST = 0b101
        const val SWING_V_ON = 0b111
        private val SWING_V_VALUES =
            setOf(SWING_V_OFF, SWING_V_HIGHEST, SWING_V_HIGH, SWING_V_MIDDLE, SWING_V_LOW, SWING_V_LOWEST, SWING_V_ON)
        private const val HDR_MARK = 3000
        private const val HDR_SPACE = 1650
        private const val BIT_MARK = 500
        private const val ONE_SPACE = 1050
        private const val ZERO_SPACE = 325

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
                StdFan.HIGH, StdFan.MAX -> FAN_HIGH
                else -> FAN_AUTO
            }

        fun convertSwingV(position: StdSwingV): Int =
            when (position) {
                StdSwingV.OFF -> SWING_V_OFF
                StdSwingV.HIGHEST -> SWING_V_HIGHEST
                StdSwingV.HIGH -> SWING_V_HIGH
                StdSwingV.MIDDLE -> SWING_V_MIDDLE
                StdSwingV.LOW -> SWING_V_LOW
                StdSwingV.LOWEST -> SWING_V_LOWEST
                else -> SWING_V_ON
            }

        /** IRac::tcl112() with horizontal swing, quiet, turbo, econo and health off, light on. */
        fun irac(
            model: Int,
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = Tcl112Ac(model)
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees.toFloat())
            ac.setFan(convertFan(i.fan))
            ac.setSwingVertical(convertSwingV(i.swingv))
            ac.setSwingHorizontal(false)
            ac.setTurbo(false)
            ac.setLight(true)
            ac.setEcono(false)
            ac.setHealth(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRTecoAc. */
internal class TecoAc {
    private val s = U64(0b01001010000000000000010000000000000L)

    // Byte 0: Mode:3 Power:1 Fan:2 Swing:1 Sleep:1. Byte 1: Temp:4. Byte 2: Light@5.
    fun setPower(on: Boolean) = s.setBit(3, on)

    fun setTemp(temp: Int) {
        s[8, 4] = temp.clamp(MIN_TEMP, MAX_TEMP) - MIN_TEMP
    }

    fun setFan(speed: Int) {
        s[4, 2] = if (speed in FAN_AUTO..FAN_HIGH) speed else FAN_AUTO
    }

    fun setMode(mode: Int) {
        s[0, 3] = if (mode in AUTO..HEAT) mode else AUTO
    }

    fun setSwing(on: Boolean) = s.setBit(6, on)

    fun setSleep(on: Boolean) = s.setBit(7, on)

    fun setLight(on: Boolean) = s.setBit(21, on)

    fun send(tx: IrSend) {
        tx.sendGeneric(
            HDR_MARK,
            HDR_SPACE,
            BIT_MARK,
            ONE_SPACE,
            BIT_MARK,
            ZERO_SPACE,
            BIT_MARK,
            100_000,
            s.raw,
            BITS,
            38_000,
            false,
            0,
            50,
        )
    }

    fun hex(): String = s.raw.hex16()

    companion object {
        const val AUTO = 0
        const val COOL = 1
        const val DRY = 2
        const val FAN = 3
        const val HEAT = 4
        const val FAN_AUTO = 0
        const val FAN_LOW = 1
        const val FAN_MED = 2
        const val FAN_HIGH = 3
        const val MIN_TEMP = 16
        const val MAX_TEMP = 30
        private const val BITS = 35
        private const val HDR_MARK = 9000
        private const val HDR_SPACE = 4440
        private const val BIT_MARK = 620
        private const val ONE_SPACE = 1650
        private const val ZERO_SPACE = 580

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

        /** IRac::teco() with light and sleep off. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = TecoAc()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwing(i.swingv != StdSwingV.OFF)
            ac.setLight(false)
            ac.setSleep(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}
