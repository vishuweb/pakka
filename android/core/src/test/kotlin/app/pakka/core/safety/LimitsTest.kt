package app.pakka.core.safety

import kotlin.test.Test
import kotlin.test.assertEquals

class LimitsTest {
    private val min = 60_000L
    private val now = 1_000_000L

    @Test fun `temperature 17 and 31 are refused, 18 and 30 accepted`() {
        assertEquals(Check.Refuse(Reason.TEMP_RANGE), Limits.checkTemp(17))
        assertEquals(Check.Refuse(Reason.TEMP_RANGE), Limits.checkTemp(31))
        assertEquals(Check.Ok, Limits.checkTemp(18))
        assertEquals(Check.Ok, Limits.checkTemp(30))
    }

    @Test fun `the range is 18 to 30`() = assertEquals(18..30, Limits.TEMP)

    @Test fun `off-time must be 30 minutes to 10 hours ahead`() {
        assertEquals(Check.Refuse(Reason.OFF_TIME_RANGE), Limits.checkOffTime(now, now + 29 * min))
        assertEquals(Check.Ok, Limits.checkOffTime(now, now + 30 * min))
        assertEquals(Check.Ok, Limits.checkOffTime(now, now + 10 * 60 * min))
        assertEquals(Check.Refuse(Reason.OFF_TIME_RANGE), Limits.checkOffTime(now, now + 10 * 60 * min + min))
    }

    @Test fun `an off-time in the past is refused`() =
        assertEquals(Check.Refuse(Reason.OFF_TIME_RANGE), Limits.checkOffTime(now, now - min))

    @Test fun `the seventh command inside 60 s is refused, and accepted again after the window slides`() {
        val rl = RateLimiter()
        repeat(6) { i -> assertEquals(true, rl.tryAcquire(i * 1_000L), "command ${i + 1}") }
        assertEquals(false, rl.tryAcquire(6_000L))
        assertEquals(false, rl.tryAcquire(59_999L))
        // the first command (t = 0) has left the window at t = 60_000
        assertEquals(true, rl.tryAcquire(60_000L))
    }

    @Test fun `a refused command does not use up a slot`() {
        val rl = RateLimiter(max = 2, windowMs = 1_000)
        assertEquals(true, rl.tryAcquire(0))
        assertEquals(true, rl.tryAcquire(100))
        assertEquals(false, rl.tryAcquire(200))
        assertEquals(false, rl.tryAcquire(300))
        assertEquals(true, rl.tryAcquire(1_000))   // t = 0 left the window
        assertEquals(true, rl.tryAcquire(1_100))   // t = 100 left the window
    }
}
