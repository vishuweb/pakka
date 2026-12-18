package app.pakka.camera

import app.pakka.core.model.DisplayRead
import app.pakka.core.model.DisplayRead.Dark
import app.pakka.core.model.DisplayRead.Invalid
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FrameRuleTest {
    private fun v(t: Int, m: Float) = DisplayRead.Value(t, m)
    private fun done(r: DisplayRead?) = FrameRule.Decision.Done(r)

    @Test
    fun oneClearFrameOrTwoAgreeingFramesDecide() {
        assertEquals(done(v(26, 0.4f)), FrameRule.decide(listOf(v(26, 0.4f)), final = false))
        assertEquals(FrameRule.Decision.Wait, FrameRule.decide(listOf(v(26, 0.25f)), final = false))
        assertEquals(done(v(26, 0.22f)), FrameRule.decide(listOf(v(26, 0.25f), Invalid, v(26, 0.22f)), final = false))
        assertEquals(FrameRule.Decision.Wait, FrameRule.decide(listOf(v(24, 0.3f), v(26, 0.3f)), final = false), "disagree")
        assertEquals(FrameRule.Decision.Wait, FrameRule.decide(listOf(v(26, 0.25f), v(26, 0.15f)), final = false), "too weak")
    }

    @Test
    fun theNewestFrameMustBeAValueBeforeTheDeadline() {
        // A strong old reading, then a frame mid-change: wait rather than answer with what may be the old number.
        assertEquals(FrameRule.Decision.Wait, FrameRule.decide(listOf(v(24, 0.45f), Invalid), final = false))
        // At the deadline the last clear value counts (a display that blinks its new setting).
        assertEquals(done(v(26, 0.45f)), FrameRule.decide(listOf(v(26, 0.45f), Dark), final = true))
    }

    @Test
    fun atTheDeadlineNothingClearIsDarkOrInvalidAndNoFramesIsNoEvidence() {
        assertEquals(done(Dark), FrameRule.decide(listOf(Dark, Dark), final = true))
        assertEquals(done(Invalid), FrameRule.decide(listOf(Dark, Invalid, v(26, 0.25f)), final = true))
        assertEquals(done(null), FrameRule.decide(emptyList(), final = true))
        assertEquals(FrameRule.Decision.Wait, FrameRule.decide(emptyList(), final = false))
    }
}
