package app.pakka.ir

/** The phone's IR emitter, behind an interface so [AndroidIrPort] can be tested on the JVM. Wraps `ConsumerIrManager`. */
interface IrHal {
    fun hasEmitter(): Boolean

    /** Empty when the emitter reports none, or on error (`getCarrierFrequencies()` can return null). */
    fun carrierRanges(): List<IntRange>

    /** Blocks until the pattern is sent (on LIRC phones; others may return earlier). Throws as `ConsumerIrManager` does. */
    fun transmit(hz: Int, pattern: IntArray)
}
