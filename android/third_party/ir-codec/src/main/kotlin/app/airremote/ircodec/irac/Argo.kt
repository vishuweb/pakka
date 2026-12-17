// SPDX-License-Identifier: LGPL-2.1-only
//
// Kotlin port of the ARGO A/C protocol (WREM2 and WREM3 remotes) from IRremoteESP8266 v2.9.0
// (src/ir_Argo.h, src/ir_Argo.cpp, src/IRac.cpp).
//   Copyright 2017 Schmolders
//   Copyright 2019 crankyoldgit
//   Copyright 2022 Mateusz Bronk (mbronk)
//   Copyright 2022 crankyoldgit
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated from C++ templated bitfield unions to
// explicit bit operations; only the A/C control message IRac::argo() and
// IRac::argoWrem3_ACCommand() send is ported (iFeel, max, night, eco and filter off, WREM3
// light on); timings are recorded instead of driving a GPIO pin.
package app.airremote.ircodec.irac

/** Values shared by both Argo remotes (`argoMode_t`, `argoFan_t`, `argoFlap_t`). */
internal object ArgoCommon {
    const val MODE_COOL = 0b001
    const val MODE_DRY = 0b010
    const val MODE_HEAT = 0b011
    const val MODE_FAN = 0b100
    const val MODE_AUTO = 0b101
    const val FAN_AUTO = 0b000
    const val FAN_LOWEST = 0b001
    const val FAN_LOWER = 0b010
    const val FAN_LOW = 0b011
    const val FAN_MEDIUM = 0b100
    const val FAN_HIGH = 0b101
    const val FAN_HIGHEST = 0b110
    const val FLAP_AUTO = 0
    const val FLAP_FULL = 7
    const val TEMP_DELTA = 4
    const val MAX_ROOM_TEMP = 35
    const val MIN_TEMP = 10
    const val MAX_TEMP = 32
    const val HDR_MARK = 6400
    const val HDR_SPACE = 3300
    const val BIT_MARK = 400
    const val ONE_SPACE = 2200
    const val ZERO_SPACE = 900

    fun tempBits(degrees: Int): Int = minOf(MAX_TEMP, maxOf(MIN_TEMP, degrees)) - TEMP_DELTA

    fun sensorBits(degrees: Int): Int = maxOf(minOf(degrees, MAX_ROOM_TEMP), TEMP_DELTA) - TEMP_DELTA

    fun convertMode(mode: StdMode): Int =
        when (mode) {
            StdMode.COOL -> MODE_COOL
            StdMode.HEAT -> MODE_HEAT
            StdMode.DRY -> MODE_DRY
            StdMode.FAN -> MODE_FAN
            else -> MODE_AUTO
        }

    fun convertFan(speed: StdFan): Int =
        when (speed) {
            StdFan.MIN -> FAN_LOWEST
            StdFan.LOW -> FAN_LOWER
            StdFan.MEDIUM -> FAN_LOW
            StdFan.MEDIUM_HIGH -> FAN_MEDIUM
            StdFan.HIGH -> FAN_HIGH
            StdFan.MAX -> FAN_HIGHEST
            else -> FAN_AUTO
        }

    fun convertSwingV(position: StdSwingV): Int =
        when (position) {
            StdSwingV.HIGHEST -> 1
            StdSwingV.HIGH -> 2
            StdSwingV.UPPER_MIDDLE -> 3
            StdSwingV.MIDDLE -> 4
            StdSwingV.LOW -> 5
            StdSwingV.LOWEST -> 6
            StdSwingV.OFF -> FLAP_FULL
            else -> FLAP_AUTO
        }

    /** IRsend::sendArgo() with no repeat; WREM3 adds a footer mark and gap. */
    fun send(
        tx: IrSend,
        data: ByteArray,
        nbytes: Int,
        footer: Boolean,
    ) = tx.sendGeneric(
        HDR_MARK,
        HDR_SPACE,
        BIT_MARK,
        ONE_SPACE,
        BIT_MARK,
        ZERO_SPACE,
        if (footer) BIT_MARK else 0,
        if (footer) 100_000 else 0,
        data,
        nbytes,
        38_000,
        false,
        0,
        50,
    )
}

