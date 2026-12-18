package app.pakka.tv

import app.pakka.core.ir.IrPattern
import app.pakka.core.ir.tv.LgTv
import app.pakka.core.ir.tv.TvEncoder
import app.pakka.core.ir.tv.TvKey
import app.pakka.core.verify.OutcomeLevel
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A14 Steps 1–2: FR-TV-1 to -5 with scripted mic levels (dBFS). */
class TvControllerTest {
    private class Rig(vararg levels: Double?, val allow: Boolean = true, val txOk: Boolean = true) {
        val sent = mutableListOf<IrPattern>()
        val windows = mutableListOf<Long>()
        val pauses = mutableListOf<Long>()
        var acquired = 0
        private val q = ArrayDeque(levels.toList())
        val c = TvController(
            acquire = { acquired++; allow },
            transmit = { sent += it; txOk },
            level = { ms -> windows += ms; q.removeFirstOrNull() },
            pause = { pauses += it },
        )

        fun neverMuted() = assertFalse(LgTv.key(TvKey.MUTE) in sent, "FR-TV-4: never mute")
    }

    /** A TV with only a power toggle, such as the set-top boxes and the TVs with no discrete codes. */
    private val toggleTv = object : TvEncoder by LgTv {
        override val discretePower = false
    }

    private val volUp = LgTv.key(TvKey.VOL_UP)
    private val quiet = -75.0
    private val sound = -40.0

    @Test
    fun aDiscreteOffGoesEvenWhenQuietAndTheSoundStoppingConfirmsIt() = runTest {
        val r = Rig(sound, quiet)
        assertEquals(TvOutcome.Sent(OutcomeLevel.ACKNOWLEDGED), r.c.power(LgTv, on = false))
        assertEquals(listOf(LgTv.power(false)), r.sent)
        val r2 = Rig(quiet, quiet)
        assertEquals(TvOutcome.Sent(OutcomeLevel.SENT), r2.c.power(LgTv, on = false), "no change within 4 s: SENT")
        assertEquals(listOf(LgTv.power(false)), r2.sent)
    }

    @Test
    fun theSoundIsCheckedBeforeTheSendAndWithin4sAfter() = runTest {
        val r = Rig(quiet, sound)
        r.c.power(LgTv, on = true)
        assertEquals(listOf(TvController.BEFORE_MS, TvController.AFTER_MS), r.windows)
        assertTrue(r.pauses.sum() + TvController.AFTER_MS <= 4_000, "FR-TV-3: confirmed within 4 s")
    }

    @Test
    fun aToggleGoesOnlyWhenTheSoundSaysTheOppositeState() = runTest {
        val off = Rig(quiet)
        assertEquals(TvOutcome.NotNeeded(soundOn = false), off.c.power(toggleTv, on = false))
        val on = Rig(sound)
        assertEquals(TvOutcome.NotNeeded(soundOn = true), on.c.power(toggleTv, on = true))
        val noMic = Rig(null)
        assertEquals(TvOutcome.NotNeeded(soundOn = null), noMic.c.power(toggleTv, on = false), "no reading: never a blind toggle")
        listOf(off, on, noMic).forEach { assertTrue(it.sent.isEmpty() && it.acquired == 0) }

        val go = Rig(sound, quiet)
        assertEquals(TvOutcome.Sent(OutcomeLevel.ACKNOWLEDGED), go.c.power(toggleTv, on = false))
        assertEquals(listOf(LgTv.power(null)), go.sent)
    }

    @Test
    fun theRateLimitOrAFailedTransmitMeansNothingWasSent() = runTest {
        val refused = Rig(sound, quiet, allow = false)
        assertEquals(TvOutcome.NotSent, refused.c.power(LgTv, on = false))
        assertTrue(refused.sent.isEmpty())
        assertEquals(TvOutcome.NotSent, Rig(sound, quiet, txOk = false).c.power(LgTv, on = false))
    }

