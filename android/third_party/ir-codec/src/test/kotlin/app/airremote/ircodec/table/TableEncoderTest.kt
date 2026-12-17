// SPDX-License-Identifier: LGPL-2.1-only
package app.airremote.ircodec.table

import app.airremote.ircodec.AcState
import app.airremote.ircodec.FanSpeed
import app.airremote.ircodec.IrFrame
import app.airremote.ircodec.Mode
import app.airremote.ircodec.VerticalVane
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TableEncoderTest {
    /** A distinct, valid pattern per number. */
    private fun p(n: Int) = intArrayOf(9000, 4500, 560 + n, 1690, 560)

    private val table =
        CodeTable(
            id = "smartir-1",
            label = "RG-1",
            examples = "RG-1, RG-2",
            origin = "test",
            carrierHz = 38_000,
            off = p(0),
            cells =
                linkedMapOf(
                    TableKey(Mode.COOL, FanSpeed.AUTO, VerticalVane.SWING, 18) to p(1),
                    TableKey(Mode.COOL, FanSpeed.AUTO, VerticalVane.SWING, 20) to p(2),
                    TableKey(Mode.COOL, FanSpeed.AUTO, VerticalVane.SWING, 24) to p(3),
                    TableKey(Mode.COOL, FanSpeed.SPEED_1, VerticalVane.SWING, 24) to p(4),
                    TableKey(Mode.COOL, FanSpeed.SPEED_3, VerticalVane.SWING, 24) to p(5),
                    TableKey(Mode.COOL, FanSpeed.AUTO, VerticalVane.STOP, 24) to p(6),
                    TableKey(Mode.HEAT, FanSpeed.AUTO, VerticalVane.SWING, 28) to p(7),
                    TableKey(Mode.FAN, FanSpeed.SPEED_1, VerticalVane.SWING, null) to p(8),
                ),
        )
    private val encoder = TableEncoder(table)

    private fun sent(state: AcState) = encoder.encode(state)

    private fun frame(n: Int) = IrFrame(38_000, p(n))

    @Test
    fun `capabilities follow the cooling codes`() {
        val caps = encoder.capabilities
        assertEquals(18, caps.minTemperatureC)
        assertEquals(24, caps.maxTemperatureC)
        assertEquals(listOf(Mode.COOL, Mode.HEAT, Mode.FAN), caps.modes)
        assertEquals(listOf(FanSpeed.AUTO, FanSpeed.SPEED_1, FanSpeed.SPEED_3), caps.fanSpeeds)
        assertEquals(listOf(VerticalVane.SWING, VerticalVane.STOP), caps.vanes)
        assertEquals(setOf(Mode.HEAT, Mode.FAN), caps.modesWithoutTemperature)
    }

    @Test
    fun `plays back the exact code`() {
        assertEquals(frame(0), sent(AcState(power = false)))
        assertEquals(frame(2), sent(AcState(true, Mode.COOL, 20, FanSpeed.AUTO, VerticalVane.SWING)))
        assertEquals(frame(5), sent(AcState(true, Mode.COOL, 24, FanSpeed.SPEED_3, VerticalVane.SWING)))
        assertEquals(frame(6), sent(AcState(true, Mode.COOL, 24, FanSpeed.AUTO, VerticalVane.STOP)))
        assertEquals(frame(8), sent(AcState(true, Mode.FAN, 25, FanSpeed.SPEED_1, VerticalVane.SWING)))
    }

    @Test
    fun `missing settings fall back to the closest code`() {
        // Closest temperature, ties to the cooler one.
        assertEquals(frame(1), sent(AcState(true, Mode.COOL, 19, FanSpeed.AUTO, VerticalVane.SWING)))
        assertEquals(frame(2), sent(AcState(true, Mode.COOL, 22, FanSpeed.AUTO, VerticalVane.SWING)))
        assertEquals(frame(3), sent(AcState(true, Mode.COOL, 30, FanSpeed.AUTO, VerticalVane.SWING)))
        // Closest fan speed, ties to the slower one.
        assertEquals(frame(4), sent(AcState(true, Mode.COOL, 24, FanSpeed.SPEED_2, VerticalVane.SWING)))
        assertEquals(frame(5), sent(AcState(true, Mode.COOL, 24, FanSpeed.SPEED_5, VerticalVane.SWING)))
        // Vane the fan speed lacks: swing.
        assertEquals(frame(4), sent(AcState(true, Mode.COOL, 24, FanSpeed.SPEED_1, VerticalVane.LOW)))
        // Mode the table lacks: cooling; a mode with one temperature ignores the setting.
        assertEquals(frame(3), sent(AcState(true, Mode.DRY, 24, FanSpeed.AUTO, VerticalVane.SWING)))
        assertEquals(frame(7), sent(AcState(true, Mode.HEAT, 16, FanSpeed.SPEED_3, VerticalVane.STOP)))
    }

    @Test
    fun `format round-trips tables and the index`() {
        val set =
            CodeTableSet(
                "test@1",
                listOf(table),
                listOf(BrandLink("acme", "Acme | Co", listOf("smartir-1", "coolix"))),
            )
        val text = CodeTableFormat.writeTable(table, listOf("header"))
        assertEquals(table, CodeTableFormat.readTable(text))
        // Identical codes are stored once.
        assertEquals(9, text.lines().count { it.startsWith("frame|") })
        val index = CodeTableFormat.readIndex(CodeTableFormat.writeIndex(set))
        assertEquals("test@1", index.source)
        assertEquals(listOf(table.info), index.tables)
        assertEquals(listOf(BrandLink("acme", "Acme / Co", listOf("smartir-1", "coolix"))), index.brands)
    }

    @Test
    fun `a lazily loaded table must be the one indexed`() {
        val wrong = TableEncoder(table.info.copy(id = "smartir-2")) { table }
        assertFailsWith<IllegalStateException> { wrong.encode(AcState()) }
    }
}
