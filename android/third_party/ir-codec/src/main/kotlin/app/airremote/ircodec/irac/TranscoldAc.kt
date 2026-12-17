// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the TRANSCOLD A/C protocol from IRremoteESP8266 v2.9.0
// (src/ir_Transcold.h, src/ir_Transcold.cpp, src/IRac.cpp).
//   Copyright 2020 Chandrashekar Shetty (iamDshetty)
//   Copyright 2020 crankyoldgit
//   Copyright 2021 siriuslzx
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what IRac::transcold() uses is ported; timings are recorded instead of
// driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRTranscoldAc. */
internal class TranscoldAc {
    private val state = U64(KNOWN_GOOD_STATE)
    private var special = OFF

    private fun isSpecialState() = special == OFF || special == SWING

    private fun raw(): Long = if (isSpecialState()) special else state.raw

    fun setTemp(desired: Int) {
        val temp = desired.clamp(TEMP_MIN, TEMP_MAX) - TEMP_MIN + 1
        state[8, 4] = reverseBits(invert4(temp), 4).toInt()
    }

    private fun getTemp(): Int = (reverseBits(invert4(state[8, 4]), 4).toInt() + TEMP_MIN - 1) and 0xFF

    private fun invert4(value: Int): Long = (value xor 0xF).toLong()

    fun setPower(on: Boolean) {
        special = if (on) KNOWN_GOOD_STATE else OFF
    }

    fun setSwing() {
        special = SWING
    }

    fun setMode(mode: Int) {
        var actual = mode
        when (actual) {
            AUTO, DRY -> {
                state[16, 4] = FAN_AUTO0
            }

            COOL, HEAT, FAN -> {
                state[16, 4] = FAN_AUTO
            }

            else -> {
                actual = AUTO
                state[16, 4] = FAN_AUTO0
            }
        }
        setTemp(getTemp())
        if (actual == FAN) {
            actual = DRY
            state[8, 4] = FAN_TEMP_CODE
        }
        state[12, 4] = actual
    }

    private fun getMode(): Int {
        val mode = state[12, 4]
        return if (mode == DRY && state[8, 4] == FAN_TEMP_CODE) FAN else mode
    }

    fun setFan(speed: Int) {
        var newSpeed = speed
        when (getMode()) {
            AUTO, DRY -> if (speed == FAN_AUTO) newSpeed = FAN_AUTO0
            else -> if (speed == FAN_AUTO0) newSpeed = FAN_AUTO
        }
        if (speed !in VALID_FANS) newSpeed = FAN_AUTO
        state[16, 4] = newSpeed
    }

    fun send(tx: IrSend) {
        sendTranscold(tx, raw())
        if (isSpecialState()) special = KNOWN_GOOD_STATE
    }

    fun hex(): String = raw().hex16()

    companion object {
        const val COOL = 0b0110
        const val DRY = 0b1100
        const val AUTO = 0b1110
        const val HEAT = 0b1010
        const val FAN = 0b0010
        const val FAN_MIN = 0b1001
        const val FAN_MED = 0b1101
        const val FAN_MAX = 0b1011
        const val FAN_AUTO = 0b1111
        const val FAN_AUTO0 = 0b0110
        const val FAN_ZONE_FOLLOW = 0b0000
        const val FAN_FIXED = 0b1100
        val VALID_FANS = setOf(FAN_AUTO, FAN_AUTO0, FAN_MIN, FAN_MED, FAN_MAX, FAN_ZONE_FOLLOW, FAN_FIXED)
        const val TEMP_MIN = 18
        const val TEMP_MAX = 30
        const val FAN_TEMP_CODE = 0b1111
        const val OFF = 0b111011110111100101010100L
        const val SWING = 0b111001110110000101010100L
        const val KNOWN_GOOD_STATE = 0xE96554L
        private const val HDR_MARK = 5944
        private const val BIT_MARK = 555
        private const val HDR_SPACE = 7563
        private const val ONE_SPACE = 3556
        private const val ZERO_SPACE = 1526
        private const val BITS = 24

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
                StdFan.MIN, StdFan.LOW -> FAN_MIN
                StdFan.MEDIUM -> FAN_MED
                StdFan.HIGH, StdFan.MAX -> FAN_MAX
                else -> FAN_AUTO
            }

        /** IRsend::sendTranscold() with no repeat: every byte followed by its inverse. */
        fun sendTranscold(
            tx: IrSend,
            data: Long,
        ) {
            tx.enableIROut(38)
            tx.mark(HDR_MARK)
            tx.space(HDR_SPACE)
            var i = 8
            while (i <= BITS) {
                val segment = ((data ushr (BITS - i)) and 0xFF).toInt()
                val both = (segment shl 8) or (segment.inv() and 0xFF)
                tx.sendData(BIT_MARK, ONE_SPACE, BIT_MARK, ZERO_SPACE, both.toLong(), 16, true)
                i += 8
            }
            tx.mark(BIT_MARK)
            tx.space(HDR_SPACE)
            tx.mark(BIT_MARK)
            tx.space(100_000)
        }

        /** IRac::transcold() with horizontal swing off. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = TranscoldAc()
            ac.setPower(i.power)
            if (!i.power) {
                ac.send(tx)
                return ac.hex()
            }
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            if (i.swingv != StdSwingV.OFF) {
                ac.setSwing()
                ac.send(tx)
            }
            ac.send(tx)
            return ac.hex()
        }
    }
}
