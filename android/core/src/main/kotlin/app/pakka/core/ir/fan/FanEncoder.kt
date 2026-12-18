package app.pakka.core.ir.fan

import app.pakka.core.ir.IrPattern
import app.pakka.core.ir.tv.Nec

/** A fan remote (FR-FAN-1): speed keys and a power key. */
interface FanEncoder {
    val id: String

    /** Speeds 1..[levels]. */
    val levels: Int

    fun speed(level: Int): IrPattern

    /** The power key. A toggle on every fan so far, so it is never sent by a routine or retried. */
    fun power(): IrPattern
}

/** A fan whose remote sends one NEC address and an 8-bit command per key. */
internal class NecFan(
    override val id: String,
    private val address: Int,
    private val speeds: List<Int>,
    private val powerKey: Int,
) : FanEncoder {
    override val levels: Int get() = speeds.size

    override fun speed(level: Int): IrPattern {
        require(level in 1..levels) { "$id: speed $level is not 1..$levels" }
        return Nec.frame(Nec.encode(address, speeds[level - 1]))
    }

    override fun power(): IrPattern = Nec.frame(Nec.encode(address, powerKey))
}

/**
 * Atomberg BLDC fans: extended NEC, address 0xF300; speeds 1–5 and power from research 02 §2.5 (power treated as a
 * toggle). The codes come from public captures; each still has to be confirmed on a real fan.
 */
val AtombergFan: FanEncoder = NecFan(
    id = "ATOMBERG_FAN",
    address = 0xF300,
    speeds = listOf(0x8B, 0x90, 0x8A, 0x93, 0x88),
    powerKey = 0x91,
)

object FanEncoders {
    val all: List<FanEncoder> = listOf(AtombergFan)

    fun byId(id: String): FanEncoder = requireNotNull(all.firstOrNull { it.id == id }) { "unknown fan encoder $id" }
}
