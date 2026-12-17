// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the MITSUBISHI_HEAVY_88 and MITSUBISHI_HEAVY_152 A/C protocols from
// IRremoteESP8266 v2.9.0 (src/ir_MitsubishiHeavy.h, src/ir_MitsubishiHeavy.cpp, src/IRac.cpp).
//   Copyright 2019 David Conran
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what IRac::mitsubishiHeavy88() and IRac::mitsubishiHeavy152() use is ported
// (horizontal swing, silent, turbo, econo, clean, filter and night off); timings are recorded
// instead of driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRMitsubishiHeavy152Ac. */
internal class MitsubishiHeavy152 {
    private val raw = ByteArray(19).also { bytesOf(0xAD, 0x51, 0x3C, 0xE5, 0x1A).copyInto(it) }

    init {
        raw.set(17, 0x80)
    }

    // Byte 5: Mode:3 Power@3 Clean@5 Filter@6. Byte 7: Temp:4. Byte 9: Fan:4.
    // Byte 11: Three@1 D@4 SwingV:3@5. Byte 13: SwingH:4. Byte 15: Night@6 Silent@7.
    fun setPower(on: Boolean) = raw.setBit(5, 3, on)

    fun setTemp(temp: Int) =
        raw.setBits(
            7,
            0,
            4,
            temp.clamp(MitsubishiHeavy.MIN_TEMP, MitsubishiHeavy.MAX_TEMP) - MitsubishiHeavy.MIN_TEMP,
        )

    private val fan get() = raw.bits(9, 0, 4)

    fun setFan(speed: Int) = raw.setBits(9, 0, 4, if (speed in FANS) speed else FAN_AUTO)

    fun setMode(mode: Int) = raw.setBits(5, 0, 3, MitsubishiHeavy.validMode(mode))

    fun setSwingVertical(pos: Int) = raw.setBits(11, 5, 3, minOf(pos, SWING_V_OFF))

    fun setSwingHorizontal(pos: Int) = raw.setBits(13, 0, 4, minOf(pos, SWING_H_OFF))

    fun setNight(on: Boolean) = raw.setBit(15, 6, on)

    fun setSilent(on: Boolean) = raw.setBit(15, 7, on)

    fun setFilter(on: Boolean) = raw.setBit(5, 6, on)

    fun setClean(on: Boolean) {
        raw.setBit(5, 6, on)
        raw.setBit(5, 5, on)
    }

    fun setTurbo(on: Boolean) {
        if (on) {
            setFan(FAN_TURBO)
        } else if (fan == FAN_TURBO) {
            setFan(FAN_AUTO)
        }
    }

    fun setEcono(on: Boolean) {
        if (on) {
            setFan(FAN_ECONO)
        } else if (fan == FAN_ECONO) {
            setFan(FAN_AUTO)
        }
    }

    private fun fixedRaw(): ByteArray {
        raw.invertBytePairs(3, 19 - 3)
        return raw
    }

    fun send(tx: IrSend) = MitsubishiHeavy.send(tx, fixedRaw())

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val FAN_AUTO = 0x0
        const val FAN_LOW = 0x1
        const val FAN_MED = 0x2
        const val FAN_HIGH = 0x3
        const val FAN_MAX = 0x4
        const val FAN_ECONO = 0x6
        const val FAN_TURBO = 0x8
        private val FANS = setOf(FAN_LOW, FAN_MED, FAN_HIGH, FAN_MAX, FAN_ECONO, FAN_TURBO)
        const val SWING_V_AUTO = 0
        const val SWING_V_OFF = 6
        const val SWING_H_OFF = 8

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN -> FAN_ECONO
                StdFan.LOW -> FAN_LOW
                StdFan.MEDIUM -> FAN_MED
                StdFan.HIGH -> FAN_HIGH
                StdFan.MAX -> FAN_MAX
                else -> FAN_AUTO
            }

        fun convertSwingV(position: StdSwingV): Int =
            when (position) {
                StdSwingV.AUTO -> SWING_V_AUTO
                StdSwingV.HIGHEST -> 1
                StdSwingV.HIGH -> 2
                StdSwingV.MIDDLE -> 3
                StdSwingV.LOW -> 4
                StdSwingV.LOWEST -> 5
                else -> SWING_V_OFF
            }

        /** IRac::mitsubishiHeavy152() with every optional feature off. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = MitsubishiHeavy152()
            ac.setPower(i.power)
            ac.setMode(MitsubishiHeavy.convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingVertical(convertSwingV(i.swingv))
            ac.setSwingHorizontal(SWING_H_OFF)
            ac.setSilent(false)
            ac.setTurbo(false)
            ac.setEcono(false)
            ac.setClean(false)
            ac.setFilter(false)
            ac.setNight(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRMitsubishiHeavy88Ac. */
internal class MitsubishiHeavy88 {
    private val raw = ByteArray(11).also { bytesOf(0xAD, 0x51, 0x3C, 0xD9, 0x26).copyInto(it) }

    // Byte 5: SwingV5@1 SwingH1:2@2 Clean@5 SwingH2:2@6. Byte 7: SwingV7:2@3 Fan:3@5.
    // Byte 9: Mode:3 Power@3 Temp:4@4.
    fun setPower(on: Boolean) = raw.setBit(9, 3, on)

