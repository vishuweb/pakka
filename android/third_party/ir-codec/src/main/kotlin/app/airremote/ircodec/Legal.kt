// SPDX-License-Identifier: LGPL-2.1-only
package app.airremote.ircodec

/** The library's notices, as shipped inside it, for an app's licence screen. */
object Legal {
    /** Attribution for IRremoteESP8266 and SmartIR, with the MIT License text. */
    val notice: String by lazy { read("NOTICE") }

    /** The GNU Lesser General Public License v2.1 this library is under. */
    val license: String by lazy { read("LICENSE") }

    private fun read(name: String): String {
        val path = "/app/airremote/ircodec/legal/$name"
        val stream = checkNotNull(Legal::class.java.getResourceAsStream(path)) { "missing $path" }
        return stream.use { it.readBytes().decodeToString() }
    }
}
