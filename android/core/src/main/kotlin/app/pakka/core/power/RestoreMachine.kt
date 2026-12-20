package app.pakka.core.power

import app.pakka.core.model.AcState
import app.pakka.core.verify.OutcomeLevel

/** What the dock sees around a power cut (FR-PWR-1). [atMs] is the wall clock in ms; ticks are the caller's, ideally at [RestoreMachine.nextAt]. */
sealed interface RestoreEvent {
    val atMs: Long

    /** The charger lost power. */
    data class Lost(override val atMs: Long) : RestoreEvent

    /** The charger has power again. */
    data class Back(override val atMs: Long) : RestoreEvent

    /** The restore window heard the AC's beep. */
    data class Beep(override val atMs: Long) : RestoreEvent

    /** The parent pressed the button or tapped the screen. */
    data class Tap(override val atMs: Long) : RestoreEvent

    data class Tick(override val atMs: Long) : RestoreEvent
}

/** What the runner should do. */
sealed interface RestoreAction {
    /** Open the restore listening window (FR-PRIV-2: counted in the receipt and the trace; at most 6 min plus the retry's wait). */
    data object StartListen : RestoreAction

    data object StopListen : RestoreAction

    /**
     * By day only: say that the AC will be turned back on (a tap before the resend cancels it). [resendAtMs] is when the
     * resend is due, so the dock counts down the real window (D10), even when this waited behind a command.
     */
    data class Announce(val resendAtMs: Long) : RestoreAction

    /** Send this full state to the AC. */
    data class Resend(val state: AcState) : RestoreAction

    /** Re-arm the off-time if it is still in the future. */
    data object RescheduleOff : RestoreAction

    /** The restore's outcome. FAILED raises the POWER_RESTORE_FAILED alert, if the parent allowed it. */
    data class Final(val level: OutcomeLevel) : RestoreAction

    /** Nothing to do but log the cut, with the reason. */
    data class LogOnly(val why: Why) : RestoreAction {
        enum class Why {
            /** 10 s or shorter (FR-PWR-2). */
            SHORT_CUT,

            /** The setup drill didn't show the dock and the AC losing power together (FR-PWR-6). */
            DISABLED,

            /** The AC was last confirmed off, or never confirmed: nothing to restore, so the mic stays closed. */
            NOTHING_TO_RESTORE,

            /** Its own restart beep came before the resend: "AC restarted by itself" (FR-PWR-3). */
            RESTARTED_BY_ITSELF,

            /** The parent tapped during the announce (FR-PWR-4). */
            CANCELLED,
        }
    }
}

/**
 * C12: power-cut recovery (FR-PWR-2 to FR-PWR-6). After a cut longer than [blipMs] and [debounceMs] of steady power, it
 * listens for the AC's own restart beep. With none: by day it announces at 4:30, then at 5:00 resends the last confirmed
 * full state; no beep by 6:00 means one retry, and [retryWaitMs] later the outcome is final. At night the same runs
 * without the announce (FR-PWR-5). All times are from the moment power came back for good.
 */
