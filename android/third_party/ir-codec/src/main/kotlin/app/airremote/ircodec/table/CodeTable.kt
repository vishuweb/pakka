// SPDX-License-Identifier: LGPL-2.1-only
package app.airremote.ircodec.table

import app.airremote.ircodec.FanSpeed
import app.airremote.ircodec.Mode
import app.airremote.ircodec.VerticalVane

/** One cell of a [CodeTable]. [temperatureC] is null for modes whose codes carry no temperature. */
data class TableKey(
    val mode: Mode,
    val fan: FanSpeed,
    val vane: VerticalVane,
    val temperatureC: Int?,
)

/**
 * Raw codes captured from a real remote, one per combination of settings, for units no protocol
 * encoder covers. Timings are mark/space durations in microseconds, starting and ending with a
 * mark, already converted from the capture format when the table was generated.
 */
class CodeTable(
    /** Stable code set id persisted with saved air conditioners, e.g. "smartir-1000". */
    val id: String,
    /** Short label shown to the user: the first remote or unit model the capture lists. */
    val label: String,
    /** Units or remotes the capture lists. */
    val examples: String,
    /** Where the codes come from, e.g. "SmartIR codes/climate/1000.json". */
    val origin: String,
    val carrierHz: Int,
    val off: IntArray,
    val cells: Map<TableKey, IntArray>,
) {
    init {
        require(id.isNotBlank() && carrierHz > 0)
        require(cells.isNotEmpty()) { "$id has no codes" }
        (cells.values + listOf(off)).forEach { pattern ->
            require(pattern.size % 2 == 1 && pattern.all { it > 0 }) { "$id has a malformed pattern" }
        }
    }

    override fun equals(other: Any?): Boolean =
        other is CodeTable &&
            other.id == id &&
            other.label == label &&
            other.examples == examples &&
            other.origin == origin &&
            other.carrierHz == carrierHz &&
            other.off.contentEquals(off) &&
            other.cells.keys == cells.keys &&
            cells.all { (key, pattern) -> other.cells.getValue(key).contentEquals(pattern) }

    override fun hashCode(): Int = id.hashCode()

    val info: CodeTableInfo get() = CodeTableInfo(id, label, examples, origin)

    override fun toString(): String = "CodeTable($id, ${cells.size} codes)"
}

/** What the index says about a table, without its codes. */
data class CodeTableInfo(
    val id: String,
    val label: String,
    val examples: String,
    val origin: String,
)

/** The index of an import: every table without its codes, and the brand links. */
data class CodeTableIndex(
    val source: String,
    val tables: List<CodeTableInfo>,
    val brands: List<BrandLink>,
)

/** Code sets a source assigns to a brand, in the order detection should try them. */
data class BrandLink(
    val brandId: String,
    val brandName: String,
    /** Encoder ids of protocol code sets or ids of [CodeTable]s. */
    val codeSets: List<String>,
)

/** Everything one import produced: the tables and how they attach to brands. */
data class CodeTableSet(
    /** Identifies the imported source, e.g. the SmartIR commit. */
    val source: String,
    val tables: List<CodeTable>,
    val brands: List<BrandLink>,
)
