// SPDX-License-Identifier: LGPL-2.1-only
package app.airremote.ircodec.irac

import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Compares every IRac-driven port with vectors produced by the original IRremoteESP8266 C++ code
 * (tools/test-vectors/gen_irac_vectors.cpp): the protocol state after IRac ran, the carrier, and
 * every recorded mark and space (by count and FNV-1a hash, and in full for a sample of lines).
 */
class IracVectorTest {
    private data class Vector(
        val line: Int,
        val variant: Int,
        val input: StdIn,
        val stateHex: String,
        val freqs: String,
        val count: Int,
        val hash: Long,
        val timings: List<Long>?,
    )

    private val directory: File by lazy {
        File(checkNotNull(javaClass.getResource("/vectors/irac")) { "missing vectors" }.toURI())
    }

    private fun load(name: String): List<Vector> =
        GZIPInputStream(File(directory, "$name.txt.gz").inputStream()).bufferedReader().useLines { lines ->
            lines
                .mapIndexedNotNull { index, line ->
                    if (line.startsWith("#")) return@mapIndexedNotNull null
                    val f = line.split('|')
                    check(f.size == 11) { "$name: bad vector at line ${index + 1}" }
                    val variant = f[0].toInt()
                    val base =
                        StdIn(
                            power = f[1] == "1",
                            mode = StdMode.of(f[2].toInt()),
                            degrees = f[3].toInt(),
                            fan = StdFan.of(f[4].toInt()),
                            swingv = StdSwingV.of(f[5].toInt()),
                        )
                    Vector(
                        line = index + 1,
                        variant = variant,
                        input = withVariant(name, variant, base),
                        stateHex = f[6],
                        freqs = f[7],
                        count = f[8].toInt(),
                        hash = java.lang.Long.parseUnsignedLong(f[9], 16),
                        timings = if (f[10] == "-") null else f[10].split(',').map(String::toLong),
                    )
                }.toList()
        }

    /** Mirrors the `variant` encoding of each registration in gen_irac_vectors.cpp. */
    private fun withVariant(
        name: String,
        variant: Int,
        base: StdIn,
    ): StdIn =
        when {
            name.startsWith("LG-") -> {
                base.copy(prevSwingv = SWINGV[variant])
            }

            name == "SAMSUNG_AC" -> {
                base.copy(prevPower = variant == 0)
            }

            name.startsWith("SHARP_AC-") -> {
                base.copy(prevPower = variant and 1 == 0, prevSwingv = SWINGV[variant / 2])
            }

            name.startsWith("HITACHI_AC1-") -> {
                base.copy(
                    powerToggle = variant and 1 == 1,
                    swingToggle =
                        variant and 2 == 2,
                )
            }

            else -> {
                base.also { check(variant == 0) }
            }
        }

    @Test
    fun `every vector file has a port and every port has vectors`() {
        val files =
            directory
                .list()
                .orEmpty()
                .map { it.removeSuffix(".txt.gz") }
                .toSortedSet()
        assertEquals(files, IracRegistry.codeSets.keys.toSortedSet())
    }

    @TestFactory
    fun `ports match IRremoteESP8266`(): List<DynamicTest> =
        IracRegistry.codeSets.map { (name, run) ->
            DynamicTest.dynamicTest(name) {
                val vectors = load(name)
                assertTrue(vectors.size >= 1500, "$name has only ${vectors.size} vectors")
                vectors.forEach { v ->
                    val tx = IrSend()
                    val state = run(v.input, tx)
                    val where = "$name line ${v.line}: ${v.input}"
                    assertEquals(v.stateHex, state, "state, $where")
                    if (v.timings != null) assertEquals(v.timings, tx.recorded().toList(), "timings, $where")
                    assertEquals(v.freqs, tx.frequencies().joinToString("/"), "carrier, $where")
                    assertEquals(v.count to v.hash, tx.fingerprint(), "timings, $where")
                }
            }
        }

    private companion object {
        val SWINGV = listOf(StdSwingV.OFF, StdSwingV.AUTO, StdSwingV.HIGHEST, StdSwingV.MIDDLE, StdSwingV.LOWEST)
    }
}
