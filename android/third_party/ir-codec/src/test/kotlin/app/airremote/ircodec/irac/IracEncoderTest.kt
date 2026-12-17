// SPDX-License-Identifier: LGPL-2.1-only
package app.airremote.ircodec.irac

import app.airremote.ircodec.AcState
import app.airremote.ircodec.FanSpeed
import app.airremote.ircodec.Mode
import app.airremote.ircodec.VerticalVane
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.fail

class IracEncoderTest {
    private val encoders = IracRegistry.encoders.values.sortedBy { it.id }

    /**
     * The probed capabilities of every code set, reviewed in `irac-capabilities.txt`. On a change,
     * copy `build/irac-capabilities.txt` over the resource after checking the difference.
     */
    @Test
    fun `capabilities match the reviewed list`() {
        val actual =
            buildString {
                appendLine("# id | temperatures | modes | modes without temperature | fan speeds | vanes")
                encoders.forEach { e ->
                    val c = e.capabilities
                    appendLine(
                        listOf(
                            e.id,
                            "${c.minTemperatureC}-${c.maxTemperatureC}",
                            c.modes.joinToString(","),
                            c.modesWithoutTemperature.sorted().joinToString(","),
                            c.fanSpeeds.joinToString(","),
                            c.vanes.joinToString(","),
                        ).joinToString(" | "),
                    )
                }
            }
        val expected = javaClass.getResource("/irac-capabilities.txt")?.readText()?.replace("\r\n", "\n")
        if (expected != actual) {
            val out = File("build/irac-capabilities.txt")
            out.writeText(actual)
            fail(
                "Capabilities changed; review ${out.absolutePath} and copy it to src/test/resources/irac-capabilities.txt",
            )
        }
    }

    @Test
    fun `every offered setting changes the transmission`() {
        encoders.forEach { e ->
            val c = e.capabilities
            val base = AcState(true, Mode.COOL, 25, c.fanSpeeds.first(), c.vanes.first())
            val frame = e.encode(base)
            c.fanSpeeds.drop(1).forEach { assertNotEquals(frame, e.encode(base.copy(fan = it)), "${e.id} $it") }
            c.vanes.drop(1).forEach { assertNotEquals(frame, e.encode(base.copy(vane = it)), "${e.id} $it") }
            c.modes.drop(1).forEach { mode ->
                val inMode =
                    c.modes.associateWith { m ->
                        (18..30).map { e.encode(base.copy(mode = m, temperatureC = it)) }
                    }
                c.modes.filter { it != mode }.forEach { other ->
                    assertNotEquals(inMode[other], inMode[mode], "${e.id} $mode vs $other")
                }
            }
            (c.minTemperatureC until c.maxTemperatureC).forEach { t ->
                assertNotEquals(
                    e.encode(base.copy(temperatureC = t)),
                    e.encode(base.copy(temperatureC = t + 1)),
                    "${e.id} ${t}C",
                )
            }
        }
    }

    @Test
    fun `power toggles only fire when power changes`() {
        val daikin64 = IracRegistry.encoders.getValue("daikin64")
        val on =
            AcState(power = true, mode = Mode.COOL, temperatureC = 25, fan = FanSpeed.AUTO, vane = VerticalVane.STOP)
        val warmer = on.copy(temperatureC = 26)
        // Turning on from off sends the toggle; changing the temperature while on does not.
        val turnOn = daikin64.encode(on, on.copy(power = false))
        val change = daikin64.encode(warmer, on)
        assertNotEquals(turnOn, daikin64.encode(on, on), "toggle only when power changes")
        assertEquals(daikin64.encode(warmer.copy(power = false), null), change, "no toggle while staying on")
        // Without a previous state, "on" is sent as a toggle (IRac behaviour).
        assertEquals(turnOn, daikin64.encode(on, null))
    }

    @Test
    fun `swing toggles only fire when swing changes`() {
        val coolix = IracRegistry.encoders.getValue("coolix")
        val swing =
            AcState(power = true, mode = Mode.COOL, temperatureC = 24, fan = FanSpeed.AUTO, vane = VerticalVane.SWING)
        val stop = swing.copy(vane = VerticalVane.STOP)
        assertEquals(coolix.encode(stop, stop), coolix.encode(swing, swing), "unchanged swing sends no toggle")
        assertEquals(coolix.encode(swing, stop), coolix.encode(stop, swing), "a change either way sends the toggle")
        assertNotEquals(coolix.encode(swing, swing), coolix.encode(swing, stop))
    }

    @Test
    fun `Kelon sends the requested mode, not the upstream heat`() {
        val kelon = IracRegistry.encoders.getValue("kelon")
        val cool =
            AcState(power = true, mode = Mode.COOL, temperatureC = 25, fan = FanSpeed.AUTO, vane = VerticalVane.STOP)
        val tx = IrSend()
        val state = KelonAc.irac(StdIn(true, StdMode.COOL, 25, StdFan.AUTO, StdSwingV.OFF), tx, upstream = false)
        assertEquals(KelonAc.MODE_COOL, (java.lang.Long.parseUnsignedLong(state, 16) ushr 24).toInt() and 0b111)
        assertEquals(tx.toFrame(), kelon.encode(cool))
        assertEquals(
            listOf(Mode.HEAT, Mode.COOL, Mode.DRY, Mode.FAN, Mode.AUTO).toSet(),
            kelon.capabilities.modes.toSet(),
        )
    }

    @Test
    fun `ids are stable and unique`() {
        assertEquals(81, encoders.size)
        assertEquals("gree-yaw1f", IracRegistry.idOf("GREE-YAW1F"))
        assertEquals("panasonic-ac-nke", IracRegistry.idOf("PANASONIC_AC-NKE"))
        assertEquals(encoders.size, encoders.map { it.id }.toSet().size)
    }
}
