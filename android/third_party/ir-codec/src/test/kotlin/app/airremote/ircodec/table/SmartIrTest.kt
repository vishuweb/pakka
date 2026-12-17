// SPDX-License-Identifier: LGPL-2.1-only
package app.airremote.ircodec.table

import app.airremote.ircodec.AcState
import app.airremote.ircodec.catalog.BrandBasis
import app.airremote.ircodec.catalog.Catalog
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Checks every SmartIR table shipped in the library resources. */
class SmartIrTest {
    private val encoders = SmartIr.encoders

    @Test
    fun `every indexed table loads and plays every setting it offers`() {
        assertTrue(encoders.size > 200, "expected the SmartIR import, got ${encoders.size} tables")
        encoders.forEach { encoder ->
            val table = encoder.table
            assertEquals(encoder.info, table.info)
            assertTrue(table.id.startsWith("smartir-"))
            val caps = encoder.capabilities
            // Each stored code is played back unchanged.
            table.cells.forEach { (key, pattern) ->
                val state = AcState(true, key.mode, key.temperatureC ?: caps.minTemperatureC, key.fan, key.vane)
                val sent = encoder.encode(state).pattern
                if (encoder.cellFor(state) == key) assertTrue(sent.contentEquals(pattern), "${table.id} $key")
            }
            assertTrue(encoder.encode(AcState(power = false)).pattern.contentEquals(table.off))
            for (mode in caps.modes) {
                for (fan in caps.fanSpeeds) {
                    for (vane in caps.vanes) {
                        for (temp in caps.minTemperatureC..caps.maxTemperatureC) {
                            val frame = encoder.encode(AcState(true, mode, temp, fan, vane))
                            assertEquals(1, frame.pattern.size % 2)
                            assertTrue(frame.durationMicros <= 2_000_000, "${table.id} frame too long")
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `every table belongs to a brand and links resolve`() {
        val linked =
            SmartIr.index.brands
                .flatMap { it.codeSets }
                .toSet()
        encoders.forEach { assertTrue(it.id in linked, "${it.id} has no brand") }
        linked.forEach { assertEquals(it, Catalog.encoder(it)?.id, "unknown code set $it") }
    }

    @Test
    fun `documented brands keep their own code sets first`() {
        Catalog.documentedBrands.forEach { documented ->
            val merged = checkNotNull(Catalog.brand(documented.id))
            val own = documented.autoDetectOrder
            if (documented.basis == BrandBasis.DOCUMENTED) {
                assertEquals(own, merged.autoDetectOrder.take(own.size), documented.id)
            } else {
                // Captures from the brand's own remotes go before common OEM guesses.
                assertEquals(own, merged.autoDetectOrder.filter { it in own }, documented.id)
            }
        }
    }

    @Test
    fun `brands with only OEM guesses gain their captures`() {
        val casper = checkNotNull(Catalog.brand("casper"))
        assertTrue(
            casper.autoDetectOrder
                .first()
                .id
                .startsWith("smartir-"),
        )
        assertEquals(BrandBasis.DOCUMENTED, casper.basis)
    }
}
