package app.pakka.core.model

/** Produced by the segment reader; consumed by verification and the app. */
sealed interface DisplayRead {
    data class Value(val tempC: Int, val margin: Float) : DisplayRead

    /** Display off or dimmed: "can't read", never "AC off". */
    data object Dark : DisplayRead

    /** Lit but not a valid 2-digit reading. */
    data object Invalid : DisplayRead
}