    @Test
    fun volumeSendsEachStepUnderOneRateLimitSlotAndNeverMute() = runTest {
        val up = Rig(-45.0, -42.0)
        assertEquals(TvOutcome.Sent(OutcomeLevel.ACKNOWLEDGED), up.c.volume(LgTv, up = true, steps = 3))
        assertEquals(List(3) { volUp }, up.sent)
        assertEquals(1, up.acquired)
        up.neverMuted()
        val down = Rig(-45.0, -45.0)
        assertEquals(TvOutcome.Sent(OutcomeLevel.SENT), down.c.volume(LgTv, up = false, steps = 3))
        assertEquals(List(3) { LgTv.key(TvKey.VOL_DOWN) }, down.sent)
        val wrongWay = Rig(-45.0, -50.0)
        assertEquals(TvOutcome.Sent(OutcomeLevel.SENT), wrongWay.c.volume(LgTv, up = true, steps = 3))
    }

    @Test
    fun aFavouriteIsItsDigitsInOrderOnTheSetTopBox() = runTest {
        val r = Rig()
        assertEquals(TvOutcome.Sent(OutcomeLevel.SENT), r.c.favourite(LgTv, "105"))
        assertEquals(listOf(TvKey.DIGIT_1, TvKey.DIGIT_0, TvKey.DIGIT_5).map(LgTv::key), r.sent)
        assertEquals(1, r.acquired)
        assertTrue(r.pauses.all { it >= TvController.KEY_GAP_MS } && r.pauses.size == 2, "${r.pauses}")
        assertFailsWith<IllegalArgumentException> { r.c.favourite(LgTv, "1a") }
        assertFailsWith<IllegalArgumentException> { r.c.favourite(LgTv, "") }
    }

    @Test
    fun theRescueSendsNothingWhenTheTvAlreadyMakesSound() = runTest {
        val r = Rig(sound)
        assertEquals(TvOutcome.NotNeeded(soundOn = true), r.c.rescue(LgTv))
        assertTrue(r.sent.isEmpty() && r.acquired == 0)
    }

    @Test
    fun theRescueStopsAtTheFirstStepThatBringsSound() = runTest {
        val power = Rig(quiet, -45.0)
        assertEquals(TvOutcome.Sent(OutcomeLevel.ACKNOWLEDGED), power.c.rescue(LgTv))
        assertEquals(listOf(LgTv.power(true)), power.sent)

        val volume = Rig(quiet, quiet, -45.0)
        assertEquals(TvOutcome.Sent(OutcomeLevel.ACKNOWLEDGED), volume.c.rescue(LgTv))
        assertEquals(listOf(LgTv.power(true), volUp, volUp), volume.sent, "volume up also ends mute on these TVs")
        assertEquals(1, volume.acquired)
        volume.neverMuted()
    }

    @Test
    fun aRescueThatNeverHearsTheTvEndsSentAndNeverSendsAToggle() = runTest {
        val r = Rig(quiet, quiet, quiet)
        assertEquals(TvOutcome.Sent(OutcomeLevel.SENT), r.c.rescue(LgTv))
        assertEquals(listOf(LgTv.power(true), volUp, volUp), r.sent)
        assertFalse(LgTv.power(null) in r.sent || LgTv.power(false) in r.sent || LgTv.key(TvKey.INPUT) in r.sent)
        r.neverMuted()
    }

    @Test
    fun onAToggleOnlyTvTheRescueLeavesPowerAlone() = runTest {
        val r = Rig(quiet, -45.0)
        assertEquals(TvOutcome.Sent(OutcomeLevel.ACKNOWLEDGED), r.c.rescue(toggleTv))
        assertEquals(listOf(volUp, volUp), r.sent, "no sound can't tell off from muted: no blind toggle")
    }

    @Test
    fun aSoundStepNeedsBothSoundAndARiseNotANudgeOverTheLine() = runTest {
        val r = Rig(-51.0, -49.0, -49.0)
        assertEquals(TvOutcome.Sent(OutcomeLevel.SENT), r.c.rescue(LgTv))
    }

    @Test
    fun theRescueIsRefusedWholeByTheRateLimit() = runTest {
        val r = Rig(quiet, allow = false)
        assertEquals(TvOutcome.NotSent, r.c.rescue(LgTv))
        assertTrue(r.sent.isEmpty())
    }
}
