// SPDX-License-Identifier: LGPL-2.1-only
package app.airremote.ircodec

/** What a code set can express. The UI only offers values listed here. */
data class AcCapabilities(
    val minTemperatureC: Int,
    val maxTemperatureC: Int,
    val modes: List<Mode>,
    val fanSpeeds: List<FanSpeed>,
    val vanes: List<VerticalVane>,
    /** Modes whose temperature setting has no effect on the unit (shown as "--"). */
    val modesWithoutTemperature: Set<Mode> = setOf(Mode.FAN),
) {
    init {
        require(minTemperatureC <= maxTemperatureC)
        require(modes.isNotEmpty() && fanSpeeds.isNotEmpty() && vanes.isNotEmpty())
    }

    fun clampTemperature(celsius: Int): Int = celsius.coerceIn(minTemperatureC, maxTemperatureC)
}

/** Turns a full [AcState] into an [IrFrame] for one specific protocol or code table. */
interface AcEncoder {
    /** Stable identifier persisted with each saved air conditioner. Never rename. */
    val id: String

    val capabilities: AcCapabilities

    fun encode(state: AcState): IrFrame

    /**
     * Encodes [state] knowing what was last sent. Protocols whose remotes send some settings as
     * "press this button" toggles (power on some Daikin, Panasonic, Whirlpool and Airwell units,
     * swing on Midea and Coolix units) only toggle when the setting changes from [previous],
     * exactly like IRremoteESP8266's `IRac::sendAc(desired, prev)`. Without a previous state the
     * toggle is sent whenever the setting is on.
     */
    fun encode(
        state: AcState,
        previous: AcState?,
    ): IrFrame = encode(state)
}