class RestoreMachine(
    val enabled: Boolean,
    val lastConfirmed: () -> AcState?,
    val night: (Long) -> Boolean,
    val blipMs: Long = 10_000,
    val debounceMs: Long = 3_000,
    val announceMs: Long = 270_000,
    val resendMs: Long = 300_000,
    val finalMs: Long = 360_000,
    val retryWaitMs: Long = 3_000,
) {
    private sealed interface Phase {
        data object Idle : Phase
        data class Cut(val lostAt: Long) : Phase
        data class Settling(val lostAt: Long, val backAt: Long) : Phase

        /** The mic is open from here on. */
        sealed interface Open : Phase { val backAt: Long }
        data class Listening(override val backAt: Long) : Open
        data class Announced(override val backAt: Long) : Open
        data class Quiet(override val backAt: Long) : Open
        data class Resent(override val backAt: Long, val state: AcState) : Open
        data class Retried(override val backAt: Long, val retryAt: Long) : Open
    }

    private var phase: Phase = Phase.Idle

    /** When the next tick is due, or null when nothing is pending. */
    fun nextAt(): Long? = when (val p = phase) {
        Phase.Idle, is Phase.Cut -> null
        is Phase.Settling -> p.backAt + debounceMs
        is Phase.Listening -> p.backAt + announceMs
        is Phase.Announced -> p.backAt + resendMs
        is Phase.Quiet -> p.backAt + resendMs
        is Phase.Resent -> p.backAt + finalMs
        is Phase.Retried -> p.retryAt + retryWaitMs
    }

    fun on(e: RestoreEvent): List<RestoreAction> {
        val p = phase
        return when (e) {
            is RestoreEvent.Lost -> when (p) {
                Phase.Idle -> to(Phase.Cut(e.atMs))
                is Phase.Cut -> emptyList()
                // The supply dropped again before it was steady: the same cut goes on.
                is Phase.Settling -> to(Phase.Cut(p.lostAt))
                is Phase.Open -> to(Phase.Cut(e.atMs), RestoreAction.StopListen)
            }
            is RestoreEvent.Back -> if (p is Phase.Cut) to(Phase.Settling(p.lostAt, e.atMs)) else emptyList()
            is RestoreEvent.Beep -> when (p) {
                is Phase.Listening, is Phase.Announced, is Phase.Quiet ->
                    to(Phase.Idle, RestoreAction.StopListen, RestoreAction.LogOnly(RestoreAction.LogOnly.Why.RESTARTED_BY_ITSELF))
                is Phase.Resent, is Phase.Retried -> to(Phase.Idle, RestoreAction.StopListen, RestoreAction.Final(OutcomeLevel.ACKNOWLEDGED))
                else -> emptyList()
            }
            // Only the announce can be cancelled; any other tap is an ordinary command for the runner.
            is RestoreEvent.Tap -> if (p is Phase.Announced) {
                to(Phase.Idle, RestoreAction.StopListen, RestoreAction.LogOnly(RestoreAction.LogOnly.Why.CANCELLED))
            } else {
                emptyList()
            }
            is RestoreEvent.Tick -> tick(p, e.atMs)
        }
    }

    private fun tick(p: Phase, t: Long): List<RestoreAction> {
        val due = nextAt() ?: return emptyList()
        if (t < due) return emptyList()
        return when (p) {
            is Phase.Settling -> settled(p)
            is Phase.Listening ->
                if (night(t)) to(Phase.Quiet(p.backAt)) else to(Phase.Announced(p.backAt), RestoreAction.Announce(p.backAt + resendMs))
            is Phase.Announced, is Phase.Quiet -> {
                val state = lastConfirmed()
                if (state == null || !state.power) {
                    to(Phase.Idle, RestoreAction.StopListen, RestoreAction.LogOnly(RestoreAction.LogOnly.Why.NOTHING_TO_RESTORE))
                } else {
                    to(Phase.Resent((p as Phase.Open).backAt, state), RestoreAction.Resend(state), RestoreAction.RescheduleOff)
                }
            }
            is Phase.Resent -> to(Phase.Retried(p.backAt, t), RestoreAction.Resend(p.state))
            is Phase.Retried -> to(Phase.Idle, RestoreAction.StopListen, RestoreAction.Final(OutcomeLevel.FAILED))
            Phase.Idle, is Phase.Cut -> emptyList()
        }
    }

    private fun settled(p: Phase.Settling): List<RestoreAction> {
        val why = when {
            !enabled -> RestoreAction.LogOnly.Why.DISABLED
            p.backAt - p.lostAt <= blipMs -> RestoreAction.LogOnly.Why.SHORT_CUT
            lastConfirmed()?.power != true -> RestoreAction.LogOnly.Why.NOTHING_TO_RESTORE
            else -> return to(Phase.Listening(p.backAt), RestoreAction.StartListen)
        }
        return to(Phase.Idle, RestoreAction.LogOnly(why))
    }

    private fun to(next: Phase, vararg actions: RestoreAction): List<RestoreAction> {
        phase = next
        return actions.toList()
    }
}
