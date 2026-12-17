// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the HITACHI_AC, HITACHI_AC1, HITACHI_AC264, HITACHI_AC296, HITACHI_AC344 and
// HITACHI_AC424 A/C protocols from IRremoteESP8266 v2.9.0
// (src/ir_Hitachi.h, src/ir_Hitachi.cpp, src/IRac.cpp).
//   Copyright 2018-2019 David Conran
//   Copyright 2018-2020 David Conran
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions and class
// inheritance to explicit bit operations; only what the IRac::hitachi*() methods use is ported
// (horizontal swing off or middle as IRac maps it, sleep off); timings are recorded instead of
// driving a GPIO pin.
package app.airremote.ircodec.irac

/** Timings shared by the Hitachi protocols. */
internal object HitachiSend {
    const val FREQ = 38_000
    private const val HDR_MARK = 3300
    private const val HDR_SPACE = 1700
    const val AC1_HDR_MARK = 3400
    const val AC1_HDR_SPACE = 3400
    const val BIT_MARK = 400
    const val ONE_SPACE = 1250
    const val ZERO_SPACE = 500
    const val MIN_GAP = 100_000
    private const val AC424_LDR_MARK = 29784
    private const val AC424_LDR_SPACE = 49290
    private const val AC424_HDR_MARK = 3416
    private const val AC424_HDR_SPACE = 1604
    private const val AC424_BIT_MARK = 463
    private const val AC424_ONE_SPACE = 1208
    private const val AC424_ZERO_SPACE = 372

    /** IRsend::sendHitachiAC(): LSB first for the 264, 296 and 344-bit lengths. */
    fun sendAc(
        tx: IrSend,
        data: ByteArray,
        nbytes: Int,
    ) {
        val msbFirst = nbytes != 33 && nbytes != 37 && nbytes != 43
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
            nbytes,
            38,
            msbFirst,
            0,
            50,
        )
    }

    /** IRsend::sendHitachiAc424(). */
    fun sendAc424(
        tx: IrSend,
        data: ByteArray,
        nbytes: Int,
    ) {
        tx.enableIROut(FREQ)
        tx.mark(AC424_LDR_MARK)
        tx.space(AC424_LDR_SPACE)
        tx.sendGeneric(
            AC424_HDR_MARK,
            AC424_HDR_SPACE,
            AC424_BIT_MARK,
            AC424_ONE_SPACE,
            AC424_BIT_MARK,
            AC424_ZERO_SPACE,
            AC424_BIT_MARK,
            MIN_GAP,
            data,
            nbytes,
            FREQ,
            false,
            0,
            50,
        )
    }
}

/** IRHitachiAc (224-bit). */
internal class HitachiAc {
    private val raw = ByteArray(28)
    private var previousTemp = 0

    init {
        bytesOf(0x80, 0x08, 0x0C, 0x02, 0xFD, 0x80, 0x7F, 0x88, 0x48, 0x10).copyInto(raw)
        raw.set(14, 0x60)
        raw.set(15, 0x60)
        raw.set(24, 0x80)
        setTemp(23)
    }

    // Byte 10: Mode (bit reversed). Byte 11: Temp. Byte 13: Fan. Byte 14: SwingV@7.
    // Byte 15: SwingH@7. Byte 17: Power@0. Byte 27: Sum.
    private fun rev8(value: Int): Int = reverseBits(value.toLong() and 0xFF, 8).toInt() and 0xFF

    fun setPower(on: Boolean) = raw.setBit(17, 0, on)

    private fun getMode() = rev8(raw.u8(10))

    fun setMode(mode: Int) {
        var newMode = mode
        when (mode) {
            FAN -> {
                setTemp(64)
            }

            AUTO, HEAT, COOL, DRY -> {}

            else -> {
                newMode = AUTO
            }
        }
        raw.set(10, rev8(newMode))
        if (mode != FAN) setTemp(previousTemp)
        setFan(rev8(raw.u8(13)))
    }

    fun setTemp(celsius: Int) {
        if (celsius != 64) previousTemp = celsius
        val temp = if (celsius == 64) celsius else celsius.clamp(MIN_TEMP, MAX_TEMP)
        raw.set(11, rev8(temp shl 1))
        raw.set(9, if (temp == MIN_TEMP) 0x90 else 0x10)
    }

