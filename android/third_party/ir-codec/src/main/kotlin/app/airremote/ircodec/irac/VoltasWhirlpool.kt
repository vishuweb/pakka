// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the VOLTAS and WHIRLPOOL_AC A/C protocols from IRremoteESP8266 v2.9.0
// (src/ir_Voltas.h, src/ir_Voltas.cpp, src/ir_Whirlpool.h, src/ir_Whirlpool.cpp, src/IRac.cpp).
//   Copyright 2020 David Conran (crankyoldgit)
//   Copyright 2020 manj9501
//   Copyright 2018 David Conran (Whirlpool)
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what IRac::voltas() and IRac::whirlpool() use is ported (horizontal swing,
// turbo/super, econo and sleep off, display light on, no clock); timings are recorded instead of
// driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRVoltas. */
internal class VoltasAc {
    private val raw = bytesOf(0x33, 0x28, 0x00, 0x17, 0x3B, 0x3B, 0x3B, 0x11, 0x00, 0xCB)
    private var model = if (raw.bits(0, 1, 7) == SWING_H_NO_CHANGE) M122LZF else UNKNOWN

    init {
        setModel(model)
    }

    // Byte 0: SwingH@0 SwingHChange:7@1. Byte 1: Mode:4 FanSpeed:3@5. Byte 2: SwingV:3 Turbo@5
    // Sleep@6 Power@7. Byte 3: Temp:4 Econo@6. Byte 8: Light@5. Byte 9: Checksum.
    private val mode get() = raw.bits(1, 0, 4)

    fun setModel(newModel: Int) {
        if (newModel == M122LZF) {
            model = newModel
            setSwingHChange(false)
        } else {
            model = UNKNOWN
        }
    }

    private fun setSwingHChange(on: Boolean) {
        raw.setBits(0, 1, 7, if (on) SWING_H_CHANGE else SWING_H_NO_CHANGE)
        if (!on) raw.setBit(0, 0, true)
    }

    fun setPower(on: Boolean) = raw.setBit(2, 7, on)

    fun setMode(newMode: Int) {
        raw.setBits(1, 0, 4, newMode)
        when (newMode) {
            FAN -> {
                setFan(raw.bits(1, 5, 3))
            }

            DRY -> {
                setFan(FAN_LOW)
                setTemp(DRY_TEMP)
            }

            HEAT, COOL -> {}

            else -> {
                setMode(COOL)
                return
            }
        }
        setEcono(raw.bit(3, 6))
        setTurbo(raw.bit(2, 5))
        setSleep(raw.bit(2, 6))
    }

    fun setTemp(temp: Int) = raw.setBits(3, 0, 4, temp.clamp(MIN_TEMP, MAX_TEMP) - MIN_TEMP)

    fun setFan(fan: Int) {
        when (fan) {
            FAN_AUTO -> {
                if (mode == FAN) {
                    setFan(FAN_HIGH)
                    return
                }
                raw.setBits(1, 5, 3, fan)
            }

            FAN_LOW, FAN_MED, FAN_HIGH -> {
                raw.setBits(1, 5, 3, fan)
            }

            else -> {
                setFan(FAN_AUTO)
            }
        }
    }

    fun setSwingV(on: Boolean) = raw.setBits(2, 0, 3, if (on) 0b111 else 0b000)

    fun setSwingH(on: Boolean) {
        if (model != M122LZF) {
            raw.setBit(0, 0, on)
            setSwingHChange(true)
        }
    }

    fun setTurbo(on: Boolean) = raw.setBit(2, 5, on && mode == COOL)

    fun setEcono(on: Boolean) = raw.setBit(3, 6, on && mode == COOL)

    fun setLight(on: Boolean) = raw.setBit(8, 5, on)

    fun setSleep(on: Boolean) = raw.setBit(2, 6, on && mode == COOL)

    private fun fixedRaw(): ByteArray {
        raw.set(9, raw.sumBytes(0, 9).inv())
        return raw
    }

    fun send(tx: IrSend) =
        tx.sendGeneric(
            0,
            0,
            BIT_MARK,
            ONE_SPACE,
            BIT_MARK,
            ZERO_SPACE,
            BIT_MARK,
            100_000,
            fixedRaw(),
            10,
            38_000,
            true,
            0,
            50,
        )

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val UNKNOWN = 0
        const val M122LZF = 1
        const val FAN = 0b0001
        const val HEAT = 0b0010
        const val DRY = 0b0100
        const val COOL = 0b1000
        const val MIN_TEMP = 16
        const val DRY_TEMP = 24
        const val MAX_TEMP = 30
        const val FAN_HIGH = 0b001
        const val FAN_MED = 0b010
        const val FAN_LOW = 0b100
        const val FAN_AUTO = 0b111
        const val SWING_H_CHANGE = 0b1111100
        const val SWING_H_NO_CHANGE = 0b0011001
        private const val BIT_MARK = 1026
        private const val ONE_SPACE = 2553
        private const val ZERO_SPACE = 554

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.HEAT -> HEAT
                StdMode.DRY -> DRY
                StdMode.FAN -> FAN
                else -> COOL
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN, StdFan.LOW -> FAN_LOW
                StdFan.MEDIUM -> FAN_MED
                StdFan.HIGH, StdFan.MAX -> FAN_HIGH
                else -> FAN_AUTO
            }

        /** IRac::voltas() with horizontal swing, turbo, econo and sleep off, light on. */
        fun irac(
            model: Int,
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = VoltasAc()
            ac.setModel(model)
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingV(i.swingv != StdSwingV.OFF)
            ac.setSwingH(false)
            ac.setTurbo(false)
            ac.setEcono(false)
            ac.setLight(true)
            ac.setSleep(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRWhirlpoolAc. */
internal class WhirlpoolAc {
    private val raw = ByteArray(21)
    private var desiredTemp = 0

    init {
        raw.set(0, 0x83)
        raw.set(1, 0x06)
        raw.set(6, 0x80)
        setTempBits(AUTO_TEMP)
    }

    // Byte 2: Fan:2 Power@2 Sleep@3 Swing1@7. Byte 3: Mode:3 Temp:4@4. Byte 5: Super1@4 Super2@7.
    // Byte 6: LightOff@5. Byte 8: Swing2@6. Byte 13: Sum1. Byte 15: Cmd. Byte 18: J191@3.
    // Byte 20: Sum2.
    private fun setCmd(cmd: Int) = raw.set(15, cmd)

    private fun tempOffset(): Int = if (raw.bit(18, 3)) -2 else 0

    fun setModel(model: Int) {
        raw.setBit(18, 3, model == DG11J191)
        setTempBits(desiredTemp)
    }

    private fun setTempBits(
        temp: Int,
        remember: Boolean = true,
    ) {
        if (remember) desiredTemp = temp
        val offset = tempOffset()
        val newTemp = minOf(MAX_TEMP + offset, maxOf(MIN_TEMP + offset, temp))
        raw.setBits(3, 4, 4, newTemp - (MIN_TEMP + offset))
    }

    fun setTemp(temp: Int) {
        setTempBits(temp)
        setSuper(false)
        setCmd(COMMAND_TEMP)
    }

    fun setMode(mode: Int) {
        setSuper(false)
        when (mode) {
            AUTO -> {
                setFan(FAN_AUTO)
                setTempBits(AUTO_TEMP, false)
                setSleep(false)
                raw.setBits(3, 0, 3, mode)
                setCmd(COMMAND_MODE)
            }

            HEAT, COOL, DRY, FAN -> {
                raw.setBits(3, 0, 3, mode)
                setCmd(COMMAND_MODE)
            }

            else -> {
                return
            }
        }
        if (mode == AUTO) setCmd(COMMAND_6TH_SENSE)
    }

    fun setFan(speed: Int) {
        if (speed in FAN_AUTO..FAN_LOW) {
            raw.setBits(2, 0, 2, speed)
            setSuper(false)
            setCmd(COMMAND_FAN_SPEED)
        }
    }

    fun setSwing(on: Boolean) {
        raw.setBit(2, 7, on)
        raw.setBit(8, 6, on)
        setCmd(COMMAND_SWING)
    }

    fun setLight(on: Boolean) = raw.setBit(6, 5, !on)

    fun setPowerToggle(on: Boolean) {
        raw.setBit(2, 2, on)
        setSuper(false)
        setCmd(COMMAND_POWER)
    }

    fun setSleep(on: Boolean) {
        raw.setBit(2, 3, on)
        if (on) setFan(FAN_LOW)
        setCmd(COMMAND_SLEEP)
    }

    /** setSuper(false): Super/Jet is never switched on here. */
    fun setSuper(on: Boolean) {
        check(!on)
        raw.setBit(5, 4, false)
        raw.setBit(5, 7, false)
        setCmd(COMMAND_SUPER)
    }

    private fun fixedRaw(): ByteArray {
        raw.set(13, raw.xorBytes(2, 10))
        raw.set(20, raw.xorBytes(14, 6))
        return raw
    }

    /** IRsend::sendWhirlpoolAC() with no repeat. */
    fun send(tx: IrSend) {
        val data = fixedRaw()
        tx.sendGeneric(
            HDR_MARK,
            HDR_SPACE,
            BIT_MARK,
            ONE_SPACE,
            BIT_MARK,
            ZERO_SPACE,
            BIT_MARK,
            GAP,
            data,
            6,
            38_000,
            false,
            0,
            50,
        )
        tx.sendGeneric(0, 0, BIT_MARK, ONE_SPACE, BIT_MARK, ZERO_SPACE, BIT_MARK, GAP, data, 8, 38_000, false, 0, 50, 6)
        tx.sendGeneric(
            0,
            0,
            BIT_MARK,
            ONE_SPACE,
            BIT_MARK,
            ZERO_SPACE,
            BIT_MARK,
            100_000,
            data,
            7,
            38_000,
            false,
            0,
            50,
            14,
        )
    }

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val DG11J13A = 1
        const val DG11J191 = 2
        const val HEAT = 0
        const val AUTO = 1
        const val COOL = 2
        const val DRY = 3
        const val FAN = 4
        const val FAN_AUTO = 0
        const val FAN_HIGH = 1
        const val FAN_MEDIUM = 2
        const val FAN_LOW = 3
        const val MIN_TEMP = 18
        const val MAX_TEMP = 32
        const val AUTO_TEMP = 23
        const val COMMAND_POWER = 0x01
        const val COMMAND_TEMP = 0x02
        const val COMMAND_SLEEP = 0x03
        const val COMMAND_SUPER = 0x04
        const val COMMAND_MODE = 0x06
        const val COMMAND_SWING = 0x07
        const val COMMAND_FAN_SPEED = 0x11
        const val COMMAND_6TH_SENSE = 0x17
        private const val HDR_MARK = 8950
        private const val HDR_SPACE = 4484
        private const val BIT_MARK = 597
        private const val ONE_SPACE = 1649
        private const val ZERO_SPACE = 533
        private const val GAP = 7920

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.AUTO -> AUTO
                StdMode.HEAT -> HEAT
                StdMode.DRY -> DRY
                StdMode.FAN -> FAN
                else -> COOL
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN, StdFan.LOW -> FAN_LOW
                StdFan.MEDIUM -> FAN_MEDIUM
                StdFan.HIGH, StdFan.MAX -> FAN_HIGH
                else -> FAN_AUTO
            }

        /** IRac::whirlpool() with super and sleep off, light on, no clock. [StdIn.power] is the power toggle. */
        fun irac(
            model: Int,
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = WhirlpoolAc()
            ac.setModel(model)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwing(i.swingv != StdSwingV.OFF)
            ac.setSuper(false)
            ac.setLight(true)
            ac.setSleep(false)
            ac.setPowerToggle(i.power)
            ac.send(tx)
            return ac.hex()
        }
    }
}
