package app.pakka.dock

import app.pakka.core.audio.BeepEvent

/** Where the runner hears the AC's beeps: the mic and the beep detector (plan 1 C8), or the virtual AC (A20). */
interface BeepSource {
    /** Beeps whose onset falls in [afterNs, afterNs + windowMs] on the monotonic clock. Returns at the latest when the window ends. */
    suspend fun beeps(afterNs: Long, windowMs: Long): List<BeepEvent>

    /** Called just before a transmit, so a mic source can open its window and settle its noise floor first. */
    suspend fun arm() {}
}
