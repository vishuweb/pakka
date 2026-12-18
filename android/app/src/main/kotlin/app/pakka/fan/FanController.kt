package app.pakka.fan

import app.pakka.core.ir.IrPattern
import app.pakka.core.ir.fan.FanEncoder

/**
 * FR-FAN-1 and -2. Each command takes one rate-limit slot ([acquire]). The result is SENT: a fan is confirmed only by
 * a beep learned at setup, and no fan beep is learned yet.
 */
class FanController(
    private val acquire: () -> Boolean,
    private val transmit: suspend (IrPattern) -> Boolean,
) {
    /** True when the code went out. */
    suspend fun speed(fan: FanEncoder, level: Int): Boolean = acquire() && transmit(fan.speed(level.coerceIn(1, fan.levels)))

    /**
     * On sends [lastLevel]'s speed code, not the power key: the power key is a toggle, and a speed key is safe to
     * repeat. Off has only the power key, so it goes once, after the yes, and is never retried.
     */
    suspend fun power(fan: FanEncoder, on: Boolean, lastLevel: Int): Boolean =
        if (on) speed(fan, lastLevel) else acquire() && transmit(fan.power())

    companion object {
        /** The speed "fan on" uses before any speed has been set. */
        const val DEFAULT_LEVEL = 3
    }
}