/** IRArgoAC (WREM2 remote, 96-bit). */
internal class ArgoAc {
    private val raw = ByteArray(12)

    init {
        raw.set(0, PREAMBLE1)
        raw.set(1, PREAMBLE2)
        raw.setBits(10, 0, 2, POST)
        setPower(false)
        setTemp(20)
        set(29, 5, ArgoCommon.sensorBits(25)) // RoomTemp
        setMode(ArgoCommon.MODE_AUTO)
        setFan(ArgoCommon.FAN_AUTO)
    }

    // Mode:3@19 Temp:5@22 Fan:2@27 RoomTemp:5@29 Flap:3@34. Byte 9: Night@2 Max@3 Power@5
    // iFeel@7. Post:2@80 Sum:8@82.
    private fun set(
        offset: Int,
        width: Int,
        value: Int,
    ) {
        for (b in 0 until width) raw.setBit((offset + b) / 8, (offset + b) % 8, (value ushr b) and 1 == 1)
    }

    fun setPower(on: Boolean) = raw.setBit(9, 5, on)

    fun setTemp(degrees: Int) = set(22, 5, ArgoCommon.tempBits(degrees))

    fun setMode(mode: Int) {
        val value =
            when (mode) {
                ArgoCommon.MODE_COOL -> COOL
                ArgoCommon.MODE_DRY -> DRY
                ArgoCommon.MODE_HEAT -> HEAT
                ArgoCommon.MODE_FAN -> OFF
                else -> AUTO
            }
        set(19, 3, value)
    }

    fun setFan(fan: Int) {
        val value =
            when (fan) {
                ArgoCommon.FAN_AUTO -> FAN_AUTO
                ArgoCommon.FAN_HIGHEST, ArgoCommon.FAN_HIGH -> FAN3
                ArgoCommon.FAN_MEDIUM, ArgoCommon.FAN_LOW -> FAN2
                ArgoCommon.FAN_LOWER, ArgoCommon.FAN_LOWEST -> FAN1
                else -> if (fan and 0b11 == fan) fan else FAN_AUTO
            }
        set(27, 2, value)
    }

    fun setFlap(flap: Int) = set(34, 3, if (flap and 0b111 == flap) flap else ArgoCommon.FLAP_AUTO)

    fun setiFeel(on: Boolean) = raw.setBit(9, 7, on)

    fun setMax(on: Boolean) = raw.setBit(9, 3, on)

    fun setNight(on: Boolean) = raw.setBit(9, 2, on)

    private fun fixedRaw(): ByteArray {
        val sum = raw.sumBytes(0, 10, 2)
        raw.setBits(10, 0, 2, POST)
        set(82, 8, sum)
        return raw
    }

    fun send(tx: IrSend) = ArgoCommon.send(tx, fixedRaw(), 12, footer = false)

    fun hex(): String = fixedRaw().hex()

    companion object {
        const val PREAMBLE1 = 0b10101100
        const val PREAMBLE2 = 0b11110101
        const val POST = 0b00000010
        const val COOL = 0b000
        const val DRY = 0b001
        const val AUTO = 0b010
        const val OFF = 0b011
        const val HEAT = 0b100
        const val FAN_AUTO = 0
        const val FAN1 = 1
        const val FAN2 = 2
        const val FAN3 = 3

        /** IRac::argo() without iFeel, turbo (max) or sleep (night). */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = ArgoAc()
            ac.setPower(i.power)
            ac.setMode(ArgoCommon.convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setiFeel(false)
            ac.setFan(ArgoCommon.convertFan(i.fan))
            ac.setFlap(ArgoCommon.convertSwingV(i.swingv))
            ac.setMax(false)
            ac.setNight(false)
            ac.send(tx)
            return ac.hex()
        }
    }
}

