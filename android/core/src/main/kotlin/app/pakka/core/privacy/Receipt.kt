package app.pakka.core.privacy

/**
 * FR-PRIV-1: what one action used, for the receipt rail ("mic 4 s · 1 frame deleted · nothing sent").
 * Mic time is rounded up, so the receipt never says less than the mic was open.
 */
class Receipt {
    private var micMsTotal = 0L

    var frames = 0
        private set

    var networkSends = 0
        private set

    val micSeconds: Long get() = (micMsTotal + 999) / 1000

    fun micMs(ms: Long) {
        require(ms >= 0) { "mic time can't be negative" }
        micMsTotal += ms
    }

    /** One camera frame read in memory and released. */
    fun frame() {
        frames++
    }

    /** [network] true: something left the phone (an alert). False: a local send such as IR, which the receipt doesn't count. */
    fun sent(network: Boolean) {
        if (network) networkSends++
    }

    fun line(): String {
        val f = if (frames == 1) "1 frame deleted" else "$frames frames deleted"
        val s = when (networkSends) {
            0 -> "nothing sent"
            1 -> "1 alert sent"
            else -> "$networkSends alerts sent"
        }
        return "mic $micSeconds s · $f · $s"
    }
}
