// SPDX-License-Identifier: LGPL-2.1-only
package app.airremote.ircodec.table

import java.util.zip.GZIPInputStream

/**
 * Code tables imported from SmartIR (https://github.com/smartHomeHub/SmartIR, MIT License,
 * Copyright (c) 2019 Vassilis Panos) by tools/smartir-import: Broadlink captures of remotes no
 * protocol encoder in this library reproduces, converted to microseconds. Captures that an
 * encoder reproduces are not stored; they only link that encoder to the capture's brand.
 *
 * The index is read on first use; each table is read only when its code set is first encoded.
 */
object SmartIr {
    /** Resource directory the import tool writes; see tools/smartir-import. */
    const val RESOURCES = "/app/airremote/ircodec/table/smartir"

    val index: CodeTableIndex by lazy { CodeTableFormat.readIndex(read("$RESOURCES/index.txt", gzipped = false)) }

    val encoders: List<TableEncoder> by lazy { index.tables.map { info -> TableEncoder(info) { load(info.id) } } }

    /** Reads table [id] from the library resources. */
    fun load(id: String): CodeTable = CodeTableFormat.readTable(read("$RESOURCES/$id.txt.gz", gzipped = true))

    private fun read(
        path: String,
        gzipped: Boolean,
    ): String {
        val stream = checkNotNull(SmartIr::class.java.getResourceAsStream(path)) { "missing resource $path" }
        return (if (gzipped) GZIPInputStream(stream) else stream).use { it.readBytes().decodeToString() }
    }
}
