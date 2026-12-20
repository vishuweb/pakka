package app.pakka.core.input

/**
 * THINKING: the model is running. RESTORE: power-cut recovery's announce, when a press stops the resend (D10).
 * PICKING: the devices are up as pictures after a second miss (D5); a press closes them and listens again.
 */
enum class DockPhase { IDLE, LISTENING, THINKING, ASKING, READBACK, SENDING, RESULT, SETUP_NEEDED, RESTORE, PICKING }

/** D5: the pictures to tap after a second miss, one per device set up. */
enum class Pick { AC, FAN, TV }

/**
 * [RETRY]: the 'Phir se' pill on a failure (D6); [TapMeaning.of] never gives it, only the pill does. [CANCEL]: a press
 * that only stops power-cut recovery's resend (D10).
 */
enum class TapAction { START_LISTEN, END_SPEECH, YES, IGNORE, RETRY, CANCEL }

/**
 * What a tap means in each phase (FR-IN-4). Doing nothing in answer to a question means no (D-07). A press while the
 * read-back or question is still being said is ignored; once it has been said, a press means yes (D2).
 */
object TapMeaning {
    fun of(phase: DockPhase): TapAction = when (phase) {
        DockPhase.IDLE, DockPhase.RESULT, DockPhase.PICKING -> TapAction.START_LISTEN
        DockPhase.LISTENING -> TapAction.END_SPEECH
        DockPhase.ASKING -> TapAction.YES
        DockPhase.READBACK, DockPhase.THINKING, DockPhase.SENDING, DockPhase.SETUP_NEEDED -> TapAction.IGNORE
        DockPhase.RESTORE -> TapAction.CANCEL
    }
}
