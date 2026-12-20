package app.pakka.input

import android.view.KeyEvent
import app.pakka.core.input.DockPhase
import app.pakka.core.input.Pick
import app.pakka.core.input.TapAction
import app.pakka.core.input.TapGate
import app.pakka.core.input.TapMeaning

/**
 * Turns bed-button key events and talk-area taps into tap actions (FR-IN-1, 2, 4, 5, 6).
 * Configured tap keys and every volume key are always consumed, so the button never changes the
 * system volume. BACK is consumed only on the dock, so it never leaves the dock; there it goes to [onBack] once, on
 * release (the dock listens again from the yes wait, or goes back to the clock). On the other screens [passBack] is
 * true and Back goes to the screen, which does what its back arrow does (G6).
 * A tap's meaning is read before it goes through [gate]; an ignored meaning (Read-back,
 * Thinking, Sending) is still consumed. A held key taps once: its repeats (`repeatCount` > 0) are
 * consumed and do nothing.
 */
class KeyRouter(
    val gate: TapGate,
    val phase: () -> DockPhase,
    val onAction: (TapAction) -> Unit,
    val now: () -> Long,
    val tapKeys: Set<Int> = DEFAULT_TAP_KEYS,
    val passBack: () -> Boolean = { false },
    /** D5: a picture tapped while the pictures are up, once through [gate]. */
    val onPick: (Pick) -> Unit = {},
    /** D11: the bedtime tile tapped at idle, once through [gate]. */
    val onBedtime: () -> Unit = {},
    /** Back on the dock, and the 'Phir boliye' pill. */
    val onBack: () -> Unit = {},
    /** 'AC badal gaya' under a failure, once through [gate]. */
    val onSeen: () -> Unit = {},
) {
    /** True = consumed. */
    fun onKey(keyCode: Int, action: Int, repeatCount: Int = 0): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (passBack()) return false
            if (action == KeyEvent.ACTION_UP && repeatCount == 0) onBack()
            return true
        }
        val isTap = keyCode in tapKeys
        if (!isTap) return keyCode in VOLUME_KEYS
        if (action == KeyEvent.ACTION_DOWN && repeatCount == 0) tap()
        return true
    }

    /** The phase the latest talk-area press went down in; null once its tap is handled, or with no press (TalkBack). */
    private var downIn: DockPhase? = null

    /**
     * A finger touched the talk area. The talk area taps on release, however long the press (O2), so a press is also
     * judged by when it went down: one that went down before the yes window opened is no yes (D2).
     */
    fun onTalkAreaDown() {
        downIn = phase()
    }

    /** The on-screen talk area: same gate and meaning as the button. */
    fun onTalkArea(): Boolean {
        val d = downIn
        downIn = null
        tap(pressedIn = d)
        return true
    }

    /**
     * D6: the 'Phir se' pill. On a result it asks for the failed step again, through the same gate as every tap;
     * anywhere else it is a talk-area tap.
     */
    /**
     * The 'Phir boliye' pill under "Haan": through the same gate as every tap, it says the request again instead of a
     * yes. Anywhere else (the pill has gone) it is a talk-area tap.
     */
    fun onSayAgain(): Boolean {
        if (phase() != DockPhase.ASKING && phase() != DockPhase.READBACK) return onTalkArea()
        downIn = null
        if (gate.accept(now())) onBack()
        return true
    }

    /** 'AC badal gaya' under 'Phir se': only on a result (the Failed screen); anywhere else a talk-area tap. */
    fun onChanged(): Boolean {
        if (phase() != DockPhase.RESULT) return onTalkArea()
        downIn = null
        if (gate.accept(now())) onSeen()
        return true
    }

    fun onRetry(): Boolean {
        if (phase() != DockPhase.RESULT) return onTalkArea()
        downIn = null
        if (gate.accept(now())) onAction(TapAction.RETRY)
        return true
    }

    /**
     * D5: a picture. While the pictures are up it chooses, through the same gate as every tap; anywhere else (they have
     * just gone) it is a talk-area tap.
     */
    fun onPick(choice: Pick): Boolean {
        if (phase() != DockPhase.PICKING) return onTalkArea()
        downIn = null
        if (gate.accept(now())) onPick.invoke(choice)
        return true
    }

    /**
     * D11: the bedtime tile. At idle it starts the bedtime plan, through the same gate as every tap (no listen starts).
     * Anywhere else (it has just gone) it is exactly a talk-area tap, with the talk area's meaning and yes rules.
     */
    fun onTile(): Boolean {
        if (phase() != DockPhase.IDLE) return onTalkArea()
        downIn = null
        if (gate.accept(now())) onBedtime()
        return true
    }

    /**
     * The meaning comes first, so the gate knows a yes (D2). A press ignored during the read-back still passes the
     * gate, so it restarts both 1.5 s clocks. A talk-area press that went down outside the yes window ([pressedIn]),
     * such as one held through the end of the read-back, is ignored the same way.
     */
    private fun tap(pressedIn: DockPhase? = null) {
        val meaning = TapMeaning.of(phase())
        val a = if (meaning == TapAction.YES && pressedIn != null && pressedIn != DockPhase.ASKING) TapAction.IGNORE else meaning
        if (!gate.accept(now(), yes = a == TapAction.YES)) return
        if (a != TapAction.IGNORE) onAction(a)
    }

    companion object {
        val VOLUME_KEYS: Set<Int> = setOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE)

        /** What common Bluetooth and wired one-button remotes send. */
        val DEFAULT_TAP_KEYS: Set<Int> = setOf(
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_CAMERA,
        )
    }
}
