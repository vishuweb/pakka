// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the MIRAGE A/C protocol from IRremoteESP8266 v2.9.0
// (src/ir_Mirage.h, src/ir_Mirage.cpp, src/IRac.cpp).
//   Copyright 2020-2021 David Conran (crankyoldgit)
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what IRac::mirage() (IRMirageAc::fromCommon()) uses is ported (horizontal
// swing, turbo, sleep, light, quiet, clean, filter, iFeel, clock and timers off); timings are
// recorded instead of driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRMirageAc. */
internal class MirageAc(
    private val model: Int,
) {
    private val raw = bytesOf(0x56, 0x6C, 0x00, 0x00, 0x20, 0x1A, 0x00, 0x00, 0x0C, 0x00, 0x0C, 0x00, 0x00, 0x00, 0x42)
    private val kkg29 = model == KKG29AC1

    // Byte 1: Temp. Byte 4: Fan:2 OffTimerEnable@2 OnTimerEnable@3 Mode:4@4.
    // KKG9AC1: byte 3 Light@3, byte 5 SwingAndPower:7@1, byte 6 Sleep@7, byte 7 Turbo@3,
    // bytes 11-13 clock. KKG29AC1: byte 3 Quiet@0, byte 5 SwingH@0 SwingV@1 LightToggle@2
    // Power:2@6, byte 6 Filter@1 Sleep@3, byte 7 SensorTemp:6 CleanToggle@6 IFeel@7, byte 8
    // OnTimerHours:5 Turbo@7, byte 9 OnTimerMins:6, byte 10 OffTimerHours:5, byte 11
    // OffTimerMins:6. Byte 14: Sum.
    private var swingAndPower: Int
        get() = raw.bits(5, 1, 7)
        set(value) = raw.setBits(5, 1, 7, value)

    private fun getPower(): Boolean = if (kkg29) raw.bits(5, 6, 2) == KKG29_POWER_ON else swingAndPower < POWER_OFF

    fun setPower(on: Boolean) {
        if (kkg29) {
            raw.setBits(5, 6, 2, if (on) KKG29_POWER_ON else KKG29_POWER_OFF)
        } else if (on) {
            swingAndPower = (swingAndPower - if (getPower()) 0 else POWER_OFF) and 0x7F
        } else {
            swingAndPower = (swingAndPower + if (getPower()) POWER_OFF else 0) and 0x7F
        }
    }

    fun setTemp(degrees: Int) = raw.set(1, maxOf(degrees, MIN_TEMP).coerceAtMost(MAX_TEMP) + TEMP_OFFSET)

    fun setMode(mode: Int) {
        if (mode == COOL || mode == DRY || mode == HEAT || mode == FAN || mode == RECYCLE) {
            raw.setBits(4, 4, 4, mode)
            setTurbo(if (kkg29) raw.bit(8, 7) else raw.bit(7, 3))
        } else {
            setMode(COOL)
        }
    }

    fun setFan(speed: Int) = raw.setBits(4, 0, 2, if (speed <= FAN_LOW) speed else FAN_AUTO)

    fun setTurbo(on: Boolean) {
        val value = on && raw.bits(4, 4, 4) == COOL
        if (kkg29) raw.setBit(8, 7, value) else raw.setBit(7, 3, value)
    }

    fun setSleep(on: Boolean) = if (kkg29) raw.setBit(6, 3, on) else raw.setBit(6, 7, on)

    fun setLight(on: Boolean) = if (kkg29) raw.setBit(5, 2, on) else raw.setBit(3, 3, on)

    fun setSwingV(position: Int) {
        if (position in SWING_V_VALUES) {
            if (kkg29) {
                raw.setBit(5, 1, position != SWING_V_OFF)
            } else {
                val power = getPower()
                swingAndPower = position
                setPower(power)
            }
        } else {
            setSwingV(SWING_V_AUTO)
        }
    }

    fun setSwingH(on: Boolean) {
        if (kkg29) raw.setBit(5, 0, on)
    }

    fun setQuiet(on: Boolean) {
        if (kkg29) raw.setBit(3, 0, on)
    }

    fun setCleanToggle(on: Boolean) {
        if (kkg29) raw.setBit(7, 6, on)
    }

    fun setFilter(on: Boolean) {
        if (kkg29) raw.setBit(6, 1, on)
    }

    /** setClock(0). */
    fun clearClock() {
        if (kkg29) {
            raw.set(12, 0)
            raw.set(11, 0)
        } else {
            raw.set(11, 0)
            raw.set(12, 0)
            raw.set(13, 0)
        }
    }

    /** setIFeel(false). */
    fun clearIFeel() {
        if (kkg29) {
            raw.setBit(7, 7, false)
            raw.setBits(7, 0, 6, 0)
        }
    }

    /** setOnTimer(0) and setOffTimer(0). */
    fun clearTimers() {
        if (kkg29) {
            raw.setBit(4, 3, false)
            raw.setBits(8, 0, 5, 0)
            raw.setBits(9, 0, 6, 0)
            raw.setBit(4, 2, false)
            raw.setBits(10, 0, 5, 0)
            raw.setBits(11, 0, 6, 0)
        }
    }

    private fun fixedRaw(): ByteArray {
        raw.set(14, raw.sumNibbles(0, 14))
        return raw
    }

    /** IRMirageAc::send(): KKG29AC1 clears its clean and light toggles once sent. */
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
            15,
            38_000,
            false,
            0,
            50,
        )
        if (kkg29) {
            setCleanToggle(false)
            setLight(false)
        }
    }

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val KKG9AC1 = 1
        const val KKG29AC1 = 2
        const val HEAT = 0b001
        const val COOL = 0b010
        const val DRY = 0b011
        const val RECYCLE = 0b100
        const val FAN = 0b101
        const val FAN_AUTO = 0b00
        const val FAN_HIGH = 0b01
        const val FAN_MED = 0b10
        const val FAN_LOW = 0b11
        const val KKG29_FAN_LOW = 0b10
        const val KKG29_FAN_MED = 0b11
        const val MIN_TEMP = 16
        const val MAX_TEMP = 32
        const val TEMP_OFFSET = 0x5C
        const val POWER_OFF = 0x5F
        const val KKG29_POWER_ON = 0b00
        const val KKG29_POWER_OFF = 0b11
        const val SWING_V_OFF = 0b0000
        const val SWING_V_LOWEST = 0b0011
        const val SWING_V_LOW = 0b0101
        const val SWING_V_MIDDLE = 0b0111
        const val SWING_V_HIGH = 0b1001
        const val SWING_V_HIGHEST = 0b1011
        const val SWING_V_AUTO = 0b1101
        private val SWING_V_VALUES =
            setOf(SWING_V_OFF, SWING_V_LOWEST, SWING_V_LOW, SWING_V_MIDDLE, SWING_V_HIGH, SWING_V_HIGHEST, SWING_V_AUTO)
        private const val HDR_MARK = 8360
        private const val BIT_MARK = 554
        private const val HDR_SPACE = 4248
        private const val ONE_SPACE = 1592
        private const val ZERO_SPACE = 545

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.HEAT -> HEAT
                StdMode.DRY -> DRY
                StdMode.FAN -> FAN
                else -> COOL
            }

        fun convertFan(
            speed: StdFan,
            model: Int,
        ): Int {
            val low = if (model == KKG29AC1) KKG29_FAN_LOW else FAN_LOW
            val med = if (model == KKG29AC1) KKG29_FAN_MED else FAN_MED
            return when (speed) {
                StdFan.MIN, StdFan.LOW -> low
                StdFan.MEDIUM -> med
                StdFan.HIGH, StdFan.MAX -> FAN_HIGH
                else -> FAN_AUTO
            }
        }

        fun convertSwingV(position: StdSwingV): Int =
            when (position) {
                StdSwingV.HIGHEST -> SWING_V_HIGHEST
                StdSwingV.HIGH -> SWING_V_HIGH
                StdSwingV.MIDDLE -> SWING_V_MIDDLE
                StdSwingV.LOW -> SWING_V_LOW
                StdSwingV.LOWEST -> SWING_V_LOWEST
                StdSwingV.OFF -> SWING_V_OFF
                else -> SWING_V_AUTO
            }

        /** IRac::mirage(), i.e. IRMirageAc::fromCommon(), in Celsius with every option off. */
        fun irac(
            model: Int,
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = MirageAc(model)
            ac.setPower(i.power)
            ac.setTemp(i.degrees)
            ac.setMode(convertMode(i.mode))
            ac.setFan(convertFan(i.fan, model))
            ac.setTurbo(false)
            ac.setSleep(false)
            ac.setLight(false)
            ac.setSwingV(convertSwingV(i.swingv))
            ac.setSwingH(false)
            ac.setQuiet(false)
            ac.setCleanToggle(false)
            ac.setFilter(false)
            ac.clearClock()
            ac.clearIFeel()
            ac.clearTimers()
            ac.send(tx)
            return ac.hex()
        }
    }
}
