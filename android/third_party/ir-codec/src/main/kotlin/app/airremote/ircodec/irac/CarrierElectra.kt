// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the CARRIER_AC64 and ELECTRA_AC A/C protocols from IRremoteESP8266 v2.9.0
// (src/ir_Carrier.h, src/ir_Carrier.cpp, src/ir_Electra.h, src/ir_Electra.cpp, src/IRac.cpp).
//   Copyright 2018-2022 David Conran
//   Copyright 2020-2022 David Conran
//   Copyright 2018-2021 David Conran (Electra)
//   Copyright 2019-2021 David Conran (Electra)
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what IRac::carrier64() and IRac::electra() use is ported (sleep, horizontal
// swing, quiet, turbo, light toggle, clean and iFeel off); timings are recorded instead of
// driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRCarrierAc64. */
internal class CarrierAc64 {
    private val s = U64(0x109000002C2A5584L)

    // Byte 2: Sum:4 Mode:2@4 Fan:2@6. Byte 3: Temp:4 SwingV@5. Byte 4: Power@4 Sleep@7.
    fun setPower(on: Boolean) = s.setBit(36, on)

    fun setMode(mode: Int) {
        s[20, 2] = if (mode == HEAT || mode == COOL || mode == FAN) mode else COOL
    }

    fun setTemp(temp: Int) {
        s[24, 4] = temp.clamp(MIN_TEMP, MAX_TEMP) - MIN_TEMP
    }

    fun setFan(speed: Int) {
        s[22, 2] = if (speed > FAN_HIGH) FAN_AUTO else speed
    }

    fun setSwingV(on: Boolean) = s.setBit(29, on)

    /** setSleep(false): sleep is never switched on here. */
    fun setSleep(on: Boolean) {
        check(!on)
        s.setBit(39, false)
    }

    private fun raw(): Long {
        var data = s.raw ushr 20
        var result = 0
        while (data != 0L) {
            result += (data and 0xF).toInt()
            data = data ushr 4
        }
        s[16, 4] = result and 0xF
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
            38,
            false,
            0,
            50,
        )

    fun hex(): String = raw().hex16()

    companion object {
        const val HEAT = 0b01
        const val COOL = 0b10
        const val FAN = 0b11
        const val FAN_AUTO = 0b00
        const val FAN_LOW = 0b01
        const val FAN_MEDIUM = 0b10
        const val FAN_HIGH = 0b11
        const val MIN_TEMP = 16
        const val MAX_TEMP = 30
        private const val HDR_MARK = 8940
        private const val HDR_SPACE = 4556
        private const val BIT_MARK = 503
        private const val ONE_SPACE = 1736
        private const val ZERO_SPACE = 615

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.HEAT -> HEAT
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

        /** IRac::carrier64() with sleep off. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = CarrierAc64()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingV(i.swingv != StdSwingV.OFF)
            ac.setSleep(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRElectraAc. */
internal class ElectraAc {
    private val raw = ByteArray(13)

    init {
        raw.set(0, 0xC3)
        raw.set(11, LIGHT_TOGGLE_OFF)
    }

    // Byte 1: SwingV:3 Temp:5@3. Byte 2: SwingH:3@5. Byte 4: Fan:3@5. Byte 5: Turbo@6 Quiet@7.
    // Byte 6: IFeel@3 Mode:3@5. Byte 7: SensorTemp. Byte 9: Clean@2 Power@5. Byte 11: LightToggle.
    fun setPower(on: Boolean) = raw.setBit(9, 5, on)

    fun setMode(mode: Int) = raw.setBits(6, 5, 3, if (mode in MODES) mode else AUTO)

    fun setTemp(temp: Int) = raw.setBits(1, 3, 5, temp.clamp(MIN_TEMP, MAX_TEMP) - TEMP_DELTA)

    fun setFan(speed: Int) = raw.setBits(4, 5, 3, if (speed in FANS) speed else FAN_AUTO)

    fun setSwingV(on: Boolean) = raw.setBits(1, 0, 3, if (on) SWING_ON else SWING_OFF)

    fun setSwingH(on: Boolean) = raw.setBits(2, 5, 3, if (on) SWING_ON else SWING_OFF)

    fun setLightToggle(on: Boolean) = raw.set(11, if (on) LIGHT_TOGGLE_ON else LIGHT_TOGGLE_OFF)

    fun setClean(on: Boolean) = raw.setBit(9, 2, on)

    fun setTurbo(on: Boolean) = raw.setBit(5, 6, on)

    fun setQuiet(on: Boolean) = raw.setBit(5, 7, on)

    /** setIFeel(false): the room temperature sensor is never used here. */
    fun setIFeel(on: Boolean) {
        check(!on)
        raw.setBit(6, 3, false)
        raw.set(7, SENSOR_MIN_TEMP)
    }

    private fun fixedRaw(): ByteArray {
        raw.set(12, raw.sumBytes(0, 12))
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
            13,
            38_000,
            false,
            0,
            50,
        )

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val MIN_TEMP = 16
        const val MAX_TEMP = 32
        const val TEMP_DELTA = 8
        const val SWING_ON = 0b000
        const val SWING_OFF = 0b111
        const val FAN_AUTO = 0b101
        const val FAN_LOW = 0b011
        const val FAN_MED = 0b010
        const val FAN_HIGH = 0b001
        private val FANS = setOf(FAN_AUTO, FAN_LOW, FAN_MED, FAN_HIGH)
        const val AUTO = 0b000
        const val COOL = 0b001
        const val DRY = 0b010
        const val HEAT = 0b100
        const val FAN = 0b110
        private val MODES = setOf(AUTO, COOL, DRY, HEAT, FAN)
        const val LIGHT_TOGGLE_ON = 0x15
        const val LIGHT_TOGGLE_OFF = 0x08
        const val SENSOR_MIN_TEMP = 0
        private const val HDR_MARK = 9166
        private const val BIT_MARK = 646
        private const val HDR_SPACE = 4470
        private const val ONE_SPACE = 1647
        private const val ZERO_SPACE = 547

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

        /** IRac::electra() with horizontal swing, quiet, turbo, light toggle, clean and iFeel off. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = ElectraAc()
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingV(i.swingv != StdSwingV.OFF)
            ac.setSwingH(false)
            ac.setQuiet(false)
            ac.setTurbo(false)
            ac.setLightToggle(false)
            ac.setClean(false)
            ac.setIFeel(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}
