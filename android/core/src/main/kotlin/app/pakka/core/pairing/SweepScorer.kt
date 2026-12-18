package app.pakka.core.pairing

/** Which candidates had at least one beep start in their window (FR-PAIR-3). */
object SweepScorer {
    /**
     * [ends] are frame end times and [beepsNs] beep onsets, both monotonic ns. A beep counts for a candidate if it
     * starts within [end + fromMs − slackMs, end + toMs + slackMs]. O(H log B): the beeps are sorted once and each
     * window is a binary search. Several beeps in one window are still one hit.
     */
    fun score(ends: Map<String, Long>, beepsNs: List<Long>, w: Window): Map<String, Boolean> {
        val sorted = beepsNs.sorted()
        val lo = (w.fromMs - w.slackMs) * 1_000_000L
        val hi = (w.toMs + w.slackMs) * 1_000_000L
        return ends.mapValues { (_, end) ->
            val i = firstAtLeast(sorted, end + lo)
            i < sorted.size && sorted[i] <= end + hi
        }
    }

    private fun firstAtLeast(a: List<Long>, x: Long): Int {
        var l = 0
        var r = a.size
        while (l < r) {
            val m = (l + r) ushr 1
            if (a[m] < x) l = m + 1 else r = m
        }
        return l
    }
}
