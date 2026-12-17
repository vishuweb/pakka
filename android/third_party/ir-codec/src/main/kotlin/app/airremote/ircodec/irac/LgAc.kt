// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the LG and LG2 A/C protocols from IRremoteESP8266 v2.9.0
// (src/ir_LG.h, src/ir_LG.cpp, src/IRac.cpp).
//   Copyright 2015 Darryl Smith
//   Copyright 2015 cheaplin
//   Copyright 2017-2021 David Conran
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ bitfield unions to explicit bit
// operations; only what IRac::lg() uses is ported (horizontal swing off, display light on);
// timings are recorded instead of driving a GPIO pin.
package app.airremote.ircodec.irac

/** IRLgAc. */
internal class LgAc(
    private val model: Int,
) {
    private val s = U64(OFF_COMMAND)
    private var temp = 15
    private var light = true
    private var swingv = SWING_V_OFF
    private var swingvPrev = SWING_V_OFF
    private val vanes = IntArray(MAX_VANES)
    private val vanesPrev = IntArray(MAX_VANES)
    private var swingh = false
    private var swinghPrev = false
    private val lg2 = model == AKB75215403 || model == AKB74955603 || model == AKB73757604

    // Sum:4 Fan:4 Temp:4 Mode:3 -:3 Power:2 Sign:8, LSB first.
    private val power get() = s[18, 2] == POWER_ON

    fun setPower(on: Boolean) {
        s[18, 2] = if (on) POWER_ON else POWER_OFF
        if (on) setTemp(temp) else s[8, 4] = 0
    }

    fun setTemp(degrees: Int) {
        val t = degrees.clamp(MIN_TEMP, MAX_TEMP)
        temp = t
        s[8, 4] = t - TEMP_ADJUST
    }

    fun setFan(speed: Int) {
        val akb749 = model == AKB74955603
        if (!akb749) {
            when (speed) {
                FAN_LOW_ALT -> {
                    s[4, 4] = FAN_LOW
                    return
                }

                FAN_HIGH -> {
                    s[4, 4] = FAN_MAX
                    return
                }
            }
        }
        s[4, 4] =
            when (speed) {
                FAN_LOW, FAN_LOW_ALT -> if (!akb749) FAN_LOW else FAN_LOW_ALT
                FAN_HIGH -> if (!akb749) FAN_MAX else speed
                FAN_AUTO, FAN_LOWEST, FAN_MEDIUM, FAN_MAX -> speed
                else -> FAN_AUTO
            }
    }

    fun setMode(mode: Int) {
        s[12, 3] = if (mode in COOL..HEAT) mode else AUTO
    }

    fun setSwingV(position: Long) {
        if (position == SWING_V_OFF || position == SWING_V_TOGGLE || position in VALID_SWING_V) {
            if (position <= 0xFF) {
                val code = ((SWING_SIGNATURE shl 8) or position) shl CHECKSUM_SIZE
                swingv = code or calcChecksum(code).toLong()
            } else {
                swingv = position
            }
        }
    }

    fun updateSwingPrev() {
        swingvPrev = swingv
        vanes.copyInto(vanesPrev)
    }

    fun setVaneSwingV(
        vane: Int,
        position: Int,
    ) {
        if (vane < MAX_VANES && position in 1..VANE_SWING_V_LOWEST) vanes[vane] = position
    }

    fun setSwingH(on: Boolean) {
        swingh = on
    }

    fun setLight(on: Boolean) {
        light = on
    }

    private fun raw(): Long {
        s[0, 4] = calcChecksum(s.raw)
        return s.raw
    }

    /** IRLgAc::send() with no repeat. */
    fun send(tx: IrSend) {
        if (power) {
            sendLg(tx, raw())
            when (model) {
                LG6711A20083V -> {
                    if (swingv != swingvPrev) sendLg(tx, swingv)
                }

                AKB74955603 -> {
                    if (swingv != swingvPrev) sendLg(tx, swingv)
                    if (!light) sendLg(tx, LIGHT_TOGGLE)
                }

                AKB73757604 -> {
                    for (i in 0 until MAX_VANES) {
                        if (vanes[i] != vanesPrev[i]) sendLg(tx, calcVaneSwingV(i, vanes[i]))
                    }
                    if (swingh != swinghPrev) sendLg(tx, if (swingh) SWING_H_AUTO else SWING_H_OFF)
                }
            }
            updateSwingPrev()
        } else {
            sendLg(tx, OFF_COMMAND)
        }
    }

    private fun sendLg(
        tx: IrSend,
        data: Long,
    ) {
        if (lg2) {
            tx.sendGeneric(
                LG2_HDR_MARK,
                LG2_HDR_SPACE,
                LG2_BIT_MARK,
                ONE_SPACE,
                LG2_BIT_MARK,
                ZERO_SPACE,
                LG2_BIT_MARK,
                MIN_GAP,
                data,
                BITS,
                38,
                true,
                0,
                33,
                MIN_MESSAGE_LENGTH,
            )
        } else {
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
                BITS,
                38,
                true,
                0,
                50,
                MIN_MESSAGE_LENGTH,
            )
        }
    }

    fun hex(): String = raw().hex16()

    companion object {
        const val GE6711AR2853M = 1
        const val AKB75215403 = 2
        const val AKB74955603 = 3
        const val AKB73757604 = 4
        const val LG6711A20083V = 5
        const val FAN_LOWEST = 0
        const val FAN_LOW = 1
        const val FAN_MEDIUM = 2
        const val FAN_MAX = 4
        const val FAN_AUTO = 5
        const val FAN_LOW_ALT = 9
        const val FAN_HIGH = 10
        const val TEMP_ADJUST = 15
        const val MIN_TEMP = 16
        const val MAX_TEMP = 30
        const val COOL = 0
        const val DRY = 1
        const val FAN = 2
        const val AUTO = 3
        const val HEAT = 4
        const val POWER_OFF = 3
        const val POWER_ON = 0
        const val OFF_COMMAND = 0x88C0051L
        const val LIGHT_TOGGLE = 0x88C00A6L
        const val SWING_V_TOGGLE = 0x8810001L
        const val SWING_SIGNATURE = 0x8813L
        const val SWING_V_LOWEST = 0x8813048L
        const val SWING_V_LOW = 0x8813059L
        const val SWING_V_MIDDLE = 0x881306AL
        const val SWING_V_UPPER_MIDDLE = 0x881307BL
        const val SWING_V_HIGH = 0x881308CL
        const val SWING_V_HIGHEST = 0x881309DL
        const val SWING_V_SWING = 0x8813149L
        const val SWING_V_OFF = 0x881315AL
        const val SWING_H_AUTO = 0x881316BL
        const val SWING_H_OFF = 0x881317CL
        const val VANE_SWING_V_HIGHEST = 1
        const val VANE_SWING_V_HIGH = 2
        const val VANE_SWING_V_MIDDLE = 4
        const val VANE_SWING_V_LOW = 5
        const val VANE_SWING_V_LOWEST = 6
        private const val VANE_SWING_V_SIZE = 8
        private const val MAX_VANES = 4
        private const val VANE_SWING_V_BASE = 0x8813200L
        private const val CHECKSUM_SIZE = 4

        /** Codes toCommonSwingV() maps to something other than off. */
        private val VALID_SWING_V =
            setOf(
                0x04L,
                0x05L,
                0x06L,
                0x07L,
                0x08L,
                0x09L,
                0x14L,
                SWING_V_HIGHEST,
                SWING_V_HIGH,
                SWING_V_UPPER_MIDDLE,
                SWING_V_MIDDLE,
                SWING_V_LOW,
                SWING_V_LOWEST,
                SWING_V_TOGGLE,
                SWING_V_SWING,
            )
        private const val BITS = 28
        private const val BIT_MARK = 550
        private const val ONE_SPACE = 1600
        private const val ZERO_SPACE = 550
        private const val MIN_GAP = 39750
        private const val MIN_MESSAGE_LENGTH = 108050
        private const val HDR_MARK = 8500
        private const val HDR_SPACE = 4250
        private const val LG2_HDR_MARK = 3200
        private const val LG2_HDR_SPACE = 9900
        private const val LG2_BIT_MARK = 480

        fun calcChecksum(state: Long): Int = sumNibbles(state ushr CHECKSUM_SIZE, 4)

        fun calcVaneSwingV(
            vane: Int,
            position: Int,
        ): Long {
            var result = VANE_SWING_V_BASE
            if (vane < MAX_VANES && position in 1..VANE_SWING_V_LOWEST) {
                result += ((vane * VANE_SWING_V_SIZE + position).toLong() shl CHECKSUM_SIZE)
            }
            return result or calcChecksum(result).toLong()
        }

        fun convertMode(mode: StdMode): Int =
            when (mode) {
                StdMode.COOL -> COOL
                StdMode.HEAT -> HEAT
                StdMode.FAN -> FAN
                StdMode.DRY -> DRY
                else -> AUTO
            }

        fun convertFan(speed: StdFan): Int =
            when (speed) {
                StdFan.MIN -> FAN_LOWEST
                StdFan.LOW -> FAN_LOW
                StdFan.MEDIUM -> FAN_MEDIUM
                StdFan.HIGH -> FAN_HIGH
                StdFan.MAX -> FAN_MAX
                else -> FAN_AUTO
            }

        fun convertSwingV(swingv: StdSwingV): Long =
            when (swingv) {
                StdSwingV.HIGHEST -> SWING_V_HIGHEST
                StdSwingV.HIGH -> SWING_V_HIGH
                StdSwingV.MIDDLE -> SWING_V_MIDDLE
                StdSwingV.LOW -> SWING_V_LOW
                StdSwingV.LOWEST -> SWING_V_LOWEST
                StdSwingV.AUTO -> SWING_V_SWING
                else -> SWING_V_OFF
            }

        fun convertVaneSwingV(swingv: StdSwingV): Int =
            when (swingv) {
                StdSwingV.HIGH -> VANE_SWING_V_HIGH
                StdSwingV.MIDDLE -> VANE_SWING_V_MIDDLE
                StdSwingV.LOW -> VANE_SWING_V_LOW
                StdSwingV.LOWEST -> VANE_SWING_V_LOWEST
                else -> VANE_SWING_V_HIGHEST
            }

        /** IRac::lg() with horizontal swing off and the display light on. */
        fun irac(
            model: Int,
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = LgAc(model)
            ac.setPower(i.power)
            ac.setMode(convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setFan(convertFan(i.fan))
            ac.setSwingV(convertSwingV(i.prevSwingv))
            ac.updateSwingPrev()
            ac.setSwingV(convertSwingV(i.swingv))
            val pos = convertVaneSwingV(i.swingv)
            for (vane in 0 until MAX_VANES) ac.setVaneSwingV(vane, pos)
            if (model == LG6711A20083V && ((i.swingv == StdSwingV.OFF) != (i.prevSwingv == StdSwingV.OFF))) {
                ac.setSwingV(SWING_V_TOGGLE)
            }
            ac.setSwingH(false)
            ac.setLight(true)
            ac.send(tx)
            return ac.hex()
        }
    }
}
