package app.pakka.core.input

/**
 * The yes window after a read-back or question (FR-NLU-5, D-07): a yes tap by [lengthMs] after [openedAtMs]
 * (the end of the read-back) runs the plan; silence until then cancels quietly. 10 s (owner, 19 Dec): a press during
 * the read-back no longer counts (D2), so the window starts later than it used to and needs the extra time.
 */
class ConfirmWindow(val openedAtMs: Long, val lengthMs: Long = 10_000) {
    val deadlineMs: Long get() = openedAtMs + lengthMs

    /**
     * [tapAtMs] is the time of a tap the dock read as YES (TapMeaning), a tap after the read-back ended (D2); null if
     * none. A stamp from before [openedAtMs] is never a yes. Returns true for yes, false once the window has passed
     * with no yes, null while it is still open.
     */
    fun answer(tapAtMs: Long?, nowMs: Long): Boolean? = when {
        tapAtMs != null && tapAtMs >= openedAtMs && tapAtMs <= deadlineMs -> true
        nowMs > deadlineMs -> false
        else -> null
    }
}
