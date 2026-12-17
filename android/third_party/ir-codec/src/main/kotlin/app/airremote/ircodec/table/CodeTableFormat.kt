// SPDX-License-Identifier: LGPL-2.1-only
package app.airremote.ircodec.table

import app.airremote.ircodec.FanSpeed
import app.airremote.ircodec.Mode
import app.airremote.ircodec.VerticalVane

/**
 * Text formats for code tables, stored as library resources.
 *
 * The index is small and read once; it names every table and links tables and protocol
 * encoders to brands:
 *
 * ```
 * # comment
 * source|<source>
 * table|<id>|<label>|<examples>|<origin>
 * brand|<id>|<name>|<code set>,<code set>,...
 * ```
 *
 * Each table is stored on its own (gzipped) and read only when its code set is used. A table's
 * durations come from a small alphabet, so frames are written one character per duration:
 *
 * ```
 * table|<id>|<label>|<examples>|<origin>|<carrierHz>
 * alphabet|<us>,<us>,...         at most [SYMBOLS].length durations
 * frame|<symbols>                frames numbered from 0, each stored once
 * off|<frame>
 * cell|<MODE>|<FAN>|<VANE>|<temperature or ->|<frame>
 * ```
 */
object CodeTableFormat {
    /** One character per duration in the alphabet, in alphabet order. */
    const val SYMBOLS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"

    fun writeIndex(
        set: CodeTableSet,
        header: List<String> = emptyList(),
    ): String =
        buildString {
            comments(header)
            line("source", set.source)
            set.tables.forEach { line("table", it.id, it.label, it.examples, it.origin) }
            set.brands.forEach { line("brand", it.brandId, it.brandName, it.codeSets.joinToString(",")) }
        }

    fun readIndex(text: String): CodeTableIndex {
        var source: String? = null
        val tables = mutableListOf<CodeTableInfo>()
        val brands = mutableListOf<BrandLink>()
        records(text).forEach { f ->
            when (f[0]) {
                "source" -> source = f[1]
                "table" -> tables += CodeTableInfo(f[1], f[2], f[3], f[4])
                "brand" -> brands += BrandLink(f[1], f[2], f[3].split(','))
                else -> error("unknown index line: ${f.joinToString("|")}")
            }
        }
        return CodeTableIndex(checkNotNull(source) { "no source line" }, tables, brands)
    }

    fun writeTable(
        table: CodeTable,
        header: List<String> = emptyList(),
    ): String =
        buildString {
            comments(header)
            line("table", table.id, table.label, table.examples, table.origin, table.carrierHz.toString())
            val patterns = listOf(table.off) + table.cells.values
            val alphabet = patterns.flatMap { it.toList() }.distinct().sorted()
            require(alphabet.size <= SYMBOLS.length) { "${table.id} uses ${alphabet.size} durations" }
            val symbolOf = alphabet.withIndex().associate { (i, us) -> us to SYMBOLS[i] }
            line("alphabet", alphabet.joinToString(","))
            val frames = LinkedHashMap<List<Int>, Int>()

            fun frame(pattern: IntArray): Int =
                frames.getOrPut(pattern.toList()) {
                    line("frame", pattern.map { symbolOf.getValue(it) }.joinToString(""))
                    frames.size
                }
            line("off", frame(table.off).toString())
            table.cells.forEach { (key, pattern) ->
                val index = frame(pattern)
                line(
                    "cell",
                    key.mode.name,
                    key.fan.name,
                    key.vane.name,
                    key.temperatureC?.toString() ?: "-",
                    index.toString(),
                )
            }
        }

    fun readTable(text: String): CodeTable {
        var head: List<String>? = null
        var alphabet = IntArray(0)
        val frames = mutableListOf<IntArray>()
        var off: IntArray? = null
        val cells = LinkedHashMap<TableKey, IntArray>()
        records(text).forEach { f ->
            when (f[0]) {
                "table" -> {
                    require(f.size == 6) { "bad table line" }
                    head = f
                }

                "alphabet" -> {
                    alphabet = f[1].split(',').map { it.toInt() }.toIntArray()
                }

                "frame" -> {
                    frames += IntArray(f[1].length) { alphabet[SYMBOLS.indexOf(f[1][it])] }
                }

                "off" -> {
                    off = frames[f[1].toInt()]
                }

                "cell" -> {
                    val key =
                        TableKey(
                            Mode.valueOf(f[1]),
                            FanSpeed.valueOf(f[2]),
                            VerticalVane.valueOf(f[3]),
                            f[4].takeUnless { it == "-" }?.toInt(),
                        )
                    cells[key] = frames[f[5].toInt()]
                }

                else -> {
                    error("unknown table line: ${f.joinToString("|")}")
                }
            }
        }
        val h = checkNotNull(head) { "no table line" }
        return CodeTable(h[1], h[2], h[3], h[4], h[5].toInt(), checkNotNull(off) { "${h[1]} has no off code" }, cells)
    }

    private fun records(text: String): Sequence<List<String>> =
        text.lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('|') }

    /** Text fields may not contain the separator or line breaks. */
    private fun clean(field: String) =
        field
            .replace('|', '/')
            .replace('\n', ' ')
            .replace('\r', ' ')
            .trim()

    private fun StringBuilder.comments(header: List<String>) {
        header.forEach { append("# ").append(clean(it)).append('\n') }
    }

    private fun StringBuilder.line(vararg fields: String) {
        fields.joinTo(this, "|") { clean(it) }
        append('\n')
    }
}
