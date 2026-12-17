// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the TECHNIBEL_AC, TROTEC, TROTEC_3550, DELONGHI_AC, ECOCLIM and RHOSS A/C
// protocols from IRremoteESP8266 v2.9.0 (src/ir_Technibel.*, src/ir_Trotec.*, src/ir_Delonghi.*,
// src/ir_Ecoclim.*, src/ir_Rhoss.*, src/IRac.cpp).
//   Copyright 2020 Quentin Briollant (Technibel)
//   Copyright 2017 stufisher, Copyright 2019 crankyoldgit (Trotec)
//   Copyright 2020 David Conran (Delonghi)
//   Copyright 2021 David Conran (Ecoclim)
//   Copyright 2021 Tom Rosenback (Rhoss)
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what the matching IRac methods use is ported (Celsius, every optional feature
// off, no clock or timers); timings are recorded instead of driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRTechnibelAc. */
internal class TechnibelAc {
    private val s = U64(0x180101140000EAL)
    private var savedTemp = 20
    private var savedTempUnits = false

    // Sum:8 Footer:8@8 TimerHours:5@16 Temp:7@24 Fan:3@32 Sleep@36 Swing@37 UseFah@38 Mode:4@40
    // Power@47 Header:8@48.
    fun setPower(on: Boolean) = s.setBit(47, on)

    fun setTemp(
        degrees: Int,
        fahrenheit: Boolean = false,
    ) {
        savedTempUnits = fahrenheit
        s.setBit(38, fahrenheit)
        val min = if (fahrenheit) TEMP_MIN_F else TEMP_MIN_C
        val max = if (fahrenheit) TEMP_MAX_F else TEMP_MAX_C
        savedTemp = degrees.clamp(min, max)
        s[24, 7] = savedTemp
    }

    fun setFan(speed: Int) {
        if (s[40, 4] == DRY && speed != FAN_LOW) {
            s[32, 3] = FAN_LOW
            return
        }
        s[32, 3] = if (speed == FAN_HIGH || speed == FAN_MEDIUM || speed == FAN_LOW) speed else FAN_LOW
    }

    fun setMode(mode: Int) {
        s[40, 4] = mode
        if (mode != HEAT && mode != FAN && mode != DRY && mode != COOL) s[40, 4] = COOL
        setFan(s[32, 3])
        setTemp(savedTemp, savedTempUnits)
    }

    fun setSwing(on: Boolean) = s.setBit(37, on)

    fun setSleep(on: Boolean) = s.setBit(36, on)

    private fun raw(): Long {
        var sum = 0
        for (offset in 16 until 48 step 8) sum += ((s.raw ushr offset) and 0xFF).toInt()
        s[0, 8] = (sum.inv() + 1) and 0xFF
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
            true,
            0,
            50,
        )

    fun hex(): String = raw().hex16()

    companion object {
        const val TEMP_MIN_C = 16
        const val TEMP_MAX_C = 31
        const val TEMP_MIN_F = 61
        const val TEMP_MAX_F = 88
        const val FAN_LOW = 0b0001
        const val FAN_MEDIUM = 0b0010
        const val FAN_HIGH = 0b0100
        const val COOL = 0b0001
        const val DRY = 0b0010
        const val FAN = 0b0100
        const val HEAT = 0b1000
        private const val HDR_MARK = 8836
        private const val HDR_SPACE = 4380
        private const val BIT_MARK = 523
        private const val ONE_SPACE = 1696
        private const val ZERO_SPACE = 564

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.HEAT -> HEAT
                StdMode.DRY -> DRY
                StdMode.FAN -> FAN
                else -> COOL
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MEDIUM -> FAN_MEDIUM
                StdFan.HIGH, StdFan.MAX -> FAN_HIGH
                else -> FAN_LOW
            }

        /** IRac::technibel() in Celsius with sleep off. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = TechnibelAc()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwing(i.swingv != StdSwingV.OFF)
            ac.setSleep(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRTrotecESP. */
internal class TrotecAc {
    private val raw = ByteArray(9)

    init {
        raw.set(0, 0x12)
        raw.set(1, 0x34)
        setTemp(DEF_TEMP)
        raw.setBits(2, 4, 2, FAN_MED)
        raw.setBits(2, 0, 2, AUTO)
    }

    // Byte 2: Mode:2 Power@3 Fan:2@4. Byte 3: Temp:4 Sleep@7. Byte 8: Sum.
    fun setPower(on: Boolean) = raw.setBit(2, 3, on)

    fun setSpeed(fan: Int) = raw.setBits(2, 4, 2, minOf(fan, FAN_HIGH))

    fun setMode(mode: Int) = raw.setBits(2, 0, 2, if (mode > FAN) AUTO else mode)

    fun setTemp(celsius: Int) = raw.setBits(3, 0, 4, celsius.clamp(MIN_TEMP, MAX_TEMP) - MIN_TEMP)

    fun setSleep(on: Boolean) = raw.setBit(3, 7, on)

    private fun fixedRaw(): ByteArray {
        raw.set(8, raw.sumBytes(2, 6))
        return raw
    }

    /** IRsend::sendTrotec() with no repeat. */
    fun send(tx: IrSend) {
        tx.enableIROut(36)
        tx.sendGeneric(
            HDR_MARK,
            HDR_SPACE,
            BIT_MARK,
            ONE_SPACE,
            BIT_MARK,
            ZERO_SPACE,
            BIT_MARK,
            GAP,
            fixedRaw(),
            9,
            36,
            false,
            0,
            50,
        )
        tx.mark(BIT_MARK)
        tx.space(GAP_END)
    }

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val AUTO = 0
        const val COOL = 1
        const val DRY = 2
        const val FAN = 3
        const val FAN_LOW = 1
        const val FAN_MED = 2
        const val FAN_HIGH = 3
        const val MIN_TEMP = 18
        const val DEF_TEMP = 25
        const val MAX_TEMP = 32
        private const val HDR_MARK = 5952
        private const val HDR_SPACE = 7364
        private const val BIT_MARK = 592
        private const val ONE_SPACE = 1560
        private const val ZERO_SPACE = 592
        private const val GAP = 6184
        private const val GAP_END = 1500

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.COOL -> COOL
                StdMode.DRY -> DRY
                StdMode.FAN -> FAN
                else -> AUTO
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN, StdFan.LOW -> FAN_LOW
                StdFan.HIGH, StdFan.MAX -> FAN_HIGH
                else -> FAN_MED
            }

        /** IRac::trotec() with sleep off. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = TrotecAc()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setSpeed(convertFan(i.fan))
            ac.setSleep(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRTrotec3550. */
internal class Trotec3550 {
    private val raw = bytesOf(0x55, 0x60, 0x00, 0x0D, 0x00, 0x00, 0x10, 0x88, 0x5A)

    // Byte 1: SwingV@0 Power@1 TempC:4@4. Byte 3: TempF:5. Byte 6: Mode:2 Fan:2@4.
    // Byte 7: Celsius@7. Byte 8: Sum.
    fun setPower(on: Boolean) = raw.setBit(1, 1, on)

    fun setFan(fan: Int) = raw.setBits(6, 4, 2, minOf(fan, TrotecAc.FAN_HIGH))

    fun setMode(mode: Int) = raw.setBits(6, 0, 2, if (mode > TrotecAc.FAN) TrotecAc.AUTO else mode)

    /** setTemp() in Celsius. */
    fun setTemp(degrees: Int) {
        raw.setBit(7, 7, true)
        val temp = degrees.clamp(MIN_TEMP_C, MAX_TEMP_C)
        raw.setBits(1, 4, 4, temp - MIN_TEMP_C)
        raw.setBits(3, 0, 5, (celsiusToFahrenheit(temp.toFloat()) - MIN_TEMP_F).toInt())
    }

    fun setSwingV(on: Boolean) = raw.setBit(1, 0, on)

    private fun fixedRaw(): ByteArray {
        raw.set(8, raw.sumBytes(0, 8))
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
            38,
            true,
            0,
            50,
        )

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val MIN_TEMP_C = 16
        const val MAX_TEMP_C = 30
        const val MIN_TEMP_F = 59
        private const val HDR_MARK = 12000
        private const val HDR_SPACE = 5130
        private const val BIT_MARK = 550
        private const val ONE_SPACE = 1950
        private const val ZERO_SPACE = 500

        /** IRac::trotec3550() in Celsius. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = Trotec3550()
            ac.setPower(i.power)
            ac.setMode(TrotecAc.convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(TrotecAc.convertFan(i.fan))
            ac.setSwingV(i.swingv != StdSwingV.OFF)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRDelonghiAc. */
internal class DelonghiAc {
    private val s = U64(0x5400000000000153L)
    private var savedTemp = 23
    private var savedTempUnits = false

    // Byte 1: Temp:5 Fan:2@5 Fahrenheit@7. Byte 2: Power@0 Mode:3@1 Boost@4 Sleep@5. Byte 7: Sum.
    fun setPower(on: Boolean) = s.setBit(16, on)

    fun setTemp(
        degrees: Int,
        fahrenheit: Boolean = false,
        force: Boolean = false,
    ) {
        val temp: Int
        if (force) {
            temp = degrees
        } else {
            s.setBit(15, fahrenheit)
            val min = if (fahrenheit) TEMP_MIN_F else TEMP_MIN_C
            val max = if (fahrenheit) TEMP_MAX_F else TEMP_MAX_C
            val clamped = degrees.clamp(min, max)
            savedTemp = clamped
            savedTempUnits = fahrenheit
            temp = clamped - min + 1
        }
        s[8, 5] = temp
    }

    fun setFan(speed: Int) {
        when (s[17, 3]) {
            FAN -> {
                if (speed == FAN_AUTO) {
                    if (s[13, 2] == FAN_AUTO) s[13, 2] = FAN_HIGH
                    return
                }
            }

            AUTO, DRY -> {
                if (speed != FAN_AUTO) {
                    s[13, 2] = FAN_AUTO
                    return
                }
            }
        }
        s[13, 2] = if (speed > FAN_LOW) FAN_AUTO else speed
    }

    fun setMode(mode: Int) {
        s[17, 3] = mode
        when (mode) {
            AUTO, DRY -> {
                setTemp(TEMP_AUTO_DRY_MODE, s.bit(15), true)
            }

            FAN -> {
                setTemp(TEMP_FAN_MODE, s.bit(15), true)
            }

            COOL -> {
                setTemp(savedTemp, savedTempUnits)
            }

            else -> {
                s[17, 3] = AUTO
                setTemp(TEMP_AUTO_DRY_MODE, s.bit(15), true)
            }
        }
        setFan(s[13, 2])
    }

    fun setBoost(on: Boolean) = s.setBit(20, on)

    fun setSleep(on: Boolean) = s.setBit(21, on)

    private fun raw(): Long {
        var sum = 0
        for (offset in 0 until 56 step 8) sum += ((s.raw ushr offset) and 0xFF).toInt()
        s[56, 8] = sum and 0xFF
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
            64,
            38_000,
            false,
            0,
            50,
        )

    fun hex(): String = raw().hex16()

    companion object {
        const val TEMP_MIN_C = 18
        const val TEMP_MAX_C = 32
        const val TEMP_MIN_F = 64
        const val TEMP_MAX_F = 90
        const val TEMP_AUTO_DRY_MODE = 0
        const val TEMP_FAN_MODE = 0b00110
        const val FAN_AUTO = 0b00
        const val FAN_HIGH = 0b01
        const val FAN_MEDIUM = 0b10
        const val FAN_LOW = 0b11
        const val COOL = 0b000
        const val DRY = 0b001
        const val FAN = 0b010
        const val AUTO = 0b100
        private const val HDR_MARK = 8984
        private const val BIT_MARK = 572
        private const val HDR_SPACE = 4200
        private const val ONE_SPACE = 1558
        private const val ZERO_SPACE = 510

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.COOL -> COOL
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

        /** IRac::delonghiac() in Celsius with boost and sleep off. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = DelonghiAc()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setBoost(false)
            ac.setSleep(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IREcoclimAc. */
internal class EcoclimAc {
    private val s = U64(0x11063000FFFF02L)

    // Fan:2@36 Power@38 Temp:5@40 Mode:3@45 SensorTemp:5@48.
    fun setTemp(celsius: Int) {
        s[40, 5] = celsius.clamp(TEMP_MIN, TEMP_MAX) - TEMP_MIN
    }

    fun setSensorTemp(celsius: Int) {
        s[48, 5] = celsius.clamp(TEMP_MIN, TEMP_MAX) - TEMP_MIN
    }

    fun setPower(on: Boolean) = s.setBit(38, on)

    fun setFan(speed: Int) {
        s[36, 2] = minOf(speed, FAN_AUTO)
    }

    fun setMode(mode: Int) {
        s[45, 3] = if (mode in AUTO..HEAT || mode == SLEEP) mode else AUTO
    }

    /** IRsend::sendEcoclim() with no repeat: the message three times, then a footer. */
    fun send(tx: IrSend) {
        tx.enableIROut(38, 50)
        repeat(3) {
            tx.sendGeneric(
                HDR_MARK,
                HDR_SPACE,
                BIT_MARK,
                ONE_SPACE,
                BIT_MARK,
                ZERO_SPACE,
                0,
                0,
                s.raw,
                56,
                38,
                true,
                0,
                50,
            )
        }
        tx.mark(FOOTER_MARK)
        tx.space(100_000)
    }

    fun hex(): String = s.raw.hex16()

    companion object {
        const val AUTO = 0b000
        const val COOL = 0b001
        const val DRY = 0b010
        const val FAN = 0b100
        const val HEAT = 0b101
        const val SLEEP = 0b111
        const val FAN_MIN = 0b00
        const val FAN_MED = 0b01
        const val FAN_MAX = 0b10
        const val FAN_AUTO = 0b11
        const val TEMP_MIN = 5
        const val TEMP_MAX = TEMP_MIN + 31
        private const val HDR_MARK = 5730
        private const val HDR_SPACE = 1935
        private const val BIT_MARK = 440
        private const val ONE_SPACE = 1739
        private const val ZERO_SPACE = 637
        private const val FOOTER_MARK = 7820

        /** `kCoolixFanAuto`, which IREcoclimAc::convertFan() returns for auto. */
        private const val COOLIX_FAN_AUTO = 0b101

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
                else -> COOLIX_FAN_AUTO
            }

        /** IRac::ecoclim() without sleep, room sensor or clock: the sensor reports the set temperature. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = EcoclimAc()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSensorTemp(i.degrees)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRRhossAc. */
internal class RhossAc {
    private val raw = ByteArray(12)

    init {
        raw.set(0, 0xAA)
        raw.set(2, 0x60)
        raw.set(6, 0x54)
        raw.setBits(5, 6, 2, 0) // Power = false
        raw.setBits(4, 0, 2, FAN_AUTO)
        raw.setBits(4, 4, 4, MODE_COOL)
        raw.setBit(5, 0, false)
        raw.setBits(1, 0, 4, DEFAULT_TEMP - TEMP_MIN)
    }

    // Byte 1: Temp:4. Byte 4: Fan:2 Mode:4@4. Byte 5: Swing@0 Power:2@6. Byte 11: Sum.
    fun setPower(on: Boolean) = raw.setBits(5, 6, 2, if (on) POWER_ON else POWER_OFF)

    fun setTemp(degrees: Int) = raw.setBits(1, 0, 4, degrees.clamp(TEMP_MIN, TEMP_MAX) - TEMP_MIN)

    fun setFan(speed: Int) = raw.setBits(4, 0, 2, if (speed in FAN_AUTO..FAN_MAX) speed else FAN_AUTO)

    fun setSwing(on: Boolean) = raw.setBit(5, 0, on)

    fun setMode(mode: Int) = raw.setBits(4, 4, 4, if (mode in MODE_HEAT..MODE_AUTO) mode else MODE_COOL)

    private fun fixedRaw(): ByteArray {
        raw.set(11, raw.sumBytes(0, 11))
        return raw
    }

    /** IRsend::sendRhoss() with no repeat. */
    fun send(tx: IrSend) {
        tx.sendGeneric(
            HDR_MARK,
            HDR_SPACE,
            BIT_MARK,
            ONE_SPACE,
            BIT_MARK,
            ZERO_SPACE,
            BIT_MARK,
            ZERO_SPACE,
            fixedRaw(),
            12,
            38,
            false,
            0,
            50,
        )
        tx.mark(BIT_MARK)
        tx.space(100_000)
    }

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val FAN_AUTO = 0b00
        const val FAN_MIN = 0b01
        const val FAN_MED = 0b10
        const val FAN_MAX = 0b11
        const val MODE_HEAT = 0b0001
        const val MODE_COOL = 0b0010
        const val MODE_DRY = 0b0011
        const val MODE_FAN = 0b0100
        const val MODE_AUTO = 0b0101
        const val TEMP_MIN = 16
        const val TEMP_MAX = 30
        const val POWER_ON = 0b10
        const val POWER_OFF = 0b01
        const val DEFAULT_TEMP = 21
        private const val HDR_MARK = 3042
        private const val HDR_SPACE = 4248
        private const val BIT_MARK = 648
        private const val ONE_SPACE = 1545
        private const val ZERO_SPACE = 457

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.COOL -> MODE_COOL
                StdMode.HEAT -> MODE_HEAT
                StdMode.DRY -> MODE_DRY
                StdMode.FAN -> MODE_FAN
                StdMode.AUTO -> MODE_AUTO
                else -> MODE_COOL
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN, StdFan.LOW -> FAN_MIN
                StdFan.MEDIUM -> FAN_MED
                StdFan.HIGH, StdFan.MAX -> FAN_MAX
                else -> FAN_AUTO
            }

        /** IRac::rhoss(). */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = RhossAc()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setSwing(i.swingv != StdSwingV.OFF)
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.send(tx)
            return ac.hex()
        }
    }
}
