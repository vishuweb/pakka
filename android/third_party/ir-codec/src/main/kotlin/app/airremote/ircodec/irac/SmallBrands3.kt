// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the KELON, CORONA_AC, SANYO_AC and SANYO_AC88 A/C protocols from
// IRremoteESP8266 v2.9.0 (src/ir_Kelon.*, src/ir_Corona.*, src/ir_Sanyo.*, src/IRac.cpp).
//   Copyright 2021 Davide Depau, Copyright 2022 Leonardo Ascione (leonardfactory),
//   Copyright 2022 David Conran (Kelon)
//   Copyright 2020 Christian Nilsson (Corona)
//   Copyright 2009 Ken Shirriff, Copyright 2016 marcosamarinho,
//   Copyright 2017-2021 David Conran, Copyright 2020-2021 David Conran (Sanyo)
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what the matching IRac methods use is ported (every optional feature off,
// no timers, clock or room sensor); timings are recorded instead of driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRKelonAc. */
internal class KelonAc {
    private val s = U64(0x0683L)
    private var previousMode = 0
    private var previousTemp = MIN_TEMP
    private var previousFan = FAN_AUTO

    // Byte 2: Fan:2 PowerToggle@2 SleepEnabled@3 DehumidifierGrade:3@4 SwingVToggle@7.
    // Byte 3: Mode:3 TimerEnabled@3 Temperature:4@4. Byte 4: SmartModeEnabled@7.
    // Byte 5: SuperCoolEnabled1@4 SuperCoolEnabled2@7.
    private var temperature: Int
        get() = s[28, 4]
        set(value) {
            s[28, 4] = value
        }

    private var modeBits: Int
        get() = s[24, 3]
        set(value) {
            s[24, 3] = value
        }

    fun setTogglePower(toggle: Boolean) = s.setBit(18, toggle)

    fun setTemp(degrees: Int) {
        val temp = degrees.clamp(MIN_TEMP, MAX_TEMP)
        previousTemp = temperature
        temperature = temp - MIN_TEMP
    }

    fun setFan(speed: Int) {
        val fan = minOf(speed, FAN_MAX)
        previousFan = s[16, 2]
        s[16, 2] = ((fan - 4) * -1) % 4
    }

    fun setDryGrade(grade: Int) {
        val dryGrade = grade.clamp(DRY_GRADE_MIN, DRY_GRADE_MAX)
        s[20, 3] = if (dryGrade < 0) 0b100 or (-dryGrade and 0b011) else dryGrade and 0b011
    }

    fun setMode(newMode: Int) {
        if (modeBits == MODE_SMART || modeBits == MODE_FAN || modeBits == MODE_DRY) temperature = previousTemp
        if (s.bit(44)) {
            s.setBit(44, false)
            s.setBit(47, false)
            temperature = previousTemp
            s[16, 2] = previousFan
        }
        previousMode = modeBits
        when (newMode) {
            MODE_SMART -> {
                setTemp(26)
                s.setBit(39, true)
                modeBits = newMode
            }

            MODE_DRY, MODE_FAN -> {
                setTemp(25)
                modeBits = newMode
                s.setBit(39, false)
            }

            MODE_COOL, MODE_HEAT -> {
                modeBits = newMode
                s.setBit(39, false)
            }

            else -> {
                s.setBit(39, false)
            }
        }
    }

    fun setToggleSwingVertical(toggle: Boolean) = s.setBit(23, toggle)

    fun setSleep(on: Boolean) = s.setBit(19, on)

    /** setSupercool(false). */
    fun setSupercool(on: Boolean) {
        check(!on)
        setMode(previousMode)
        s.setBit(44, false)
        s.setBit(47, false)
    }

    /** IRKelonAc::send(): the toggles are cleared once sent. */
    fun send(tx: IrSend) {
        tx.sendGeneric(
            HDR_MARK,
            HDR_SPACE,
            BIT_MARK,
            ONE_SPACE,
            BIT_MARK,
            ZERO_SPACE,
            BIT_MARK,
            GAP,
            s.raw,
            48,
            38_000,
            false,
            0,
            50,
        )
        s.setBit(18, false)
        s.setBit(23, false)
    }

    fun hex(): String = s.raw.hex16()

    companion object {
        const val MODE_HEAT = 0
        const val MODE_SMART = 1
        const val MODE_COOL = 2
        const val MODE_DRY = 3
        const val MODE_FAN = 4
        const val FAN_AUTO = 0
        const val FAN_MIN = 1
        const val FAN_MEDIUM = 2
        const val FAN_MAX = 3
        const val DRY_GRADE_MIN = -2
        const val DRY_GRADE_MAX = 2
        const val MIN_TEMP = 18
        const val MAX_TEMP = 32
        private const val HDR_MARK = 9000
        private const val HDR_SPACE = 4600
        private const val BIT_MARK = 560
        private const val ONE_SPACE = 1680
        private const val ZERO_SPACE = 600
        private const val GAP = 200_000

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.COOL -> MODE_COOL
                StdMode.HEAT -> MODE_HEAT
                StdMode.DRY -> MODE_DRY
                StdMode.FAN -> MODE_FAN
                else -> MODE_SMART
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN, StdFan.LOW -> FAN_MIN
                StdFan.MEDIUM -> FAN_MEDIUM
                StdFan.HIGH, StdFan.MAX -> FAN_MAX
                else -> FAN_AUTO
            }

        /**
         * IRac::kelon() with no dry grade, super cool or sleep. [StdIn.power] is the power toggle
         * and a swing other than off is the swing toggle, as IRac::handleToggles() leaves them.
         */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String = irac(i, tx, upstream = true)

        /**
         * IRac::kelon() calls setSupercool(false), which restores the mode IRKelonAc remembered
         * before (heat, initially), so upstream every message asks for heat. With [upstream]
         * false that call is skipped, which is what the app sends; the vector tests use the
         * upstream sequence.
         */
        fun irac(
            i: StdIn,
            tx: IrSend,
            upstream: Boolean,
        ): String {
            val ac = KelonAc()
            ac.setMode(convertMode(i.mode))
            ac.setFan(convertFan(i.fan))
            ac.setTemp(i.degrees)
            ac.setSleep(false)
            if (upstream) ac.setSupercool(false)
            ac.setDryGrade(0)
            ac.setTogglePower(i.power)
            ac.setToggleSwingVertical(i.swingv != StdSwingV.OFF)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRCoronaAc. */
internal class CoronaAc {
    private val raw = ByteArray(21)

    init {
        raw.set(SECTION_DATA0, DATA0_BASE)
        raw.set(SECTION_DATA1, 0x00)
        setPowerButton(true)
        setTemp(MIN_TEMP)
        setMode(MODE_COOL)
        setFan(FAN_AUTO)
        setTimer(ON_TIMER_SECTION)
        setTimer(OFF_TIMER_SECTION)
    }

    // Settings section, byte 3: Fan:2 Econo@3 SwingVToggle@6. Byte 5: Temp:4 Power@4
    // PowerButton@5 Mode:2@6. Each 7-byte section: 0x28 0x61 label data0 ~data0 data1 ~data1.
    private fun setPowerButton(on: Boolean) = raw.setBit(5, 5, on)

    /** _setTimer() with the timer off: both timer sections hold 0xFFFF. */
    private fun setTimer(section: Int) {
        raw.set(section * 7 + 5, TIMER_OFF ushr 8)
        raw.set(section * 7 + 3, TIMER_OFF and 0xFF)
    }

    fun setPower(on: Boolean) {
        raw.setBit(5, 4, on)
        setTimer(if (on) ON_TIMER_SECTION else OFF_TIMER_SECTION)
    }

    fun setTemp(temp: Int) = raw.setBits(5, 0, 4, temp.clamp(MIN_TEMP, MAX_TEMP) - MIN_TEMP + 1)

    fun setMode(mode: Int) = raw.setBits(5, 6, 2, if (mode in MODE_HEAT..MODE_FAN) mode else MODE_COOL)

    fun setFan(speed: Int) = raw.setBits(3, 0, 2, if (speed > FAN_HIGH) FAN_AUTO else speed)

    fun setEcono(on: Boolean) = raw.setBit(3, 3, on)

    fun setSwingVToggle(on: Boolean) = raw.setBit(3, 6, on)

    private fun fixedRaw(): ByteArray {
        for (i in 0 until 3) {
            val base = i * 7
            raw.set(base, HEADER0)
            raw.set(base + 1, HEADER1)
            raw.set(base + 2, (LABEL_BASE and 0x0F) or ((0b11 shl i) shl 4) and 0xFF)
            raw.set(base + 4, raw.u8(base + 3).inv())
            raw.set(base + 6, raw.u8(base + 5).inv())
        }
        return raw
    }

    private fun sendRaw(tx: IrSend) {
        val data = fixedRaw()
        for (section in 0 until 3) {
            tx.sendGeneric(
                HDR_MARK,
                HDR_SPACE,
                BIT_MARK,
                ONE_SPACE,
                BIT_MARK,
                ZERO_SPACE,
                BIT_MARK,
                SPACE_GAP,
                data,
                7,
                38_000,
                false,
                0,
                50,
                section * 7,
            )
        }
    }

    /** IRCoronaAc::send() with no timers: first without the power button, then with it. */
    fun send(tx: IrSend) {
        setPowerButton(false)
        sendRaw(tx)
        setPowerButton(true)
        sendRaw(tx)
    }

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val HEADER0 = 0x28
        const val HEADER1 = 0x61
        const val LABEL_BASE = 0x0D
        const val DATA0_BASE = 0x10
        const val FAN_AUTO = 0b00
        const val FAN_LOW = 0b01
        const val FAN_MEDIUM = 0b10
        const val FAN_HIGH = 0b11
        const val MIN_TEMP = 17
        const val MAX_TEMP = 30
        const val MODE_HEAT = 0b00
        const val MODE_DRY = 0b01
        const val MODE_COOL = 0b10
        const val MODE_FAN = 0b11
        private const val ON_TIMER_SECTION = 1
        private const val OFF_TIMER_SECTION = 2
        private const val TIMER_OFF = 0xFFFF
        private const val SECTION_DATA0 = 3
        private const val SECTION_DATA1 = 5
        private const val HDR_MARK = 3500
        private const val HDR_SPACE = 1680
        private const val BIT_MARK = 450
        private const val ONE_SPACE = 1270
        private const val ZERO_SPACE = 420
        private const val SPACE_GAP = 10800

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.FAN -> MODE_FAN
                StdMode.DRY -> MODE_DRY
                StdMode.HEAT -> MODE_HEAT
                else -> MODE_COOL
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN, StdFan.LOW -> FAN_LOW
                StdFan.MEDIUM -> FAN_MEDIUM
                StdFan.HIGH, StdFan.MAX -> FAN_HIGH
                else -> FAN_AUTO
            }

        /** IRac::corona() with econo off. A swing other than off is the swing toggle. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = CoronaAc()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingVToggle(i.swingv != StdSwingV.OFF)
            ac.setEcono(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRSanyoAc (72-bit). */
internal class SanyoAc {
    private val raw = bytesOf(0x6A, 0x6D, 0x51, 0x00, 0x10, 0x45, 0x00, 0x00, 0x33)

    // Byte 1: Temp:5. Byte 2: SensorTemp:5 Sensor@5 Beep@6. Byte 4: Fan:2 Mode:3@4.
    // Byte 5: SwingV:3 Power:2@6. Byte 6: Sleep@3. Byte 8: Sum.
    fun setPower(on: Boolean) = raw.setBits(5, 6, 2, if (on) POWER_ON else POWER_OFF)

    fun setMode(mode: Int) = raw.setBits(4, 4, 3, if (mode in HEAT..AUTO) mode else AUTO)

    fun setTemp(degrees: Int) = raw.setBits(1, 0, 5, degrees.clamp(TEMP_MIN, TEMP_MAX) - TEMP_DELTA)

    fun setSensorTemp(degrees: Int) = raw.setBits(2, 0, 5, degrees.clamp(TEMP_MIN, TEMP_MAX) - TEMP_DELTA)

    fun setSensor(location: Boolean) = raw.setBit(2, 5, location)

    fun setFan(speed: Int) = raw.setBits(4, 0, 2, speed)

    fun setSwingV(setting: Int) =
        raw.setBits(
            5,
            0,
            3,
            if (setting == SWING_V_AUTO ||
                setting in SWING_V_LOWEST..SWING_V_HIGHEST
            ) {
                setting
            } else {
                SWING_V_AUTO
            },
        )

    fun setBeep(on: Boolean) = raw.setBit(2, 6, on)

    fun setSleep(on: Boolean) = raw.setBit(6, 3, on)

    private fun fixedRaw(): ByteArray {
        raw.set(8, raw.sumNibbles(0, 8))
        return raw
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
            fixedRaw(),
            9,
            38_000,
            false,
            0,
            50,
        )

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val TEMP_MIN = 16
        const val TEMP_MAX = 30
        const val TEMP_DELTA = 4
        const val HEAT = 1
        const val COOL = 2
        const val DRY = 3
        const val AUTO = 4
        const val FAN_AUTO = 0
        const val FAN_HIGH = 1
        const val FAN_LOW = 2
        const val FAN_MEDIUM = 3
        const val POWER_OFF = 0b01
        const val POWER_ON = 0b10
        const val SWING_V_AUTO = 0
        const val SWING_V_LOWEST = 2
        const val SWING_V_LOW = 3
        const val SWING_V_UPPER_MIDDLE = 5
        const val SWING_V_HIGH = 6
        const val SWING_V_HIGHEST = 7
        private const val HDR_MARK = 8500
        private const val HDR_SPACE = 4200
        private const val BIT_MARK = 500
        private const val ONE_SPACE = 1600
        private const val ZERO_SPACE = 550

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.COOL -> COOL
                StdMode.HEAT -> HEAT
                StdMode.DRY -> DRY
                else -> AUTO
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN, StdFan.LOW -> FAN_LOW
                StdFan.MEDIUM -> FAN_MEDIUM
                StdFan.HIGH, StdFan.MAX -> FAN_HIGH
                else -> FAN_AUTO
            }

        fun convertSwingV(position: StdSwingV): Int =
            when (position) {
                StdSwingV.HIGHEST -> SWING_V_HIGHEST
                StdSwingV.HIGH -> SWING_V_HIGH
                StdSwingV.MIDDLE -> SWING_V_UPPER_MIDDLE
                StdSwingV.LOW -> SWING_V_LOW
                StdSwingV.LOWEST -> SWING_V_LOWEST
                else -> SWING_V_AUTO
            }

        /** IRac::sanyo() using the remote's own sensor, with beep and sleep off. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = SanyoAc()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setSensorTemp(i.degrees)
            ac.setSensor(true)
            ac.setFan(convertFan(i.fan))
            ac.setSwingV(convertSwingV(i.swingv))
            ac.setBeep(false)
            ac.setSleep(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRSanyoAc88. */
internal class SanyoAc88 {
    private val raw = bytesOf(0xAA, 0x55, 0xA0, 0x16, 0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x10)

    // Byte 2: Fan:2 Mode:3@4 Power@7. Byte 3: Temp:5 Filter@5 SwingV@6. Byte 10: Turbo@3 Sleep@6.
    fun setPower(on: Boolean) = raw.setBit(2, 7, on)

    fun setMode(mode: Int) = raw.setBits(2, 4, 3, if (mode in AUTO..FAN) mode else AUTO)

    fun setTemp(degrees: Int) = raw.setBits(3, 0, 5, degrees.clamp(TEMP_MIN, TEMP_MAX))

    fun setFan(speed: Int) = raw.setBits(2, 0, 2, speed)

    fun setSwingV(on: Boolean) = raw.setBit(3, 6, on)

    fun setTurbo(on: Boolean) = raw.setBit(10, 3, on)

    fun setFilter(on: Boolean) = raw.setBit(3, 5, on)

    fun setSleep(on: Boolean) = raw.setBit(10, 6, on)

    /** IRsend::sendSanyoAc88() with the default two repeats. */
    fun send(tx: IrSend) {
        tx.sendGeneric(
            HDR_MARK,
            HDR_SPACE,
            BIT_MARK,
            ONE_SPACE,
            BIT_MARK,
            ZERO_SPACE,
            BIT_MARK,
            GAP,
            raw,
            11,
            38_000,
            false,
            2,
            50,
        )
        tx.space(100_000)
    }

    fun hex(): String = raw.hex()

    companion object {
        const val AUTO = 0
        const val COOL = 2
        const val HEAT = 4
        const val FAN = 5
        const val TEMP_MIN = 10
        const val TEMP_MAX = 30
        const val FAN_AUTO = 0
        const val FAN_LOW = 1
        const val FAN_MEDIUM = 2
        const val FAN_HIGH = 3
        private const val HDR_MARK = 5400
        private const val HDR_SPACE = 2000
        private const val BIT_MARK = 500
        private const val ONE_SPACE = 1500
        private const val ZERO_SPACE = 750
        private const val GAP = 3675

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.COOL -> COOL
                StdMode.HEAT -> HEAT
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

        /** IRac::sanyo88() with turbo, filter and sleep off, no clock. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = SanyoAc88()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingV(i.swingv != StdSwingV.OFF)
            ac.setTurbo(false)
            ac.setFilter(false)
            ac.setSleep(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}
