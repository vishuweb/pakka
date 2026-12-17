// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the SAMSUNG_AC A/C protocol from IRremoteESP8266 v2.9.0
// (src/ir_Samsung.h, src/ir_Samsung.cpp, src/IRac.cpp).
//   Copyright 2009 Ken Shirriff
//   Copyright 2017-2021 David Conran
//   Copyright 2018-2021 David Conran
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what IRac::samsung() uses is ported (horizontal swing, quiet, powerful,
// econo, ion, clean, beep and sleep off, display on, extended message forced as IRac does);
// timings are recorded instead of driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRSamsungAc. */
internal class SamsungAc(
    initialPower: Boolean,
) {
    private val raw = ByteArray(EXTENDED_LENGTH)

    init {
        RESET.copyInto(raw)
        setPower(initialPower)
    }

    // Byte 5: Sleep5@4 Quiet@5. Byte 6: Power1:2@4. Byte 9: Swing:3@4. Byte 10: FanSpecial:3@1
    // Display@4 CleanToggle10@7. Byte 11: Ion@0 CleanToggle11@1 Temp:4@4. Byte 12: Fan:3@1
    // Mode:3@4. Byte 13: BeepToggle@2 Power2:2@4. Timers (extended section): bytes 9-12.
    private var fanBits: Int
        get() = raw.bits(12, 1, 3)
        set(value) = raw.setBits(12, 1, 3, value)

    private val mode get() = raw.bits(12, 4, 3)

    fun setPower(on: Boolean) {
        val bits = if (on) 0b11 else 0b00
        raw.setBits(6, 4, 2, bits)
        raw.setBits(13, 4, 2, bits)
    }

    fun setTemp(temp: Int) = raw.setBits(11, 4, 4, temp.clamp(MIN_TEMP, MAX_TEMP) - MIN_TEMP)

    fun setMode(newMode: Int) {
        val m = if (newMode > HEAT) AUTO else newMode
        raw.setBits(12, 4, 3, m)
        if (m == AUTO) {
            fanBits = FAN_AUTO2
        } else if (fanBits == FAN_AUTO2) {
            fanBits = FAN_AUTO
        }
    }

    fun setFan(speed: Int) {
        when (speed) {
            FAN_AUTO, FAN_LOW, FAN_MED, FAN_HIGH, FAN_TURBO -> if (mode == AUTO) return
            FAN_AUTO2 -> if (mode != AUTO) return
            else -> return
        }
        fanBits = speed
    }

    private val swing get() = raw.bits(9, 4, 3)

    private fun getSwing() = swing == SWING_V || swing == SWING_BOTH

    fun setSwing(on: Boolean) {
        val next =
            when (swing) {
                SWING_BOTH, SWING_H -> if (on) SWING_BOTH else SWING_H
                else -> if (on) SWING_V else SWING_OFF
            }
        raw.setBits(9, 4, 3, next)
    }

    fun setSwingH(on: Boolean) {
        val next =
            when (swing) {
                SWING_V, SWING_BOTH -> if (on) SWING_BOTH else SWING_V
                else -> if (on) SWING_H else SWING_OFF
            }
        raw.setBits(9, 4, 3, next)
    }

    private val fanSpecial get() = raw.bits(10, 1, 3)

    private fun getPowerful() = fanSpecial == POWERFUL_ON && fanBits == FAN_TURBO

    private fun getBreeze() = fanSpecial == BREEZE_ON && fanBits == FAN_AUTO && !getSwing()

    private fun getEcono() = fanSpecial == ECONO_ON && fanBits == FAN_AUTO && getSwing()

    fun setQuiet(on: Boolean) {
        raw.setBit(5, 5, on)
        if (on) {
            setFan(FAN_AUTO)
            setPowerful(false)
        }
    }

    fun setPowerful(on: Boolean) {
        val off = if (getBreeze() || getEcono()) fanSpecial else FAN_SPECIAL_OFF
        raw.setBits(10, 1, 3, if (on) POWERFUL_ON else off)
        if (on) {
            setFan(FAN_TURBO)
            setQuiet(false)
        }
    }

    fun setEcono(on: Boolean) {
        val off = if (getBreeze() || getPowerful()) fanSpecial else FAN_SPECIAL_OFF
        raw.setBits(10, 1, 3, if (on) ECONO_ON else off)
        if (on) {
            setFan(FAN_AUTO)
            setSwing(true)
        }
    }

    fun setDisplay(on: Boolean) = raw.setBit(10, 4, on)

    fun setIon(on: Boolean) = raw.setBit(11, 0, on)

    fun setClean(on: Boolean) {
        raw.setBit(10, 7, on)
        raw.setBit(11, 1, on)
    }

    fun setBeep(on: Boolean) = raw.setBit(13, 2, on)

    private fun checksum() {
        for (section in 0 until 3) {
            val base = section * SECTION_LENGTH
            val sum = calcSectionChecksum(raw, base)
            raw.setBits(base + 2, 0, 4, sum ushr 4)
            raw.setBits(base + 1, 4, 4, sum and 0xF)
        }
    }

    /** IRSamsungAc::send() when IRac forces the extended message, with every timer off. */
    fun send(tx: IrSend) {
        raw.copyInto(raw, 2 * SECTION_LENGTH, SECTION_LENGTH, 2 * SECTION_LENGTH)
        EXTENDED_MIDDLE.copyInto(raw, SECTION_LENGTH)
        // _setOnTimer() and _setSleepTimer() with no timer: clear the timer fields.
        raw.setBits(12, 1, 1, 0) // OnTimerEnable
        raw.setBits(12, 4, 1, 0) // OnTimeDay
        raw.setBits(10, 4, 3, 0) // OnTimeMins
        raw.setBits(10, 7, 1, 0) // OnTimeHrs1
        raw.setBits(11, 0, 4, 0) // OnTimeHrs2
        raw.setBits(12, 2, 1, 0) // OffTimerEnable
        raw.setBits(12, 0, 1, 0) // OffTimeDay
        raw.setBits(9, 4, 3, 0) // OffTimeMins
        raw.setBits(9, 7, 1, 0) // OffTimeHrs1
        raw.setBits(10, 0, 4, 0) // OffTimeHrs2
        raw.setBit(5, 4, false) // Sleep5
        raw.setBit(12, 3, false) // Sleep12
        checksum()
        sendSamsungAc(tx, raw, EXTENDED_LENGTH)
        raw.copyInto(raw, SECTION_LENGTH, 2 * SECTION_LENGTH, 3 * SECTION_LENGTH)
    }

    fun hex(): String {
        checksum()
        return raw.hex()
    }

    companion object {
        const val MIN_TEMP = 16
        const val MAX_TEMP = 30
        const val AUTO = 0
        const val COOL = 1
        const val DRY = 2
        const val FAN = 3
        const val HEAT = 4
        const val FAN_AUTO = 0
        const val FAN_LOW = 2
        const val FAN_MED = 4
        const val FAN_HIGH = 5
        const val FAN_AUTO2 = 6
        const val FAN_TURBO = 7
        const val SWING_V = 0b010
        const val SWING_H = 0b011
        const val SWING_BOTH = 0b100
        const val SWING_OFF = 0b111
        const val FAN_SPECIAL_OFF = 0b000
        const val POWERFUL_ON = 0b011
        const val BREEZE_ON = 0b101
        const val ECONO_ON = 0b111
        private const val SECTION_LENGTH = 7
        private const val EXTENDED_LENGTH = 21
        private val RESET = bytesOf(0x02, 0x92, 0x0F, 0x00, 0x00, 0x00, 0xF0, 0x01, 0x02, 0xAE, 0x71, 0x00, 0x15, 0xF0)
        private val EXTENDED_MIDDLE = bytesOf(0x01, 0xD2, 0x0F, 0x00, 0x00, 0x00, 0x00)
        private const val HDR_MARK = 690
        private const val HDR_SPACE = 17844
        private const val SECTION_MARK = 3086
        private const val SECTION_SPACE = 8864
        private const val SECTION_GAP = 2886
        private const val BIT_MARK = 586
        private const val ONE_SPACE = 1432
        private const val ZERO_SPACE = 436

        fun calcSectionChecksum(
            raw: ByteArray,
            base: Int,
        ): Int {
            var sum = 0
            sum += Integer.bitCount(raw.u8(base))
            sum += Integer.bitCount(raw.u8(base + 1) and 0xF)
            sum += Integer.bitCount(raw.u8(base + 2) ushr 4)
            sum += raw.countBits(base + 3, 4)
            return (sum and 0xFF) xor 0xFF
        }

        fun sendSamsungAc(
            tx: IrSend,
            data: ByteArray,
            nbytes: Int,
        ) {
            tx.enableIROut(38)
            tx.mark(HDR_MARK)
            tx.space(HDR_SPACE)
            var offset = 0
            while (offset < nbytes) {
                tx.sendGeneric(
                    SECTION_MARK,
                    SECTION_SPACE,
                    BIT_MARK,
                    ONE_SPACE,
                    BIT_MARK,
                    ZERO_SPACE,
                    BIT_MARK,
                    SECTION_GAP,
                    data,
                    SECTION_LENGTH,
                    38_000,
                    false,
                    0,
                    50,
                    offset,
                )
                offset += SECTION_LENGTH
            }
            tx.space(100_000 - SECTION_GAP)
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
                StdFan.HIGH -> FAN_HIGH
                StdFan.MAX -> FAN_TURBO
                else -> FAN_AUTO
            }

        /** IRac::samsung() with every optional feature off, display on and no sleep timer. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = SamsungAc(i.prevPower)
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwing(i.swingv != StdSwingV.OFF)
            ac.setSwingH(false)
            ac.setQuiet(false)
            ac.setPowerful(false)
            ac.setDisplay(true)
            ac.setEcono(false)
            ac.setIon(false)
            ac.setClean(false)
            ac.setBeep(false)
            ac.setMode(convertMode(i.mode))
            ac.send(tx)
            return ac.hex()
        }
    }
}
