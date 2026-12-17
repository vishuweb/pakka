// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the FUJITSU_AC A/C protocol from IRremoteESP8266 v2.9.0
// (src/ir_Fujitsu.h, src/ir_Fujitsu.cpp, src/IRac.cpp).
//   Copyright 2017 Jonny Graham
//   Copyright 2017-2022 David Conran
//   Copyright 2018-2022 David Conran
//   Copyright 2021 siriuslzx
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what IRac::fujitsu() uses is ported (Celsius, horizontal swing, quiet, turbo,
// econo, filter, clean and sleep off); timings are recorded instead of driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRFujitsuAC. */
internal class FujitsuAc(
    private val model: Int,
) {
    private val longcode = ByteArray(LENGTH)
    private val shortcode = ByteArray(LENGTH_SHORT)
    private var cmd = CMD_TURN_ON
    private val stateLength = if (model == ARDB1 || model == ARJW2) LENGTH - 1 else LENGTH
    private val stateLengthShort = if (model == ARDB1 || model == ARJW2) LENGTH_SHORT - 1 else LENGTH_SHORT

    init {
        setTemp(24f)
        longcode.setBits(10, 0, 3, FAN_HIGH)
        longcode.setBits(9, 0, 3, MODE_COOL)
        longcode.setBits(10, 4, 2, SWING_BOTH)
        cmd = CMD_TURN_ON
        longcode.set(0, 0x14)
        longcode.set(1, 0x63)
        longcode.set(3, 0x10)
        longcode.set(4, 0x10)
    }

    // Byte 5: Cmd. Byte 6: RestLength. Byte 7: Protocol. Byte 8: Power@0 Fahrenheit@1 Temp:6@2.
    // Byte 9: Mode:3 Clean@3 TimerType:2@4. Byte 10: Fan:3 Swing:2@4. Bytes 11-13: timers.
    // Byte 14: Filter@3 unknown@5 OutsideQuiet@7.
    fun setCmd(command: Int) {
        cmd =
            when (command) {
                CMD_TURN_OFF, CMD_TURN_ON, CMD_STAY_ON, CMD_STEP_VERT, CMD_TOGGLE_SWING_VERT -> {
                    command
                }

                CMD_STEP_HORIZ, CMD_TOGGLE_SWING_HORIZ -> {
                    if (model == ARRAH2E ||
                        model == ARJW2
                    ) {
                        command
                    } else {
                        CMD_STAY_ON
                    }
                }

                CMD_ECONO, CMD_POWERFUL -> {
                    if (model == ARREB1E || model == ARREW4E) command else CMD_STAY_ON
                }

                else -> {
                    CMD_STAY_ON
                }
            }
    }

    fun setTemp(temp: Float) {
        longcode.setBit(8, 1, false) // setCelsius(true)
        val t = minOf(MAX_TEMP, maxOf(MIN_TEMP, temp))
        val value = if (model == ARREW4E) (t - TEMP_OFFSET_C / 2) * 2 else (t - TEMP_OFFSET_C) * 4
        longcode.setBits(8, 2, 6, value.toInt())
        setCmd(CMD_STAY_ON)
    }

    fun setFanSpeed(speed: Int) {
        longcode.setBits(10, 0, 3, if (speed > FAN_QUIET) FAN_HIGH else speed)
        setCmd(CMD_STAY_ON)
    }

    fun setMode(mode: Int) {
        longcode.setBits(9, 0, 3, if (mode > MODE_HEAT) MODE_HEAT else mode)
        setCmd(CMD_STAY_ON)
    }

    fun setSwing(swingMode: Int) {
        val max = if (model == ARDB1 || model == ARREB1E || model == ARRY4) SWING_VERT else SWING_BOTH
        longcode.setBits(10, 4, 2, if (swingMode > max) max else swingMode)
        setCmd(CMD_STAY_ON)
    }

    fun setFilter(on: Boolean) {
        longcode.setBit(14, 3, on)
        setCmd(CMD_STAY_ON)
    }

    fun setClean(on: Boolean) {
        longcode.setBit(9, 3, on)
        setCmd(CMD_STAY_ON)
    }

    private fun timerType(): Int = if (model == ARRAH2E || model == ARREB1E) longcode.bits(9, 4, 2) else STOP_TIMERS

    /** setSleepTimer(0): no off or sleep timer. */
    fun clearSleepTimer() {
        setOffTimerField(0)
        if (timerType() != ON_TIMER) longcode.setBits(9, 4, 2, STOP_TIMERS)
    }

    private fun setOffTimerField(minutes: Int) {
        longcode.set(11, minutes and 0xFF)
        longcode.setBits(12, 0, 3, minutes ushr 8)
    }

    private fun offTimerField(): Int = longcode.u8(11) or (longcode.bits(12, 0, 3) shl 8)

    private fun onTimerField(): Int = longcode.bits(12, 4, 4) or (longcode.bits(13, 0, 7) shl 4)

    fun setPower(on: Boolean) = setCmd(if (on) CMD_TURN_ON else CMD_TURN_OFF)

    private fun get10CHeat(): Boolean =
        (model == ARRAH2E || model == ARREW4E) &&
            longcode.bit(9, 3) && longcode.bit(8, 0) && longcode.bits(9, 0, 3) == MODE_FAN &&
            longcode.bits(10, 0, 3) == FAN_AUTO && longcode.bits(10, 4, 2) == SWING_OFF

    /** IRFujitsuAC::updateUseLongOrShort(): true for a full (long) message. */
    private fun updateUseLongOrShort(): Boolean {
        if (cmd in SHORT_COMMANDS) {
            longcode.set(5, cmd)
            return false
        }
        when (model) {
            ARRY4, ARRAH2E, ARREB1E, ARREW4E -> longcode.set(5, 0xFE)
            ARDB1, ARJW2 -> longcode.set(5, 0xFC)
        }
        return true
    }

    private fun checkSum() {
        if (updateUseLongOrShort()) {
            longcode.set(6, stateLength - 7)
            longcode.set(7, if (model == ARREW4E) 0x31 else 0x30)
            longcode.setBit(8, 0, cmd == CMD_TURN_ON || get10CHeat())
            if (model != ARREB1E && model != ARREW4E) {
                longcode.setBit(14, 7, false)
                if (model != ARRAH2E) longcode.setBits(9, 4, 2, STOP_TIMERS)
            }
            if (model != ARRY4) {
                if (model != ARRAH2E && model != ARREW4E) longcode.setBit(9, 3, false)
                longcode.setBit(14, 3, false)
            }
            val offTimer = if (timerType() == OFF_TIMER || timerType() == SLEEP_TIMER) offTimerField() else 0
            val onTimer = if (timerType() == ON_TIMER) onTimerField() else 0
            setOffTimerField(offTimer)
            longcode.setBits(12, 4, 4, onTimer and 0xF)
            longcode.setBits(13, 0, 7, onTimer ushr 4)
            longcode.setBit(12, 3, offTimer > 0)
            longcode.setBit(13, 7, onTimer > 0)
            var complement = 0
            val checksum: Int
            when (model) {
                ARDB1, ARJW2 -> {
                    longcode.setBits(10, 4, 2, SWING_OFF)
                    checksum = longcode.sumBytes(0, stateLength - 1)
                    complement = 0x9B
                }

                else -> {
                    if (model == ARREB1E || model == ARRAH2E || model == ARRY4) longcode.setBit(14, 5, true)
                    checksum = longcode.sumBytes(stateLengthShort, stateLength - stateLengthShort - 1)
                }
            }
            longcode.set(stateLength - 1, complement - checksum)
        } else {
            longcode.copyInto(shortcode, 0, 0, stateLengthShort)
            if (model == ARRY4 || model == ARRAH2E || model == ARREB1E || model == ARREW4E) {
                shortcode.set(stateLengthShort - 1, shortcode.u8(stateLengthShort - 2).inv())
            }
        }
    }

    private fun isLongCode(): Boolean = longcode.u8(5) == 0xFE || longcode.u8(5) == 0xFC

    private fun raw(): ByteArray {
        checkSum()
        return if (isLongCode()) longcode else shortcode
    }

    private fun length(): Int = if (cmd in SHORT_COMMANDS) stateLengthShort else stateLength

    fun send(tx: IrSend) {
        val data = raw()
        tx.sendGeneric(
            HDR_MARK,
            HDR_SPACE,
            BIT_MARK,
            ONE_SPACE,
            BIT_MARK,
            ZERO_SPACE,
            BIT_MARK,
            MIN_GAP,
            data,
            length(),
            38,
            false,
            0,
            50,
        )
    }

    fun hex(): String = raw().hex(length())

    companion object {
        const val ARRAH2E = 1
        const val ARDB1 = 2
        const val ARREB1E = 3
        const val ARJW2 = 4
        const val ARRY4 = 5
        const val ARREW4E = 6
        const val MODE_AUTO = 0x0
        const val MODE_COOL = 0x1
        const val MODE_DRY = 0x2
        const val MODE_FAN = 0x3
        const val MODE_HEAT = 0x4
        const val CMD_STAY_ON = 0x00
        const val CMD_TURN_ON = 0x01
        const val CMD_TURN_OFF = 0x02
        const val CMD_ECONO = 0x09
        const val CMD_POWERFUL = 0x39
        const val CMD_STEP_VERT = 0x6C
        const val CMD_TOGGLE_SWING_VERT = 0x6D
        const val CMD_STEP_HORIZ = 0x79
        const val CMD_TOGGLE_SWING_HORIZ = 0x7A
        private val SHORT_COMMANDS =
            setOf(
                CMD_TURN_OFF,
                CMD_ECONO,
                CMD_POWERFUL,
                CMD_STEP_VERT,
                CMD_TOGGLE_SWING_VERT,
                CMD_STEP_HORIZ,
                CMD_TOGGLE_SWING_HORIZ,
            )
        const val FAN_AUTO = 0x00
        const val FAN_HIGH = 0x01
        const val FAN_MED = 0x02
        const val FAN_LOW = 0x03
        const val FAN_QUIET = 0x04
        const val MIN_TEMP = 16f
        const val MAX_TEMP = 30f
        const val TEMP_OFFSET_C = 16
        const val SWING_OFF = 0x00
        const val SWING_VERT = 0x01
        const val SWING_HORIZ = 0x02
        const val SWING_BOTH = 0x03
        const val STOP_TIMERS = 0b00
        const val SLEEP_TIMER = 0b01
        const val OFF_TIMER = 0b10
        const val ON_TIMER = 0b11
        private const val LENGTH = 16
        private const val LENGTH_SHORT = 7
        private const val HDR_MARK = 3324
        private const val HDR_SPACE = 1574
        private const val BIT_MARK = 448
        private const val ONE_SPACE = 1182
        private const val ZERO_SPACE = 390
        private const val MIN_GAP = 8100

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.COOL -> MODE_COOL
                StdMode.HEAT -> MODE_HEAT
                StdMode.DRY -> MODE_DRY
                StdMode.FAN -> MODE_FAN
                else -> MODE_AUTO
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN -> FAN_QUIET
                StdFan.LOW -> FAN_LOW
                StdFan.MEDIUM -> FAN_MED
                StdFan.HIGH, StdFan.MAX -> FAN_HIGH
                else -> FAN_AUTO
            }

        /** IRac::fujitsu() in Celsius with horizontal swing and every option off. */
        fun irac(
            model: Int,
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = FujitsuAc(model)
            if (i.power) {
                ac.setMode(convertMode(i.mode))
                ac.setTemp(i.degrees.toFloat())
                ac.setFanSpeed(convertFan(i.fan))
                ac.setSwing(if (i.swingv.code > StdSwingV.OFF.code) SWING_VERT else SWING_OFF)
                ac.setFilter(false)
                ac.setClean(false)
                ac.clearSleepTimer()
                ac.setPower(true)
            } else {
                ac.setPower(false)
            }
            ac.send(tx)
            return ac.hex()
        }
    }
}
