// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the TOSHIBA_AC A/C protocol from IRremoteESP8266 v2.9.0
// (src/ir_Toshiba.h, src/ir_Toshiba.cpp, src/IRac.cpp).
//   Copyright 2017 David Conran
//   Copyright 2017-2021 David Conran
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what IRac::toshiba() uses is ported (turbo, econo and filter off);
// timings are recorded instead of driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRToshibaAC. */
internal class ToshibaAc {
    private val raw = ByteArray(LENGTH_LONG)
    private var prevMode: Int
    private var sendSwing = false
    private var swingMode = 0

    init {
        bytesOf(0xF2, 0x0D, 0x03, 0xFC, 0x01).copyInto(raw)
        setTemp(22)
        setSwing(SWING_OFF)
        prevMode = getMode(false)
    }

    // Byte 2: Length:4 Model:4. Byte 4: LongMsg@3 ShortMsg@5. Byte 5: Swing:3 Temp:4@4.
    // Byte 6: Mode:3 Fan:3@5. Byte 7: Filter@4. Byte 8: EcoTurbo.
    private fun stateLength(): Int = minOf((raw.u8(2) and 0xF) + MIN_LENGTH, LENGTH_LONG)

    private fun setStateLength(size: Int) {
        if (size < MIN_LENGTH) return
        raw.setBits(2, 0, 4, size - MIN_LENGTH)
    }

    fun setTemp(degrees: Int) = raw.setBits(5, 4, 4, degrees.clamp(MIN_TEMP, MAX_TEMP) - MIN_TEMP)

    fun setFan(speed: Int) {
        var fan = minOf(speed, FAN_MAX)
        if (fan > FAN_AUTO) fan++
        raw.setBits(6, 5, 3, fan)
    }

    fun setSwing(setting: Int) {
        if (setting == SWING_STEP || setting == SWING_ON || setting == SWING_OFF || setting == SWING_TOGGLE) {
            sendSwing = true
            swingMode = setting
            if (stateLength() == LENGTH_SHORT) raw.setBits(5, 0, 3, setting)
        }
    }

    private fun getMode(rawMode: Boolean): Int {
        val mode = raw.bits(6, 0, 3)
        return if (!rawMode && mode == OFF) prevMode else mode
    }

    fun setMode(mode: Int) {
        if (mode != prevMode) setStateLength(LENGTH)
        when (mode) {
            AUTO, COOL, DRY, HEAT, FAN -> {
                prevMode = mode
                raw.setBits(6, 0, 3, mode)
            }

            OFF -> {
                raw.setBits(6, 0, 3, mode)
            }

            else -> {
                prevMode = AUTO
                raw.setBits(6, 0, 3, AUTO)
            }
        }
    }

    fun setPower(on: Boolean) {
        if (on) {
            if (getMode(true) == OFF) setMode(prevMode)
        } else {
            setMode(OFF)
        }
    }

    private fun getTurbo() = stateLength() == LENGTH_LONG && raw.u8(8) == TURBO_ON

    private fun getEcono() = stateLength() == LENGTH_LONG && raw.u8(8) == ECONO_ON

    fun setTurbo(on: Boolean) {
        if (on) {
            raw.set(8, TURBO_ON)
            setStateLength(LENGTH_LONG)
        } else if (!getEcono()) {
            setStateLength(LENGTH)
        }
    }

    fun setEcono(on: Boolean) {
        if (on) {
            raw.set(8, ECONO_ON)
            setStateLength(LENGTH_LONG)
        } else if (!getTurbo()) {
            setStateLength(LENGTH)
        }
    }

    fun setFilter(on: Boolean) {
        raw.setBit(7, 4, on)
        if (on) setStateLength(minOf(LENGTH, stateLength()))
    }

    private fun fixedRaw(): ByteArray {
        val length = stateLength()
        if (length >= MIN_LENGTH) {
            raw.setBit(4, 5, length == LENGTH_SHORT)
            raw.setBit(4, 3, length == LENGTH_LONG)
            raw.invertBytePairs(0, INVERTED_LENGTH)
            raw.set(length - 1, raw.xorBytes(0, length - 1))
        }
        return raw
    }

    /** IRToshibaAC::send() with the default single repeat. */
    fun send(tx: IrSend) {
        val backup = raw.copyOf()
        sendToshiba(tx, fixedRaw(), stateLength())
        if (sendSwing && stateLength() != LENGTH_SHORT) {
            setStateLength(LENGTH_SHORT)
            setTemp(MIN_TEMP)
            setSwing(swingMode)
            sendToshiba(tx, fixedRaw(), stateLength())
            backup.copyInto(raw)
        }
        sendSwing = false
    }

    fun hex(): String {
        fixedRaw()
        return raw.hex(stateLength())
    }

    companion object {
        const val SWING_STEP = 0
        const val SWING_ON = 1
        const val SWING_OFF = 2
        const val SWING_TOGGLE = 4
        const val MIN_TEMP = 17
        const val MAX_TEMP = 30
        const val AUTO = 0
        const val COOL = 1
        const val DRY = 2
        const val HEAT = 3
        const val FAN = 4
        const val OFF = 7
        const val FAN_AUTO = 0
        const val FAN_MAX = 5
        const val TURBO_ON = 1
        const val ECONO_ON = 3
        private const val MIN_LENGTH = 6
        private const val INVERTED_LENGTH = 4
        private const val LENGTH = 9
        private const val LENGTH_SHORT = 7
        private const val LENGTH_LONG = 10
        private const val HDR_MARK = 4400
        private const val HDR_SPACE = 4300
        private const val BIT_MARK = 580
        private const val ONE_SPACE = 1600
        private const val ZERO_SPACE = 490
        private const val USUAL_GAP = 7400

        fun sendToshiba(
            tx: IrSend,
            data: ByteArray,
            nbytes: Int,
        ) = tx.sendGeneric(
            HDR_MARK,
            HDR_SPACE,
            BIT_MARK,
            ONE_SPACE,
            BIT_MARK,
            ZERO_SPACE,
            BIT_MARK,
            USUAL_GAP,
            data,
            nbytes,
            38,
            true,
            1,
            50,
        )

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.COOL -> COOL
                StdMode.HEAT -> HEAT
                StdMode.DRY -> DRY
                StdMode.FAN -> FAN
                StdMode.OFF -> OFF
                else -> AUTO
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN -> FAN_MAX - 4
                StdFan.LOW -> FAN_MAX - 3
                StdFan.MEDIUM -> FAN_MAX - 2
                StdFan.HIGH -> FAN_MAX - 1
                StdFan.MAX -> FAN_MAX
                else -> FAN_AUTO
            }

        /** IRac::toshiba() with turbo, econo and filter off. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = ToshibaAc()
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwing(if (i.swingv == StdSwingV.OFF) SWING_OFF else SWING_ON)
            ac.setTurbo(false)
            ac.setEcono(false)
            ac.setFilter(false)
            ac.setPower(i.power)
            ac.send(tx)
            return ac.hex()
        }
    }
}
