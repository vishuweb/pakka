// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the COOLIX A/C protocol from IRremoteESP8266 v2.9.0
// (src/ir_Coolix.h, src/ir_Coolix.cpp, src/IRac.cpp).
//   Copyright 2017,2019 David Conran
//   Copyright 2018 David Conran
//   Copyright bakrus
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what IRac::coolix() uses is ported, with iFeel, turbo,
// light, clean and sleep off; timings are recorded instead of driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRCoolixAC. */
internal class CoolixAc {
    private val state = U64()
    private var saved = 0L
    private var savedFan = 0
    private var powerFlag = false
    private var swingFlag = false

    init {
        stateReset()
    }

    private var raw: Long
        get() = state.raw
        set(value) {
            state.raw = value
        }

    private fun stateReset() {
        loadRaw(DEFAULT_STATE)
        savedFan = fan
        clearSensorTemp()
        powerFlag = false
        swingFlag = false
    }

    private fun loadRaw(code: Long) {
        powerFlag = true
        if (!handleSpecialState(code) && code == CMD_FAN) {
            setMode(FAN)
            return
        }
        raw = code
    }

    private fun isSpecialState(): Boolean = raw in SPECIAL

    private fun handleSpecialState(data: Long): Boolean {
        when (data) {
            OFF -> {
                powerFlag = false
            }

            SWING -> {
                swingFlag = !swingFlag
            }

            in SPECIAL -> {}

            else -> {
                return false
            }
        }
        return true
    }

    private fun updateAndSaveState(rawState: Long) {
        if (!isSpecialState()) saved = raw
        raw = rawState
    }

    private fun recoverSavedState() {
        if (isSpecialState()) raw = saved
        if (isSpecialState()) stateReset()
    }

    private var tempRaw: Int
        get() = state[4, 4]
        set(value) {
            state[4, 4] = value
        }

    private var fan: Int
        get() = state[13, 3]
        set(value) {
            state[13, 3] = value
        }

    fun setTemp(desired: Int) {
        // The Fahrenheit ranges (63-86) are never reached with Celsius input.
        tempRaw = TEMP_MAP[desired.clamp(TEMP_MIN, TEMP_MAX) - TEMP_MIN]
    }

    private fun getTemp(): Int {
        val index = TEMP_MAP.indexOf(tempRaw)
        return if (index >= 0) TEMP_MIN + index else TEMP_MAX
    }

    fun setPower(on: Boolean) {
        if (!on) {
            updateAndSaveState(OFF)
        } else if (!powerFlag) {
            recoverSavedState()
        }
        powerFlag = on
    }

    fun setSwing() {
        updateAndSaveState(SWING)
        swingFlag = !swingFlag
    }

    private fun swingVStep(): Boolean = raw == SWING_V

    private fun setZoneFollow(on: Boolean) {
        state.setBit(1, on)
        state.setBit(19, on)
        setFan(if (on) FAN_ZONE_FOLLOW else savedFan)
    }

    fun clearSensorTemp() {
        setZoneFollow(false)
        state[8, 5] = SENSOR_TEMP_IGNORE
    }

    fun setMode(mode: Int) {
        var actual = mode
        when (actual) {
            AUTO, DRY -> {
                setFan(FAN_AUTO0, false)
            }

            COOL, HEAT, FAN -> {
                setFan(FAN_AUTO, false)
            }

            else -> {
                setMode(AUTO)
                setFan(FAN_AUTO0, false)
                return
            }
        }
        setTemp(getTemp())
        if (mode == FAN) {
            actual = DRY
            tempRaw = FAN_TEMP_CODE
        }
        state[2, 2] = actual
    }

    private fun getMode(): Int {
        val mode = state[2, 2]
        return if (mode == DRY && tempRaw == FAN_TEMP_CODE) FAN else mode
    }

    fun setFan(
        speed: Int,
        modeCheck: Boolean = true,
    ) {
        var newSpeed = speed
        when (speed) {
            FAN_AUTO -> {
                if (modeCheck && (getMode() == AUTO || getMode() == DRY)) newSpeed = FAN_AUTO0
            }

            FAN_AUTO0 -> {
                if (modeCheck && getMode() != AUTO && getMode() != DRY) newSpeed = FAN_AUTO
            }

            FAN_MIN, FAN_MED, FAN_MAX, FAN_ZONE_FOLLOW, FAN_FIXED -> {}

            else -> {
                newSpeed = FAN_AUTO
            }
        }
        savedFan = if (fan == FAN_ZONE_FOLLOW) savedFan else fan
        fan = newSpeed
    }