    fun setFan(speed: Int) {
        var fanMin = FAN_AUTO
        var fanMax = FAN_HIGH
        when (getMode()) {
            DRY -> {
                fanMin = FAN_LOW
                fanMax = FAN_LOW + 1
            }

            FAN -> {
                fanMin = FAN_LOW
            }
        }
        raw.set(13, rev8(minOf(maxOf(speed, fanMin), fanMax)))
    }

    fun setSwingVertical(on: Boolean) = raw.setBit(14, 7, on)

    fun setSwingHorizontal(on: Boolean) = raw.setBit(15, 7, on)

    private fun fixedRaw(): ByteArray {
        var sum = 62
        for (i in 0 until 27) sum -= rev8(raw.u8(i))
        raw.set(27, rev8(sum and 0xFF))
        return raw
    }

    fun send(tx: IrSend) = HitachiSend.sendAc(tx, fixedRaw(), 28)

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val AUTO = 2
        const val HEAT = 3
        const val COOL = 4
        const val DRY = 5
        const val FAN = 0xC
        const val FAN_AUTO = 1
        const val FAN_LOW = 2
        const val FAN_MED = 3
        const val FAN_HIGH = 5
        const val MIN_TEMP = 16
        const val MAX_TEMP = 32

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
                StdFan.MEDIUM -> FAN_LOW + 1
                StdFan.HIGH -> FAN_HIGH - 1
                StdFan.MAX -> FAN_HIGH
                else -> FAN_AUTO
            }

        /** IRac::hitachi() with horizontal swing off. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = HitachiAc()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingVertical(i.swingv != StdSwingV.OFF)
            ac.setSwingHorizontal(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRHitachiAc1 (104-bit). */
internal class HitachiAc1 {
    private val raw = ByteArray(13)

    init {
        bytesOf(0xB2, 0xAE, 0x4D, 0x91, 0xF0, 0xE1, 0xA4).copyInto(raw)
        raw.set(11, 0x61)
        raw.set(12, 0x24)
    }

    // Byte 3: Model:2@6. Byte 5: Fan:4 Mode:4@4. Byte 6: Temp:5@2. Byte 11: SwingToggle@0
    // Sleep:3@1 PowerToggle@4 Power@5 SwingV@6 SwingH@7. Byte 12: Sum.
    private val mode get() = raw.bits(5, 4, 4)

    fun setModel(model: Int) = raw.setBits(3, 6, 2, if (model == R_LT0541_HTA_B) MODEL_B else MODEL_A)

    fun setPower(on: Boolean) {
        if (on != raw.bit(11, 5)) setPowerToggle(true)
        raw.setBit(11, 5, on)
    }

    fun setPowerToggle(on: Boolean) = raw.setBit(11, 4, on)

    fun setMode(newMode: Int) {
        when (newMode) {
            AUTO -> {
                setTemp(TEMP_AUTO)
                raw.setBits(5, 4, 4, newMode)
            }

            FAN, HEAT, COOL, DRY -> {
                raw.setBits(5, 4, 4, newMode)
            }

            else -> {
                setTemp(TEMP_AUTO)
                raw.setBits(5, 4, 4, AUTO)
            }
        }
        setSleep(raw.bits(11, 1, 3))
        setFan(raw.bits(5, 0, 4))
    }

    fun setTemp(celsius: Int) {
        if (mode == AUTO) return
        val temp = celsius.clamp(HitachiAc.MIN_TEMP, HitachiAc.MAX_TEMP) - TEMP_DELTA
        raw.setBits(6, 2, 5, reverseBits(temp.toLong(), 5).toInt())
    }

    fun setFan(speed: Int) {
        val fan = raw.bits(5, 0, 4)
        when (mode) {
            DRY -> {
                raw.setBits(5, 0, 4, FAN_LOW)
                return
            }

            AUTO -> {
                raw.setBits(5, 0, 4, FAN_AUTO)
                return
            }

            HEAT, FAN -> {
                if (speed == FAN_AUTO || fan == FAN_AUTO) raw.setBits(5, 0, 4, FAN_LOW)
                return
            }
        }
        raw.setBits(
            5,
            0,
            4,
            if (speed == FAN_AUTO || speed == FAN_HIGH || speed == FAN_MED ||
                speed == FAN_LOW
            ) {
                speed
            } else {
                FAN_AUTO
            },
        )
    }

