// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the AIRTON, AIRWELL, AMCOR and TRUMA A/C protocols from IRremoteESP8266 v2.9.0
// (src/ir_Airton.*, src/ir_Airwell.*, src/ir_Amcor.*, src/ir_Truma.*, src/IRac.cpp).
//   Copyright 2021 David Conran (crankyoldgit) (Airton, Truma)
//   Copyright 2020 David Conran (Airwell)
//   Copyright 2019 David Conran (Amcor)
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what the matching IRac methods use is ported (every optional feature off,
// Airton display light on); timings are recorded instead of driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRAirtonAc. */
internal class AirtonAc {
    private val s = U64(0x11D3L)

    // Byte 2: Mode:3 Power@3 Fan:3@4 Turbo@7. Byte 3: Temp:4. Byte 4: SwingV@0. Byte 5: Econo@0
    // Sleep@1 NotAutoOn@2 HeatOn@4 Health@6 Light@7. Byte 6: Sum.
    private val mode get() = s[16, 3]

    private val power get() = s.bit(19)

    fun setPower(on: Boolean) {
        s.setBit(19, on)
        setMode(mode)
    }

    fun setMode(newMode: Int) {
        if (newMode != mode) setSleep(false)
        s[16, 3] = if (newMode > HEAT) AUTO else newMode
        when (mode) {
            AUTO -> {
                setTemp(25)
                s.setBit(42, !power)
            }

            HEAT -> {
                s.setBit(44, power)
                s.setBit(42, true)
            }

            else -> {
                s.setBit(42, true)
            }
        }
        setEcono(s.bit(40))
    }

    fun setTemp(degrees: Int) {
        var temp = degrees.clamp(MIN_TEMP, MAX_TEMP)
        if (mode == AUTO) temp = MAX_TEMP
        s[24, 4] = temp - MIN_TEMP
    }

    fun setFan(speed: Int) {
        s[20, 3] = if (speed > FAN_MAX) FAN_AUTO else speed
    }

    fun setSwingV(on: Boolean) = s.setBit(32, on)

    fun setLight(on: Boolean) = s.setBit(47, on)

    fun setEcono(on: Boolean) = s.setBit(40, on && mode == COOL)

    fun setTurbo(on: Boolean) {
        s.setBit(23, on)
        if (on) setFan(FAN_MAX)
    }

    fun setSleep(on: Boolean) = s.setBit(41, if (mode == AUTO || mode == FAN) false else on)

    fun setHealth(on: Boolean) = s.setBit(46, on)

    private fun raw(): Long {
        var sum = 0
        for (i in 0 until 6) sum += ((s.raw ushr (8 * i)) and 0xFF).toInt()
        s[48, 8] = ((0x7F - (sum and 0xFF)) and 0xFF) xor 0x2C
        return s.raw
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
            raw(),
            56,
            38_000,
            false,
            0,
            50,
        )

    fun hex(): String = raw().hex16()

    companion object {
        const val AUTO = 0b000
        const val COOL = 0b001
        const val DRY = 0b010
        const val FAN = 0b011
        const val HEAT = 0b100
        const val FAN_AUTO = 0b000
        const val FAN_MIN = 0b001
        const val FAN_LOW = 0b010
        const val FAN_MED = 0b011
        const val FAN_HIGH = 0b100
        const val FAN_MAX = 0b101
        const val MIN_TEMP = 16
        const val MAX_TEMP = 31
        private const val HDR_MARK = 6630
        private const val BIT_MARK = 400
        private const val HDR_SPACE = 3350
        private const val ONE_SPACE = 1260
        private const val ZERO_SPACE = 430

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

        /** IRac::airton() with turbo, econo, health and sleep off, light on. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = AirtonAc()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingV(i.swingv != StdSwingV.OFF)
            ac.setLight(true)
            ac.setHealth(false)
            ac.setTurbo(false)
            ac.setEcono(false)
            ac.setSleep(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRAirwellAc. */
internal class AirwellAc {
    private val s = U64(0x140500002L)

    // Temp:4@19 Fan:2@28 Mode:3@30 PowerToggle@33.
    fun setPowerToggle(on: Boolean) = s.setBit(33, on)

    fun setMode(mode: Int) {
        s[30, 3] = if (mode in COOL..FAN) mode else AUTO
        setFan(s[28, 2])
    }

    fun setFan(speed: Int) {
        s[28, 2] = if (s[30, 3] == DRY) FAN_LOW else minOf(speed, FAN_AUTO)
    }

    fun setTemp(degrees: Int) {
        s[19, 4] = degrees.clamp(MIN_TEMP, MAX_TEMP) - MIN_TEMP + 1
    }

    /** IRsend::sendAirwell() with the default two repeats. */
    fun send(tx: IrSend) {
        tx.sendManchester(HDR_MARK, HDR_MARK, HALF_CLOCK, 0, 0, s.raw, BITS, 38_000, true, 2, 50, false)
        tx.mark(HDR_MARK + HALF_CLOCK)
        tx.space(100_000)
    }

    fun hex(): String = s.raw.hex16()

    companion object {
        const val MIN_TEMP = 16
        const val MAX_TEMP = 30
        const val FAN_LOW = 0
        const val FAN_MEDIUM = 1
        const val FAN_HIGH = 2
        const val FAN_AUTO = 3
        const val COOL = 1
        const val HEAT = 2
        const val AUTO = 3
        const val DRY = 4
        const val FAN = 5
        private const val BITS = 34
        private const val HALF_CLOCK = 950
        private const val HDR_MARK = 3 * HALF_CLOCK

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
                StdFan.MEDIUM -> FAN_MEDIUM
                StdFan.HIGH, StdFan.MAX -> FAN_HIGH
                else -> FAN_AUTO
            }

        /** IRac::airwell(). [StdIn.power] is the power toggle. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = AirwellAc()
            ac.setPowerToggle(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRAmcorAc. */
internal class AmcorAc {
    private val raw = ByteArray(8)

    init {
        raw.set(0, 0x01)
        raw.setBits(1, 4, 3, FAN_AUTO)
        raw.setBits(1, 0, 3, AUTO)
        raw.setBits(2, 1, 6, 25)
    }

    // Byte 1: Mode:3 Fan:3@4. Byte 2: Temp:6@1. Byte 5: Power:4@4. Byte 6: Max:2 Vent:2@6.
    fun setPower(on: Boolean) = raw.setBits(5, 4, 4, if (on) POWER_ON else POWER_OFF)

    fun setTemp(degrees: Int) = raw.setBits(2, 1, 6, degrees.clamp(MIN_TEMP, MAX_TEMP))

    fun setFan(speed: Int) = raw.setBits(1, 4, 3, if (speed in FAN_MIN..FAN_AUTO) speed else FAN_AUTO)

    fun setMode(mode: Int) {
        if (mode in COOL..AUTO) {
            raw.setBits(6, 6, 2, if (mode == FAN) VENT_ON else 0)
            raw.setBits(1, 0, 3, mode)
        } else {
            raw.setBits(6, 6, 2, 0)
            raw.setBits(1, 0, 3, AUTO)
        }
    }

    private fun fixedRaw(): ByteArray {
        raw.set(7, raw.sumNibbles(0, 7))
        return raw
    }

    /** IRsend::sendAmcor() with the default single repeat. */
    fun send(tx: IrSend) =
        tx.sendGeneric(
            HDR_MARK,
            HDR_SPACE,
            ONE_MARK,
            ONE_SPACE,
            ZERO_MARK,
            ZERO_SPACE,
            FOOTER_MARK,
            GAP,
            fixedRaw(),
            8,
            38,
            false,
            1,
            50,
        )

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val FAN_MIN = 0b001
        const val FAN_MED = 0b010
        const val FAN_MAX = 0b011
        const val FAN_AUTO = 0b100
        const val COOL = 0b001
        const val HEAT = 0b010
        const val FAN = 0b011
        const val DRY = 0b100
        const val AUTO = 0b101
        const val MIN_TEMP = 12
        const val MAX_TEMP = 32
        const val POWER_ON = 0b0011
        const val POWER_OFF = 0b1100
        const val VENT_ON = 0b11
        private const val HDR_MARK = 8200
        private const val HDR_SPACE = 4200
        private const val ONE_MARK = 1500
        private const val ZERO_MARK = 600
        private const val ONE_SPACE = ZERO_MARK
        private const val ZERO_SPACE = ONE_MARK
        private const val FOOTER_MARK = 1900
        private const val GAP = 34300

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

        /** IRac::amcor(). */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = AmcorAc()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRTrumaAc. */
internal class TrumaAc {
    private val s = U64(DEFAULT_STATE)
    private var lastFan = s[11, 3]
    private var lastMode = s[8, 2]

    // Byte 1: Mode:2 PowerOff@2 Fan:3@3. Byte 2: Temp:5. Byte 6: Sum.
    private val fan get() = s[11, 3]

    fun setPower(on: Boolean) {
        s.setBit(10, !on)
        s[8, 2] = if (on) lastMode else FAN
    }

    fun setFan(speed: Int) {
        when (speed) {
            FAN_HIGH, FAN_MED, FAN_LOW -> {
                lastFan = speed
                s[11, 3] = speed
            }

            FAN_QUIET -> {
                if (s[8, 2] == COOL) s[11, 3] = FAN_QUIET
            }

            else -> {
                setFan(FAN_HIGH)
            }
        }
    }

    fun setMode(mode: Int) {
        when (mode) {
            AUTO, FAN -> {
                if (fan == FAN_QUIET) setFan(FAN_HIGH)
                s[8, 2] = if (s.bit(10)) FAN else mode
                lastMode = mode
            }

            COOL -> {
                s[8, 2] = if (s.bit(10)) FAN else mode
                lastMode = mode
            }

            else -> {
                setMode(AUTO)
            }
        }
    }

    fun setTemp(celsius: Int) {
        s[16, 5] = celsius.clamp(MIN_TEMP, MAX_TEMP) - TEMP_OFFSET
    }

    fun setQuiet(on: Boolean) {
        if (on && s[8, 2] == COOL) setFan(FAN_QUIET) else setFan(lastFan)
    }

    private fun raw(): Long {
        var sum = CHECKSUM_INIT
        var data = s.raw
        for (i in 0 until 6) {
            sum += (data and 0xFF).toInt()
            data = data ushr 8
        }
        s[48, 8] = sum and 0xFF
        return s.raw
    }

    /** IRsend::sendTruma() with no repeat. */
    fun send(tx: IrSend) {
        tx.enableIROut(38_000)
        tx.mark(LDR_MARK)
        tx.space(LDR_SPACE)
        tx.sendGeneric(
            HDR_MARK,
            SPACE,
            ONE_MARK,
            SPACE,
            ZERO_MARK,
            SPACE,
            ONE_MARK,
            100_000,
            raw(),
            56,
            38,
            false,
            0,
            50,
        )
    }

    fun hex(): String = raw().hex16()

    companion object {
        const val DEFAULT_STATE = 0x50FFFFFFE6E781L
        const val CHECKSUM_INIT = 5
        const val AUTO = 0
        const val COOL = 2
        const val FAN = 3
        const val FAN_QUIET = 3
        const val FAN_HIGH = 4
        const val FAN_MED = 5
        const val FAN_LOW = 6
        const val TEMP_OFFSET = 10
        const val MIN_TEMP = 16
        const val MAX_TEMP = 31
        private const val LDR_MARK = 20200
        private const val LDR_SPACE = 1000
        private const val HDR_MARK = 1800
        private const val SPACE = 630
        private const val ONE_MARK = 600
        private const val ZERO_MARK = 1200

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.COOL -> COOL
                StdMode.FAN -> FAN
                else -> AUTO
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN -> FAN_QUIET
                StdFan.LOW -> FAN_LOW
                StdFan.MEDIUM -> FAN_MED
                else -> FAN_HIGH
            }

        /** IRac::truma() with quiet off. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = TrumaAc()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setQuiet(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}
