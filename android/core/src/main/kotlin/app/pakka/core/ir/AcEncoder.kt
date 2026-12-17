package app.pakka.core.ir

import app.pakka.core.model.AcField
import app.pakka.core.model.AcState

/** One AC protocol: turns a full state into one IR transmission. */
interface AcEncoder {
    val id: String
    val carrierHz: Int

    /** True if power is a "press this button" toggle: such a family is never swept or sent blind. */
    val isToggle: Boolean

    /** The state fields this protocol can carry. */
    val supports: Set<AcField>

    /** Length of the comfort-state frame, rounded up to whole milliseconds. */
    val frameMs: Int

    /** A frame that turns the AC off whatever its state, or null if the family has none. */
    val discreteOff: IrPattern?

    fun encode(state: AcState): IrPattern
}