    fun setSwingToggle(on: Boolean) = raw.setBit(11, 0, on)

    fun setSwingV(on: Boolean) = raw.setBit(11, 6, on)

    fun setSwingH(on: Boolean) = raw.setBit(11, 7, on)

    fun setSleep(value: Int) =
        raw.setBits(
            11,
            1,
            3,
            if (mode == AUTO ||
                mode == COOL
            ) {
                minOf(value, SLEEP4)
            } else {
                SLEEP_OFF
            },
        )

    private fun fixedRaw(): ByteArray {
        var sum = 0
        for (i in CHECKSUM_START until 12) {
            sum += reverseBits((raw.u8(i) and 0xF).toLong(), 4).toInt()
            sum += reverseBits((raw.u8(i) ushr 4).toLong(), 4).toInt()
        }
        raw.set(12, reverseBits((sum and 0xFF).toLong(), 8).toInt())
        return raw
    }

    fun send(tx: IrSend) {
        tx.sendGeneric(
            HitachiSend.AC1_HDR_MARK,
            HitachiSend.AC1_HDR_SPACE,
            HitachiSend.BIT_MARK,
            HitachiSend.ONE_SPACE,
            HitachiSend.BIT_MARK,
            HitachiSend.ZERO_SPACE,
            HitachiSend.BIT_MARK,
            HitachiSend.MIN_GAP,
            fixedRaw(),
            13,
            HitachiSend.FREQ,
            true,
            0,
            50,
        )
        setPowerToggle(false)
        setSwingToggle(false)
    }

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val R_LT0541_HTA_A = 1
        const val R_LT0541_HTA_B = 2
        const val MODEL_A = 0b10
        const val MODEL_B = 0b01
        const val DRY = 0b0010
        const val FAN = 0b0100
        const val COOL = 0b0110
        const val HEAT = 0b1001
        const val AUTO = 0b1110
        const val FAN_AUTO = 1
        const val FAN_HIGH = 2
        const val FAN_MED = 4
        const val FAN_LOW = 8
        const val TEMP_DELTA = 7
        const val TEMP_AUTO = 25
        const val SLEEP_OFF = 0b000
        const val SLEEP4 = 0b100
        private const val CHECKSUM_START = 5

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

