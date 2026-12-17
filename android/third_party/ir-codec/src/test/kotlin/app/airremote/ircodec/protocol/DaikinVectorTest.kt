// SPDX-License-Identifier: LGPL-2.1-only
package app.airremote.ircodec.protocol

import app.airremote.ircodec.FanSpeed
import app.airremote.ircodec.Mode
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Compares the Kotlin port byte for byte and microsecond for microsecond with vectors produced by
 * the original IRremoteESP8266 C++ code (see tools/test-vectors/generate.sh).
 */
class DaikinVectorTest {
    private data class Vector(
        val line: Int,
        val protocol: String,
        val power: Boolean,
        val mode: Mode,
        val temperatureC: Int,
        val fan: FanSpeed,
        val swingV: Boolean,
        val swingH: Boolean,
        val stateHex: String,
        val freqHz: Int,
        val timings: IntArray?,
    ) {
        override fun toString() =
            "line $line: $protocol power=$power $mode ${temperatureC}C fan=$fan swingV=$swingV swingH=$swingH"
    }

    private val vectors: List<Vector> by lazy {
        val stream = checkNotNull(javaClass.getResourceAsStream("/vectors/daikin.txt")) { "missing vectors" }
        stream.bufferedReader().readLines().mapIndexedNotNull { index, line ->
            if (line.isBlank() || line.startsWith("#")) return@mapIndexedNotNull null
            val f = line.split('|')
            check(f.size == 10) { "bad vector at line ${index + 1}" }
            Vector(
                line = index + 1,
                protocol = f[0],
                power = f[1] == "1",
                mode = Mode.valueOf(f[2]),
                temperatureC = f[3].toInt(),
                fan = if (f[4] == "AUTO") FanSpeed.AUTO else FanSpeed.entries.first { it.level == f[4].toInt() },
                swingV = f[5] == "SWING",
                swingH = f[6] == "SWING",
                stateHex = f[7],
                freqHz = f[8].toInt(),
                timings = if (f[9] == "-") null else f[9].split(',').map(String::toInt).toIntArray(),
            )
        }
    }

    private fun stateOf(v: Vector): ByteArray =
        when (v.protocol) {
            "DAIKIN" -> Daikin.state(v.power, v.mode, v.temperatureC, v.fan, v.swingV, v.swingH)
            "DAIKIN216" -> Daikin216.state(v.power, v.mode, v.temperatureC, v.fan, v.swingV, v.swingH)
            "DAIKIN152" -> Daikin152.state(v.power, v.mode, v.temperatureC, v.fan, v.swingV)
            "DAIKIN2" -> Daikin2.state(v.power, v.mode, v.temperatureC, v.fan, v.swingV)
            "DAIKIN160" -> Daikin160.state(v.power, v.mode, v.temperatureC, v.fan, v.swingV)
            "DAIKIN176" -> Daikin176.state(v.power, v.mode, v.temperatureC, v.fan, v.swingV)
            else -> error("unknown protocol ${v.protocol}")
        }

    private fun frameOf(
        protocol: String,
        raw: ByteArray,
    ) = when (protocol) {
        "DAIKIN" -> Daikin.frame(raw)
        "DAIKIN216" -> Daikin216.frame(raw)
        "DAIKIN152" -> Daikin152.frame(raw)
        "DAIKIN2" -> Daikin2.frame(raw)
        "DAIKIN160" -> Daikin160.frame(raw)
        "DAIKIN176" -> Daikin176.frame(raw)
        else -> error("unknown protocol $protocol")
    }

    @Test
    fun `vector file covers every protocol with timings`() {
        val byProtocol = vectors.groupBy { it.protocol }
        assertEquals(
            setOf("DAIKIN", "DAIKIN216", "DAIKIN152", "DAIKIN2", "DAIKIN160", "DAIKIN176"),
            byProtocol.keys,
        )
        byProtocol.forEach { (protocol, list) ->
            assertTrue(list.size >= 400, "$protocol has only ${list.size} vectors")
            assertTrue(list.count { it.timings != null } >= 15, "$protocol has too few timing vectors")
        }
    }

    @TestFactory
    fun `state bytes match IRremoteESP8266`(): List<DynamicTest> =
        vectors.groupBy { it.protocol }.map { (protocol, list) ->
            DynamicTest.dynamicTest("$protocol (${list.size} states)") {
                list.forEach { v -> assertEquals(v.stateHex, stateOf(v).toHex(), v.toString()) }
            }
        }

    @TestFactory
    fun `timings match IRremoteESP8266 without the trailing gap`(): List<DynamicTest> =
        vectors.filter { it.timings != null }.groupBy { it.protocol }.map { (protocol, list) ->
            DynamicTest.dynamicTest("$protocol (${list.size} frames)") {
                list.forEach { v ->
                    val frame = frameOf(v.protocol, stateOf(v))
                    val expected = v.timings!!.copyOf(v.timings.size - 1) // Library ends with a gap.
                    assertEquals(v.freqHz, frame.carrierHz, v.toString())
                    assertEquals(expected.toList(), frame.pattern.toList(), v.toString())
                }
            }
        }

    private fun ByteArray.toHex() = joinToString("") { "%02X".format(it.toInt() and 0xFF) }
}
