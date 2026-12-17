// SPDX-License-Identifier: LGPL-2.1-only
package app.airremote.ircodec

import app.airremote.ircodec.catalog.Catalog
import app.airremote.ircodec.table.SmartIr
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PublicApiTest {
    /** Protocol encoders; SmartIR tables are checked in SmartIrTest. */
    private val allEncoders = Catalog.protocolEncoders.toList()

    @Test
    fun `every encoder produces a transmittable frame for every supported state`() {
        allEncoders.forEach { encoder ->
            val caps = encoder.capabilities
            for (mode in caps.modes) {
                for (fan in caps.fanSpeeds) {
                    for (vane in caps.vanes) {
                        for (temp in caps.minTemperatureC..caps.maxTemperatureC) {
                            val frame = encoder.encode(AcState(true, mode, temp, fan, vane))
                            assertEquals(1, frame.pattern.size % 2, "${encoder.id} must end on a mark")
                            assertTrue(frame.carrierHz in 30_000..60_000)
                            // AOSP rejects patterns longer than about 2 s.
                            assertTrue(frame.durationMicros < 2_000_000, "${encoder.id} frame too long")
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `state changes change the frame`() {
        allEncoders.forEach { encoder ->
            val caps = encoder.capabilities
            val base =
                AcState(
                    power = true,
                    mode = Mode.COOL,
                    temperatureC = 25,
                    fan = caps.fanSpeeds.first(),
                    vane = caps.vanes.first(),
                )
            val frame = encoder.encode(base)
            assertNotEquals(frame, encoder.encode(base.copy(power = false)), encoder.id)
            assertNotEquals(frame, encoder.encode(base.copy(temperatureC = 26)), encoder.id)
            assertNotEquals(frame, encoder.encode(base.copy(mode = Mode.HEAT)), encoder.id)
            caps.fanSpeeds.drop(1).forEach { fan ->
                assertNotEquals(frame, encoder.encode(base.copy(fan = fan)), "${encoder.id} $fan")
            }
            caps.vanes.drop(1).forEach { vane ->
                assertNotEquals(frame, encoder.encode(base.copy(vane = vane)), "${encoder.id} $vane")
            }
            assertEquals(frame, encoder.encode(base.copy()), encoder.id)
        }
    }

    @Test
    fun `catalog ids are unique and resolvable`() {
        val ids = Catalog.allEncoders.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(87, allEncoders.size, "6 Daikin encoders and 81 IRac code sets")
        assertEquals(87 + SmartIr.encoders.size, ids.size, "protocol encoders and SmartIR tables")
        ids.forEach { assertNotNull(Catalog.encoder(it)) }
        assertNull(Catalog.encoder("nope"))
        assertNotNull(Catalog.brand("daikin"))
        val brandIds = Catalog.brands.map { it.id }
        assertEquals(brandIds.size, brandIds.toSet().size)
        assertEquals(Catalog.brands.sortedBy { it.name.lowercase() }, Catalog.brands, "brands are alphabetical")
        Catalog.brands.forEach { brand ->
            brand.autoDetectOrder.forEach { assertEquals(it, Catalog.encoder(it.id), "${brand.id} ${it.id}") }
        }
        val used = Catalog.brands.flatMap { b -> b.autoDetectOrder.map { it.id } }.toSet()
        assertEquals(ids.toSet(), used, "every code set belongs to at least one brand")
    }

    @Test
    fun `IrFrame is immutable and validated`() {
        val source = intArrayOf(100, 200, 300)
        val frame = IrFrame(38_000, source)
        source[0] = 999
        frame.pattern[1] = 999
        assertEquals(listOf(100, 200, 300), frame.pattern.toList())
        assertEquals(600L, frame.durationMicros)
        assertThrows<IllegalArgumentException> { IrFrame(38_000, intArrayOf(100, 200)) }
        assertThrows<IllegalArgumentException> { IrFrame(38_000, intArrayOf()) }
        assertThrows<IllegalArgumentException> { IrFrame(0, intArrayOf(100)) }
        assertThrows<IllegalArgumentException> { IrFrame(38_000, intArrayOf(100, 0, 100)) }
    }

    @Test
    fun `capabilities clamp temperatures`() {
        val caps =
            Catalog.brands
                .first()
                .autoDetectOrder
                .first()
                .capabilities
        assertEquals(caps.minTemperatureC, caps.clampTemperature(-5))
        assertEquals(caps.maxTemperatureC, caps.clampTemperature(99))
        assertEquals(24, caps.clampTemperature(24))
    }
}
