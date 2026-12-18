package app.pakka.core.privacy

/**
 * FR-PRIV-1: what one action used, for the receipt rail ("mic 4 s · 1 frame deleted · nothing sent").
 * Mic time is rounded up, so the receipt never says less than the mic was open.
 */
class Receipt {
    private var micMsTotal = 0L

    /** Camera frames read in memory and released. */
    var frames = 0
        private set

    /** Camera frames kept for the eval build's consented test set (A18); never in the release build. */
    var framesSaved = 0
        private set

    var networkSends = 0
        private set

    val micSeconds: Long get() = (micMsTotal + 999) / 1000

    fun micMs(ms: Long) {
        require(ms >= 0) { "mic time can't be negative" }
        micMsTotal += ms
    }

    /** One camera frame read in memory and released. */
    fun frame() = frames(1)

    /** [read] camera frames, of which [saved] were kept for the test set and the rest released. */
    fun frames(read: Int, saved: Int = 0) {
        require(read >= 0 && saved in 0..read) { "frames $read, saved $saved" }
        frames += read - saved
        framesSaved += saved
    }

    /** [network] true: something left the phone (an alert). False: a local send such as IR, which the receipt doesn't count. */
    fun sent(network: Boolean) {
        if (network) networkSends++
    }

    fun line(): String {
        val f = (if (frames == 1) "1 frame deleted" else "$frames frames deleted") + if (framesSaved > 0) ", $framesSaved saved" else ""
        val s = when (networkSends) {
            0 -> "nothing sent"
            1 -> "1 alert sent"
            else -> "$networkSends alerts sent"
        }
        return "mic $micSeconds s · $f · $s"
    }
}