/** IRArgoAC_WREM3, A/C control message (48-bit). */
internal class ArgoWrem3Ac {
    private val raw = ByteArray(12)

    init {
        raw.setBits(0, 0, 4, PREAMBLE)
        raw.setBits(0, 4, 2, 0) // IrChannel
        raw.setBits(0, 6, 2, 0) // IrCommandType: AC control
        raw.setBits(4, 2, 6, POSTFIX_AC_CONTROL)
        setPower(false)
        setTemp(20)
        raw.setBits(1, 0, 5, ArgoCommon.sensorBits(25)) // RoomTemp
        setMode(ArgoCommon.MODE_AUTO)
        setFan(ArgoCommon.FAN_AUTO)
    }

    // Byte 0: Pre1:4 IrChannel:2@4 IrCommandType:2@6. Byte 1: RoomTemp:5 Mode:3@5. Byte 2: Temp:5
    // Fan:3@5. Byte 3: Flap:3 Power@3 iFeel@4 Night@5 Eco@6 Max@7. Byte 4: Filter@0 Light@1
    // Post1:6@2. Byte 5: Sum.
    fun setPower(on: Boolean) = raw.setBit(3, 3, on)

    fun setTemp(degrees: Int) = raw.setBits(2, 0, 5, ArgoCommon.tempBits(degrees))

    fun setMode(mode: Int) =
        raw.setBits(
            1,
            5,
            3,
            if (mode in
                ArgoCommon.MODE_COOL..ArgoCommon.MODE_AUTO
            ) {
                mode
            } else {
                ArgoCommon.MODE_AUTO
            },
        )

    fun setFan(fan: Int) =
        raw.setBits(
            2,
            5,
            3,
            if (fan in
                ArgoCommon.FAN_AUTO..ArgoCommon.FAN_HIGHEST
            ) {
                fan
            } else {
                ArgoCommon.FAN_AUTO
            },
        )

    fun setFlap(flap: Int) = raw.setBits(3, 0, 3, if (flap and 0b111 == flap) flap else ArgoCommon.FLAP_AUTO)

    fun setiFeel(on: Boolean) = raw.setBit(3, 4, on)

    fun setNight(on: Boolean) = raw.setBit(3, 5, on)

    fun setEco(on: Boolean) = raw.setBit(3, 6, on)

    fun setMax(on: Boolean) = raw.setBit(3, 7, on)

    fun setFilter(on: Boolean) = raw.setBit(4, 0, on)

    fun setLight(on: Boolean) = raw.setBit(4, 1, on)

    private fun fixedRaw(): ByteArray {
        raw.set(5, raw.sumBytes(0, 5))
        return raw
    }

    fun send(tx: IrSend) = ArgoCommon.send(tx, fixedRaw(), LENGTH, footer = true)

    fun hex(): String = fixedRaw().hex(LENGTH)

    companion object {
        const val PREAMBLE = 0b1011
        const val POSTFIX_AC_CONTROL = 0b110000
        private const val LENGTH = 6

        /** IRac::argoWrem3_ACCommand() without iFeel, night, eco, max or filter, light on. */
        fun irac(
            i: StdIn,
            tx: IrSend,
        ): String {
            val ac = ArgoWrem3Ac()
            ac.setPower(i.power)
            ac.setMode(ArgoCommon.convertMode(i.mode))
            ac.setTemp(i.degrees)
            ac.setiFeel(false)
            ac.setFan(ArgoCommon.convertFan(i.fan))
            ac.setFlap(ArgoCommon.convertSwingV(i.swingv))
            ac.setNight(false)
            ac.setEco(false)
            ac.setMax(false)
            ac.setFilter(false)
            ac.setLight(true)
            ac.send(tx)
            return ac.hex()
        }
    }
}