    /** IRCoolixAC::send() with the default single repeat. */
    fun send(tx: IrSend) {
        val repeat = DEFAULT_REPEAT
        // Operator precedence in the original makes this "1 unless the difference is 0".
        val repeatOverride = if (repeat - (if (swingVStep() && repeat > 0) 1 else 0) != 0) 1 else 0
        sendCoolix(tx, raw, BITS, repeatOverride)
        recoverSavedState()
    }

    fun hex(): String = raw.hex16()

    companion object {
        const val COOL = 0b000
        const val DRY = 0b001
        const val AUTO = 0b010
        const val HEAT = 0b011
        const val FAN = 0b100
        const val FAN_MIN = 0b100
        const val FAN_MED = 0b010
        const val FAN_MAX = 0b001
        const val FAN_AUTO = 0b101
        const val FAN_AUTO0 = 0b000
        const val FAN_ZONE_FOLLOW = 0b110
        const val FAN_FIXED = 0b111
        const val TEMP_MIN = 17
        const val TEMP_MAX = 30
        const val FAN_TEMP_CODE = 0b1110
        const val SENSOR_TEMP_IGNORE = 0b11111
        val TEMP_MAP =
            intArrayOf(
                0b0000,
                0b0001,
                0b0011,
                0b0010,
                0b0110,
                0b0111,
                0b0101,
                0b0100,
                0b1100,
                0b1101,
                0b1001,
                0b1000,
                0b1010,
                0b1011,
            )
        const val OFF = 0xB27BE0L
        const val SWING = 0xB26BE0L
        const val SWING_V = 0xB20FE0L
        const val SLEEP = 0xB2E003L
        const val TURBO = 0xB5F5A2L
        const val LED = 0xB5F5A5L
        const val CLEAN = 0xB5F5AAL
        const val CMD_FAN = 0xB2BFE4L
        const val DEFAULT_STATE = 0xB21FC8L
        val SPECIAL = setOf(CLEAN, LED, OFF, SWING, SWING_V, SLEEP, TURBO)
        const val BITS = 24
        const val DEFAULT_REPEAT = 1

        private const val TICK = 276
        private const val BIT_MARK = 2 * TICK
        private const val ONE_SPACE = 6 * TICK
        private const val ZERO_SPACE = 2 * TICK
        private const val HDR_MARK = 17 * TICK
        private const val HDR_SPACE = 16 * TICK
        private const val MIN_GAP = (17 + 2) * TICK
        private const val DEFAULT_MESSAGE_GAP = 100_000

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

        /** IRsend::sendCOOLIX(): every byte followed by its inverse, MSB first. */
        fun sendCoolix(
            tx: IrSend,
            data: Long,
            nbits: Int,
            repeat: Int,
        ) {
            tx.enableIROut(38)
            for (r in 0..repeat) {
                tx.mark(HDR_MARK)
                tx.space(HDR_SPACE)
                var i = 8
                while (i <= nbits) {
                    val segment = (data ushr (nbits - i)) and 0xFF
                    tx.sendData(BIT_MARK, ONE_SPACE, BIT_MARK, ZERO_SPACE, segment, 8, true)
                    tx.sendData(BIT_MARK, ONE_SPACE, BIT_MARK, ZERO_SPACE, segment xor 0xFF, 8, true)
                    i += 8
                }
                tx.mark(BIT_MARK)
                tx.space(MIN_GAP)
            }
            tx.space(DEFAULT_MESSAGE_GAP)
        }

        /** IRac::coolix() with iFeel, turbo, light, clean and sleep off, horizontal swing off. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = CoolixAc()
            ac.setPower(i.power)
            if (!i.power) {
                ac.send(tx)
                return ac.hex()
            }
            ac.setTemp(i.degrees)
            ac.setMode(convertMode(i.mode))
            ac.setFan(convertFan(i.fan))
            ac.clearSensorTemp()
            ac.setZoneFollow(false)
            ac.send(tx)
            if (i.swingv != StdSwingV.OFF) {
                ac.setSwing()
                ac.send(tx)
            }
            return ac.hex()
        }
    }
}
