// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the MIDEA A/C protocol from IRremoteESP8266 v2.9.0
// (src/ir_Midea.h, src/ir_Midea.cpp, src/IRac.cpp).
//   Copyright 2017 bwze, crankyoldgit
//   Copyright 2017 David Conran
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what IRac::midea() uses is ported (Celsius, no sensor temperature, quiet,
// turbo, econo, light, clean and sleep off, built without KAYSUN_AC); timings are recorded
// instead of driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRMideaAC. */
internal class MideaAc {
    private val s = U64(0xA1826FFFFF62L)
    private var swingVToggle = false

    // Byte 1: SensorTemp:7 disableSensor:1. Byte 2: -:1 OffTimer:6 BeepDisable:1.
    // Byte 3: Temp:5 useFahrenheit:1. Byte 4: Mode:3 Fan:2 -:1 Sleep:1 Power:1. Byte 5: Type:3.
    private var temp: Int
        get() = s[24, 5]
        set(value) {
            s[24, 5] = value
        }

    private val useFahrenheit get() = s.bit(29)

    fun setPower(on: Boolean) = s.setBit(39, on)

    fun setMode(mode: Int) {
        s[32, 3] = if (mode in COOL..FAN) mode else AUTO
    }

    fun setUseCelsius(on: Boolean) {
        if (on == useFahrenheit) {
            val native = getTemp(!on)
            s.setBit(29, !on)
            setTemp(native, !on)
        }
    }

    fun setTemp(
        value: Int,
        useCelsius: Boolean,
    ) {
        val max = if (useCelsius) MAX_TEMP_C else MAX_TEMP_F
        val min = if (useCelsius) MIN_TEMP_C else MIN_TEMP_F
        val t = minOf(max, maxOf(min, value))
        val next =
            when {
                !useFahrenheit && !useCelsius -> (fahrenheitToCelsius(t.toFloat()) - MIN_TEMP_C).toInt()
                useFahrenheit && useCelsius -> (celsiusToFahrenheit(t.toFloat()) - MIN_TEMP_F).toInt()
                else -> t - min
            }
        temp = next and 0xFF
    }

    private fun getTemp(celsius: Boolean): Int {
        var t = temp + if (!useFahrenheit) MIN_TEMP_C else MIN_TEMP_F
        if (celsius && useFahrenheit) t = (fahrenheitToCelsius(t.toFloat()) + 0.5f).toInt() and 0xFF
        if (!celsius && !useFahrenheit) t = celsiusToFahrenheit(t.toFloat()).toInt() and 0xFF
        return t
    }

    fun setEnableSensorTemp(on: Boolean) {
        s.setBit(15, !on)
        if (on) {
            setType(TYPE_FOLLOW)
        } else {
            setType(TYPE_COMMAND)
            s[8, 7] = SENSOR_TEMP_ON_TIMER_OFF
        }
    }

    private fun setType(type: Int) {
        when (type) {
            TYPE_FOLLOW -> {
                s.setBit(23, false)
                s[40, 3] = type
            }

            TYPE_SPECIAL -> {
                s[40, 3] = type
            }

            else -> {
                s[40, 3] = TYPE_COMMAND
                s.setBit(23, true)
            }
        }
    }

    fun setFan(fan: Int) {
        s[35, 2] = if (fan > FAN_HIGH) FAN_AUTO else fan
    }

    fun setSwingVToggle(on: Boolean) {
        swingVToggle = on
    }

    fun setSleep(on: Boolean) = s.setBit(38, on)

    private fun raw(): Long {
        s[0, 8] = calcChecksum(s.raw)
        return s.raw
    }

    /** IRMideaAC::send() with quiet, econo, turbo, light, clean and 8C heat never toggled. */
    fun send(tx: IrSend) {
        sendMidea(tx, raw())
        if (swingVToggle && s.raw != TOGGLE_SWING_V) sendMidea(tx, TOGGLE_SWING_V)
        swingVToggle = false
    }

    fun hex(): String = raw().hex16()

    companion object {
        const val COOL = 0
        const val DRY = 1
        const val AUTO = 2
        const val HEAT = 3
        const val FAN = 4
        const val FAN_AUTO = 0
        const val FAN_LOW = 1
        const val FAN_MED = 2
        const val FAN_HIGH = 3
        const val MIN_TEMP_F = 62
        const val MAX_TEMP_F = 86
        const val MIN_TEMP_C = 17
        const val MAX_TEMP_C = 30
        const val SENSOR_TEMP_ON_TIMER_OFF = 0b1111111
        const val TYPE_COMMAND = 0b001
        const val TYPE_SPECIAL = 0b010
        const val TYPE_FOLLOW = 0b100
        const val TOGGLE_SWING_V = 0xA201FFFFFF7CL
        private const val BITS = 48
        private const val TICK = 80
        private const val BIT_MARK = 7 * TICK
        private const val ONE_SPACE = 21 * TICK
        private const val ZERO_SPACE = 7 * TICK
        private const val HDR_MARK = 56 * TICK
        private const val HDR_SPACE = 56 * TICK
        private const val MIN_GAP = (56 + 7 + 7) * TICK

        fun calcChecksum(state: Long): Int {
            var sum = 0
            var t = state
            repeat(5) {
                t = t ushr 8
                sum += reverseBits(t and 0xFF, 8).toInt()
            }
            sum = (256 - (sum and 0xFF)) and 0xFF
            return reverseBits(sum.toLong(), 8).toInt()
        }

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

        /** IRsend::sendMidea() with no repeat: the message, then its inverse. */
        fun sendMidea(
            tx: IrSend,
            value: Long,
        ) {
            tx.enableIROut(38)
            var data = value
            repeat(2) {
                tx.mark(HDR_MARK)
                tx.space(HDR_SPACE)
                var i = 8
                while (i <= BITS) {
                    tx.sendData(BIT_MARK, ONE_SPACE, BIT_MARK, ZERO_SPACE, (data ushr (BITS - i)) and 0xFF, 8, true)
                    i += 8
                }
                tx.mark(BIT_MARK)
                tx.space(MIN_GAP)
                data = data.inv()
            }
            tx.space(100_000)
        }

        /** IRac::midea() in Celsius without sensor temperature or optional features. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = MideaAc()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setUseCelsius(true)
            ac.setTemp(i.degrees, true)
            ac.setEnableSensorTemp(false)
            ac.setFan(convertFan(i.fan))
            ac.setSwingVToggle(i.swingv != StdSwingV.OFF)
            ac.setSleep(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}
