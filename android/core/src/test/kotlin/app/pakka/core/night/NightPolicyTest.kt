package app.pakka.core.night

import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NightPolicyTest {
    private val p = NightPolicy()
    private val ist = ZoneId.of("Asia/Kolkata")
    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int) = LocalDateTime.of(y, mo, d, h, mi).atZone(ist).toInstant().toEpochMilli()

    @Test fun `night is 22_00 to 06_00`() {
        assertFalse(p.isNight(LocalTime.of(21, 59)))
        assertTrue(p.isNight(LocalTime.of(22, 0)))
        assertTrue(p.isNight(LocalTime.of(0, 0)))
        assertTrue(p.isNight(LocalTime.of(5, 59)))
        assertFalse(p.isNight(LocalTime.of(6, 0)))
        assertFalse(p.isNight(LocalTime.of(14, 0)))
    }

    @Test fun `at night Pakka speaks only after a tap`() {
        assertFalse(p.mayAnnounce(LocalTime.of(23, 0), causedByTap = false))
        assertTrue(p.mayAnnounce(LocalTime.of(23, 0), causedByTap = true))
        assertTrue(p.mayAnnounce(LocalTime.of(14, 0), causedByTap = false))
    }

    @Test fun `alerts held at night go out at the next 06_00`() {
        assertEquals(ms(2026, 12, 18, 6, 0), p.nextDayStart(ms(2026, 12, 17, 23, 30), ist))
        assertEquals(ms(2026, 12, 18, 6, 0), p.nextDayStart(ms(2026, 12, 18, 2, 0), ist))
        assertEquals(ms(2026, 12, 18, 6, 0), p.nextDayStart(ms(2026, 12, 18, 6, 0), ist))   // it is already day
        assertEquals(ms(2026, 12, 19, 6, 0), p.nextDayStart(ms(2026, 12, 18, 6, 1), ist))
    }

    @Test fun `a night that does not cross midnight also works`() {
        val q = NightPolicy(start = LocalTime.of(1, 0), end = LocalTime.of(5, 0))
        assertFalse(q.isNight(LocalTime.of(0, 59)))
        assertTrue(q.isNight(LocalTime.of(1, 0)))
        assertFalse(q.isNight(LocalTime.of(5, 0)))
    }
}
