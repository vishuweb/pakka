package app.pakka.core.input

/** THINKING: the model is running. */
enum class DockPhase { IDLE, LISTENING, THINKING, ASKING, READBACK, SENDING, RESULT, SETUP_NEEDED }

enum class TapAction { START_LISTEN, END_SPEECH, YES, IGNORE }

/**
 * What a tap means in each phase (FR-IN-4). Doing nothing in answer to a question means no (D-07). A press while the
 * read-back or question is still being said is ignored; once it has been said, a press means yes (D2).
 */
object TapMeaning {
    fun of(phase: DockPhase): TapAction = when (phase) {
        DockPhase.IDLE, DockPhase.RESULT -> TapAction.START_LISTEN
        DockPhase.LISTENING -> TapAction.END_SPEECH
        DockPhase.ASKING -> TapAction.YES
        DockPhase.READBACK, DockPhase.THINKING, DockPhase.SENDING, DockPhase.SETUP_NEEDED -> TapAction.IGNORE
    }
}
