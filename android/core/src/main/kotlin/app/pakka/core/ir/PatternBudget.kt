package app.pakka.core.ir

object PatternBudget {
    /**
     * The first failing rule wins, in this order:
     * "empty", "even_length", "non_positive", "too_many_entries", "carrier", "too_long".
     * Returns null when the pattern is acceptable.
     */
    fun check(p: IrPattern, carrierRanges: List<IntRange>, capUs: Long, maxEntries: Int = 1023): String? {
        val t = p.timingsUs
        if (t.isEmpty()) return "empty"
        if (t.size % 2 == 0) return "even_length"
        if (t.any { it <= 0 }) return "non_positive"
        if (t.size > maxEntries) return "too_many_entries"
        if (carrierRanges.none { p.carrierHz in it }) return "carrier"
        if (p.durationUs > capUs) return "too_long"
        return null
    }
}
