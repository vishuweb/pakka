package app.pakka.tv

import app.pakka.core.ir.IrPattern
import app.pakka.core.ir.tv.TvEncoder
import app.pakka.core.ir.tv.TvKey
import app.pakka.core.tv.SoundCheck
import app.pakka.core.verify.OutcomeLevel
import kotlinx.coroutines.delay

/** What one TV, set-top box or rescue command came to. */
sealed interface TvOutcome {
    /** Nothing went out: the rate limit refused it (FR-SAFE-4) or the IR failed. */
    data object NotSent : TvOutcome

    /**
     * Nothing was needed: the sound already says the TV is [soundOn] (FR-TV-2). Null: there was no sound reading, so
     * a power toggle was not sent blind (FR-SAFE-5).
     */
    data class NotNeeded(val soundOn: Boolean?) : TvOutcome

    /** Sent. ACKNOWLEDGED when the TV's sound changed as expected within 4 s (FR-TV-3); otherwise SENT. */
    data class Sent(val level: OutcomeLevel) : TvOutcome
}

/**
 * FR-TV-1 to -5. [level] reads the room's sound over a mic window in dBFS (null with no mic); [acquire] is the rate
 * limit, taken once per command. Mute is never sent (FR-TV-4): it is a toggle, and volume up ends mute on the TVs
 * supported so far.
 */
class TvController(
    private val acquire: () -> Boolean,
    private val transmit: suspend (IrPattern) -> Boolean,
    private val level: suspend (Long) -> Double?,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    /** FR-TV-2: a toggle goes only when the sound says the TV is in the opposite state; a discrete code always goes. */
    suspend fun power(tv: TvEncoder, on: Boolean): TvOutcome {
        val before = level(BEFORE_MS)
        val present = before?.let(SoundCheck::present)
        if (!SoundCheck.shouldSendPower(on, tv.discretePower, present)) return TvOutcome.NotNeeded(present)
        if (!acquire()) return TvOutcome.NotSent
        if (!transmit(tv.power(if (tv.discretePower) on else null))) return TvOutcome.NotSent
        return TvOutcome.Sent(after(before, up = on, SoundCheck.POWER_CHANGE_DB))
    }

    suspend fun volume(tv: TvEncoder, up: Boolean, steps: Int): TvOutcome {
        val before = level(BEFORE_MS)
        if (!acquire()) return TvOutcome.NotSent
        if (!keys(List(steps) { tv.key(if (up) TvKey.VOL_UP else TvKey.VOL_DOWN) })) return TvOutcome.NotSent
        return TvOutcome.Sent(after(before, up, SoundCheck.VOLUME_CHANGE_DB))
    }

    /** A favourite channel: its digits on the set-top box, in order. A channel change has no sound to check. */
    suspend fun favourite(stb: TvEncoder, digits: String): TvOutcome {
        require(digits.isNotEmpty() && digits.all { it in '0'..'9' }) { "a favourite is digits only: $digits" }
        if (!acquire()) return TvOutcome.NotSent
        if (!keys(digits.map { stb.key(TvKey.valueOf("DIGIT_$it")) })) return TvOutcome.NotSent
        return TvOutcome.Sent(OutcomeLevel.SENT)
    }

    /**
     * FR-TV-5, "TV theek karo", while the TV makes no sound: TV on (discrete codes only: with no sound, a toggle can't
     * tell off from muted), then volume up (which also ends mute). It stops at the first step that brings sound.
     * Input and the set-top box are not touched: on these remotes both are toggles or cycling keys.
     */
    suspend fun rescue(tv: TvEncoder): TvOutcome {
        val before = level(BEFORE_MS)
        if (before != null && SoundCheck.present(before)) return TvOutcome.NotNeeded(soundOn = true)
        if (!acquire()) return TvOutcome.NotSent
        if (tv.discretePower) {
            if (!transmit(tv.power(true))) return TvOutcome.NotSent
            pause(BOOT_MS)
            if (heard(before)) return TvOutcome.Sent(OutcomeLevel.ACKNOWLEDGED)
        }
        if (!keys(List(RESCUE_VOLUME_STEPS) { tv.key(TvKey.VOL_UP) })) return TvOutcome.NotSent
        pause(AFTER_WAIT_MS)
        return TvOutcome.Sent(if (heard(before)) OutcomeLevel.ACKNOWLEDGED else OutcomeLevel.SENT)
    }

    /** Sound now, and risen clearly from [before]: not a level nudged over the line. */
    private suspend fun heard(before: Double?): Boolean {
        val now = level(AFTER_MS) ?: return false
        return SoundCheck.present(now) && (before == null || SoundCheck.moved(before, now, up = true, SoundCheck.POWER_CHANGE_DB))
    }

    private suspend fun after(before: Double?, up: Boolean, minDb: Double): OutcomeLevel {
        pause(AFTER_WAIT_MS)
        val now = level(AFTER_MS)
        if (before == null || now == null) return OutcomeLevel.SENT
        return if (SoundCheck.moved(before, now, up, minDb)) OutcomeLevel.ACKNOWLEDGED else OutcomeLevel.SENT
    }

    private suspend fun keys(frames: List<IrPattern>): Boolean {
        frames.forEachIndexed { i, f ->
            if (i > 0) pause(KEY_GAP_MS)
            if (!transmit(f)) return false
        }
        return true
    }

    companion object {
        const val BEFORE_MS = 1_000L

        /** The after window starts this long after the send and ends 4 s after it (FR-TV-3). */
        const val AFTER_WAIT_MS = 1_500L
        const val AFTER_MS = 2_500L

        /** A TV coming out of standby takes a few seconds before it makes sound. */
        const val BOOT_MS = 6_000L
        const val KEY_GAP_MS = 400L
        const val RESCUE_VOLUME_STEPS = 2
    }
}
