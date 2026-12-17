// SPDX-License-Identifier: LGPL-2.1-only
package app.airremote.ircodec

/** Operating mode of an air conditioner. */
enum class Mode { COOL, HEAT, DRY, FAN, AUTO }

/** Fan speed. [AUTO] lets the unit decide; [level] is 1-based for fixed speeds. */
enum class FanSpeed(
    val level: Int,
) {
    AUTO(0),
    SPEED_1(1),
    SPEED_2(2),
    SPEED_3(3),
    SPEED_4(4),
    SPEED_5(5),
}

/** Vertical vane (louvre) position. */
enum class VerticalVane {
    /** Vane sweeps up and down. */
    SWING,

    /** Vane stays where it is. */
    STOP,

    HIGH,
    MIDDLE,
    LOW,
}

/**
 * Complete state an A/C remote transmits. Air conditioner protocols are stateful: every frame
 * carries all of these fields, so the app keeps the last sent state and re-encodes it on each
 * button press.
 */
data class AcState(
    val power: Boolean = true,
    val mode: Mode = Mode.COOL,
    val temperatureC: Int = 25,
    val fan: FanSpeed = FanSpeed.AUTO,
    val vane: VerticalVane = VerticalVane.SWING,
)