    fun setTemp(temp: Int) =
        raw.setBits(
            9,
            4,
            4,
            temp.clamp(MitsubishiHeavy.MIN_TEMP, MitsubishiHeavy.MAX_TEMP) - MitsubishiHeavy.MIN_TEMP,
        )

    private val fan get() = raw.bits(7, 5, 3)

    fun setFan(speed: Int) = raw.setBits(7, 5, 3, if (speed in FANS) speed else FAN_AUTO)

    fun setMode(mode: Int) = raw.setBits(9, 0, 3, MitsubishiHeavy.validMode(mode))

    fun setSwingVertical(pos: Int) {
        val newPos = if (pos in SWING_V_VALUES) pos else SWING_V_OFF
        raw.setBits(5, 1, 1, newPos)
        raw.setBits(7, 3, 2, newPos ushr 1)
    }

    fun setSwingHorizontal(pos: Int) {
        val newPos = if (pos in SWING_H_VALUES) pos else SWING_H_OFF
        raw.setBits(5, 2, 2, newPos)
        raw.setBits(5, 6, 2, newPos ushr 2)
    }

    fun setTurbo(on: Boolean) {
        if (on) {
            setFan(FAN_TURBO)
        } else if (fan == FAN_TURBO) {
            setFan(FAN_AUTO)
        }
    }

    fun setEcono(on: Boolean) {
        if (on) {
            setFan(FAN_ECONO)
        } else if (fan == FAN_ECONO) {
            setFan(FAN_AUTO)
        }
    }

    fun setClean(on: Boolean) = raw.setBit(5, 5, on)

    private fun fixedRaw(): ByteArray {
        raw.invertBytePairs(3, 11 - 3)
        return raw
    }

    fun send(tx: IrSend) = MitsubishiHeavy.send(tx, fixedRaw())

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val FAN_AUTO = 0
        const val FAN_LOW = 2
        const val FAN_MED = 3
        const val FAN_HIGH = 4
        const val FAN_TURBO = 6
        const val FAN_ECONO = 7
        private val FANS = setOf(FAN_LOW, FAN_MED, FAN_HIGH, FAN_TURBO, FAN_ECONO)
        const val SWING_V_OFF = 0b000
        const val SWING_V_AUTO = 0b100
        const val SWING_V_HIGHEST = 0b110
        const val SWING_V_HIGH = 0b001
        const val SWING_V_MIDDLE = 0b011
        const val SWING_V_LOW = 0b101
        const val SWING_V_LOWEST = 0b111
        private val SWING_V_VALUES =
            setOf(SWING_V_AUTO, SWING_V_HIGHEST, SWING_V_HIGH, SWING_V_MIDDLE, SWING_V_LOW, SWING_V_LOWEST)
        const val SWING_H_OFF = 0b0000
        private val SWING_H_VALUES = setOf(0b1000, 0b0001, 0b0101, 0b1001, 0b1101, 0b0010, 0b0110, 0b1010, 0b1110)

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN -> FAN_ECONO
                StdFan.LOW -> FAN_LOW
                StdFan.MEDIUM -> FAN_MED
                StdFan.HIGH -> FAN_HIGH
                StdFan.MAX -> FAN_TURBO
                else -> FAN_AUTO
            }

        fun convertSwingV(position: StdSwingV): Int =
            when (position) {
                StdSwingV.AUTO -> SWING_V_AUTO
                StdSwingV.HIGHEST -> SWING_V_HIGHEST
                StdSwingV.HIGH -> SWING_V_HIGH
                StdSwingV.MIDDLE -> SWING_V_MIDDLE
                StdSwingV.LOW -> SWING_V_LOW
                StdSwingV.LOWEST -> SWING_V_LOWEST
                else -> SWING_V_OFF
            }

        /** IRac::mitsubishiHeavy88() with horizontal swing, turbo, econo and clean off. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = MitsubishiHeavy88()
            ac.setPower(i.power)
            ac.setMode(MitsubishiHeavy.convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingVertical(convertSwingV(i.swingv))
            ac.setSwingHorizontal(SWING_H_OFF)
            ac.setTurbo(false)
            ac.setEcono(false)
            ac.setClean(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** Constants and the sender shared by both Mitsubishi Heavy protocols. */
internal object MitsubishiHeavy {
    const val AUTO = 0
    const val COOL = 1
    const val DRY = 2
    const val FAN = 3
    const val HEAT = 4
    const val MIN_TEMP = 17
    const val MAX_TEMP = 31
    private const val HDR_MARK = 3140
    private const val HDR_SPACE = 1630
    private const val BIT_MARK = 370
    private const val ONE_SPACE = 420
    private const val ZERO_SPACE = 1220

    fun validMode(mode: Int): Int = if (mode in COOL..HEAT) mode else AUTO

    fun convertMode(mode: StdMode): Int =
        when (mode) {
            StdMode.COOL -> COOL
            StdMode.HEAT -> HEAT
            StdMode.DRY -> DRY
            StdMode.FAN -> FAN
            else -> AUTO
        }

    /** IRsend::sendMitsubishiHeavy88(), also used for the 152-bit protocol, with no repeat. */
    fun send(
        tx: IrSend,
        data: ByteArray,
    ) = tx.sendGeneric(
        HDR_MARK,
        HDR_SPACE,
        BIT_MARK,
        ONE_SPACE,
        BIT_MARK,
        ZERO_SPACE,
        BIT_MARK,
        100_000,
        data,
        data.size,
        38_000,
        false,
        0,
        50,
    )
}