        /** IRac::hitachi1() with horizontal swing and sleep off. */
        fun irac(
            model: Int,
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = HitachiAc1()
            ac.setModel(model)
            ac.setPower(i.power)
            ac.setPowerToggle(i.powerToggle)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingV(i.swingv != StdSwingV.OFF)
            ac.setSwingH(false)
            ac.setSwingToggle(i.swingToggle)
            ac.setSleep(SLEEP_OFF)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/**
 * IRHitachiAc424 and its subclasses IRHitachiAc344 and IRHitachiAc264, which share the 424-bit
 * layout and differ in length, reset values, sender and (264 only) fan handling.
 */
internal class HitachiAc424(
    private val bits: Int,
) {
    private val raw = ByteArray(53)
    private var previousTemp = 0

    init {
        stateReset()
        if (bits != 424) stateReset()
    }

    // Byte 9 and 29: fan side values. Byte 11: Button. Byte 13: Temp:6@2. Byte 25: Mode:4
    // Fan:4@4. Byte 27: Power@4. Byte 35: SwingH:3. Byte 37: SwingV@5.
    private val fan get() = raw.bits(25, 4, 4)

    private val mode get() = raw.bits(25, 0, 4)

    private fun stateReset() {
        raw.fill(0)
        raw.set(0, 0x01)
        raw.set(1, 0x10)
        raw.set(3, 0x40)
        raw.set(5, 0xFF)
        raw.set(7, 0xCC)
        raw.set(27, 0xE1)
        raw.set(33, 0x80)
        raw.set(35, 0x03)
        raw.set(37, 0x01)
        raw.set(39, 0x88)
        raw.set(45, 0xFF)
        raw.set(47, 0xFF)
        raw.set(49, 0xFF)
        raw.set(51, 0xFF)
        setTemp(23)
        setPower(true)
        setMode(COOL)
        setFan(FAN_AUTO)
        when (bits) {
            344 -> {
                raw.set(37, 0x00)
                raw.set(39, 0x00)
            }

            264 -> {
                raw.set(9, 0x92)
                raw.set(27, 0xC1)
            }
        }
    }

    private fun setButton(button: Int) = raw.set(11, button)

    fun setPower(on: Boolean) {
        raw.setBit(27, 4, on)
        setButton(BUTTON_POWER_MODE)
    }

    fun setMode(newMode: Int) {
        var m = newMode
        when (newMode) {
            FAN -> {
                setTemp(FAN_TEMP, false)
            }

            HEAT, COOL, DRY -> {}

            else -> {
                m = COOL
            }
        }
        raw.setBits(25, 0, 4, m)
        if (m != FAN) setTemp(previousTemp)
        setFan(fan)
        setButton(BUTTON_POWER_MODE)
    }

    fun setTemp(
        celsius: Int,
        setPrevious: Boolean = true,
    ) {
        val temp = celsius.clamp(MIN_TEMP, MAX_TEMP)
        raw.setBits(13, 2, 6, temp)
        if (previousTemp > temp) {
            setButton(BUTTON_TEMP_DOWN)
        } else if (previousTemp < temp) {
            setButton(BUTTON_TEMP_UP)
        }
        if (setPrevious) previousTemp = temp
    }

    /** IRHitachiAc424::setFan(), or IRHitachiAc264::setFan() for the 264-bit variant. */
    fun setFan(speed: Int) {
        if (bits == 264) {
            if (speed == FAN_MIN || speed == FAN_MEDIUM || speed == FAN_HIGH || speed == FAN_AUTO) {
                raw.setBits(25, 4, 4, speed)
            } else {
                setFan(FAN_AUTO)
            }
            return
        }
        var newSpeed = maxOf(speed, FAN_MIN)
        var fanMax = FAN_MAX
        if (mode == DRY && speed == FAN_AUTO) {
            fanMax = FAN_AUTO
        } else if (mode == DRY) {
            fanMax = FAN_MAX_DRY
        } else if (mode == FAN && speed == FAN_AUTO) {
            newSpeed = FAN_MIN
        }
        newSpeed = minOf(newSpeed, fanMax)
        if (newSpeed != fan) setButton(BUTTON_FAN)
        raw.setBits(25, 4, 4, newSpeed)
        raw.set(9, 0x92)
        raw.set(29, 0x00)
        if (newSpeed == FAN_MIN) raw.set(9, 0x98)
        if (newSpeed == FAN_MAX) {
            raw.set(9, 0xA9)
            raw.set(29, 0x30)
        }
    }

    fun setSwingVToggle(on: Boolean) {
        var button = raw.u8(11)
        if (on) {
            button = BUTTON_SWING_V
        } else if (button == BUTTON_SWING_V) {
            button = BUTTON_POWER_MODE
        }
        setButton(button)
    }

    /** IRHitachiAc344::setSwingH(). */
    fun setSwingH(position: Int) {
        raw.setBits(35, 0, 3, if (position > SWING_H_LEFT_MAX) SWING_H_MIDDLE else position)
        setButton(BUTTON_SWING_H)
    }

    private fun fixedRaw(): ByteArray {
        raw.invertBytePairs(3, 53 - 3)
        return raw
    }

    private val length get() = bits / 8

    fun send(tx: IrSend) {
        if (bits == 424) HitachiSend.sendAc424(tx, fixedRaw(), length) else HitachiSend.sendAc(tx, fixedRaw(), length)
    }

    fun hex(): String = fixedRaw().hex(length)

    companion object {
        const val BUTTON_POWER_MODE = 0x13
        const val BUTTON_FAN = 0x42
        const val BUTTON_TEMP_DOWN = 0x43
        const val BUTTON_TEMP_UP = 0x44
        const val BUTTON_SWING_V = 0x81
        const val BUTTON_SWING_H = 0x8C
        const val MIN_TEMP = 16
        const val MAX_TEMP = 32
        const val FAN_TEMP = 27
        const val FAN = 1
        const val COOL = 3
        const val DRY = 5
        const val HEAT = 6
        const val FAN_MIN = 1
        const val FAN_LOW = 2
        const val FAN_MEDIUM = 3
        const val FAN_HIGH = 4
        const val FAN_AUTO = 5
        const val FAN_MAX = 6
        const val FAN_MAX_DRY = 2
        const val SWING_H_MIDDLE = 3
        const val SWING_H_LEFT_MAX = 5

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.COOL -> COOL
                StdMode.HEAT -> HEAT
                StdMode.DRY -> DRY
                StdMode.FAN -> FAN
                else -> COOL
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN -> FAN_MIN
                StdFan.LOW -> FAN_LOW
                StdFan.MEDIUM -> FAN_MEDIUM
                StdFan.HIGH -> FAN_HIGH
                StdFan.MAX -> FAN_MAX
                else -> FAN_AUTO
            }

        fun convertFan264(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN, StdFan.LOW -> FAN_MIN
                StdFan.MEDIUM -> FAN_MEDIUM
                StdFan.HIGH, StdFan.MAX -> FAN_HIGH
                else -> FAN_AUTO
            }

        /** IRac::hitachi424(). */
        fun irac424(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = HitachiAc424(424)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setPower(i.power)
            ac.setSwingVToggle(i.swingv != StdSwingV.OFF)
            ac.send(tx)
            return ac.hex()
        }

        /** IRac::hitachi344() with horizontal swing off (mapped to the middle). */
        fun irac344(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = HitachiAc424(344)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingH(SWING_H_MIDDLE)
            ac.setPower(i.power)
            ac.setSwingVToggle(i.swingv != StdSwingV.OFF)
            ac.send(tx)
            return ac.hex()
        }

        /** IRac::hitachi264(). */
        fun irac264(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = HitachiAc424(264)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan264(i.fan))
            ac.setPower(i.power)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRHitachiAc296. */
internal class HitachiAc296 {
    private val raw = ByteArray(37)

    init {
        raw.set(0, 0x01)
        raw.set(1, 0x10)
        raw.set(3, 0x40)
        raw.set(5, 0xFF)
        raw.set(7, 0xCC)
        raw.set(9, 0x92)
        raw.set(11, 0x43)
        raw.set(27, 0xF1)
        raw.set(35, 0x03)
        setTemp(24)
        setMode(HEAT)
        setFan(FAN_AUTO)
        raw.invertBytePairs(3, 37 - 3)
    }

    // Byte 13: Temp:5@2. Byte 25: Mode:4 Fan:3@4. Byte 27: Power@4.
    fun setPower(on: Boolean) = raw.setBit(27, 4, on)

    fun setMode(mode: Int) {
        if (mode == HEAT || mode == COOL || mode == DEHUMIDIFY || mode == AUTO_DEHUMIDIFYING || mode == AUTO) {
            raw.setBits(25, 0, 4, mode)
            setTemp(raw.bits(13, 2, 5))
        } else {
            setMode(AUTO)
        }
    }

    fun setTemp(celsius: Int) {
        val temp = if (raw.bits(25, 0, 4) == AUTO) TEMP_AUTO else celsius.clamp(MIN_TEMP, MAX_TEMP)
        raw.setBits(13, 2, 5, temp)
    }

    fun setFan(speed: Int) = raw.setBits(25, 4, 3, minOf(maxOf(speed, FAN_SILENT), FAN_AUTO))

    private fun fixedRaw(): ByteArray {
        raw.invertBytePairs(3, 37 - 3)
        return raw
    }

    fun send(tx: IrSend) = HitachiSend.sendAc(tx, fixedRaw(), 37)

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val COOL = 0b0011
        const val DEHUMIDIFY = 0b0101
        const val HEAT = 0b0110
        const val AUTO = 0b0111
        const val AUTO_DEHUMIDIFYING = 0b1001
        const val FAN_SILENT = 0b001
        const val FAN_LOW = 0b010
        const val FAN_MEDIUM = 0b011
        const val FAN_HIGH = 0b100
        const val FAN_AUTO = 0b101
        const val TEMP_AUTO = 1
        const val MIN_TEMP = 16
        const val MAX_TEMP = 31

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.COOL -> COOL
                StdMode.HEAT -> HEAT
                StdMode.DRY -> DEHUMIDIFY
                else -> AUTO
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN -> FAN_SILENT
                StdFan.LOW -> FAN_LOW
                StdFan.MEDIUM -> FAN_MEDIUM
                StdFan.HIGH, StdFan.MAX -> FAN_HIGH
                else -> FAN_AUTO
            }

        /** IRac::hitachi296(). */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = HitachiAc296()
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setPower(i.power)
            ac.send(tx)
            return ac.hex()
        }
    }
}
