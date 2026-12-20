package app.pakka.core.input

import app.pakka.core.nlu.ClarifyReason
import app.pakka.core.nlu.Validation

/**
 * D5: misses in a row. A miss is the parent speaking and no plan coming from the words ([isMiss]); [add] counts one
 * and returns how many in a row, counting again from one when the last was more than [windowMs] ago. [reset] once
 * the words or a picture give a plan.
 */
class MissCounter(val windowMs: Long = 120_000) {
    private var count = 0
    private var lastMs = 0L

    fun add(nowMs: Long): Int {
        count = if (count > 0 && nowMs - lastMs <= windowMs) count + 1 else 1
        lastMs = nowMs
        return count
    }

    fun reset() {
        count = 0
    }

    companion object {
        /**
         * No plan from the words: nothing matched and no model answer, or the model asked which device, which value,
         * or heard nothing. Out of range and not supported are answers, not misses.
         */
        fun isMiss(v: Validation?): Boolean = when (v) {
            null -> true
            is Validation.Clarify -> v.reason == ClarifyReason.DEVICE || v.reason == ClarifyReason.VALUE || v.reason == ClarifyReason.HEARD_NOTHING
            else -> false
        }
    }
}
