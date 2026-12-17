package app.pakka.core.alerts

import app.pakka.core.night.NightPolicy
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AlertQueueTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private fun ms(d: Int, h: Int, m: Int, s: Int = 0) = LocalDateTime.of(2026, 12, d, h, m, s).atZone(ist).toInstant().toEpochMilli()
    private val all = Consent(FaultType.entries.toSet(), camera = true, network = true)
    private var consent = all
    private var n = 0
    private fun queue() = AlertQueue({ consent }, NightPolicy(), ist) { "k${++n}" }

    @Test fun `a fault type the parent did not allow is not raised`() {
        consent = Consent(setOf(FaultType.AC_NOT_RESPONDING), camera = true, network = true)
        val q = queue()
        assertNull(q.raise(FaultType.DOCK_UNPLUGGED, ms(17, 15, 0)))
        assertEquals(FaultType.AC_NOT_RESPONDING, q.raise(FaultType.AC_NOT_RESPONDING, ms(17, 15, 0))?.type)
    }

    @Test fun `by day an alert is due at once`() {
        val a = queue().raise(FaultType.AC_NOT_RESPONDING, ms(17, 15, 0))!!
        assertEquals(ms(17, 15, 0), a.dueMs)
        assertEquals(false, a.night)
        assertEquals(0, a.attempt)
    }

    @Test fun `raised at 23_10 it waits for 06_00 and is marked night`() {
        val q = queue()
        val a = q.raise(FaultType.POWER_RESTORE_FAILED, ms(17, 23, 10))!!
        assertEquals(ms(18, 6, 0), a.dueMs)
        assertEquals(true, a.night)
        assertEquals(emptyList(), q.due(ms(18, 5, 59)))
        assertEquals(listOf(a), q.due(ms(18, 6, 0)))
    }

    @Test fun `two AC faults in one night are one pending alert`() {
        val q = queue()
        val a = q.raise(FaultType.AC_NOT_RESPONDING, ms(17, 23, 10))!!
        val b = q.raise(FaultType.AC_NOT_RESPONDING, ms(18, 2, 40))!!
        assertSame(a, b)
        assertEquals(1, q.snapshot().size)
        q.raise(FaultType.TV_NOT_RESPONDING, ms(18, 3, 0))
        assertEquals(2, q.snapshot().size)
    }

    @Test fun `failures back off 30 s, 2 min, 10 min, 30 min, then hourly`() {
        val q = queue()
        val t0 = ms(17, 9, 0)
        val key = q.raise(FaultType.AC_NOT_RESPONDING, t0)!!.key
        var now = t0
        for ((i, gap) in listOf(30_000L, 120_000L, 600_000L, 1_800_000L, 3_600_000L, 3_600_000L).withIndex()) {
            q.failed(key, now)
            val a = q.snapshot().single()
            assertEquals(now + gap, a.dueMs, "after failure ${i + 1}")
            assertEquals(i + 1, a.attempt)
            assertEquals(emptyList(), q.due(now + gap - 1))
            now += gap
            assertEquals(key, q.due(now).single().key)
        }
    }

    @Test fun `a retry that would fall at night waits for 06_00`() {
        val q = queue()
        val key = q.raise(FaultType.AC_NOT_RESPONDING, ms(17, 21, 45))!!.key
        q.failed(key, ms(17, 21, 45))   // 21:45:30, still day
        assertEquals(ms(17, 21, 45, 30), q.snapshot().single().dueMs)
        q.failed(key, ms(17, 21, 59))   // 22:01 would be night
        assertEquals(ms(18, 6, 0), q.snapshot().single().dueMs)
        assertEquals(false, q.snapshot().single().night)   // the fault itself happened by day
    }

    @Test fun `a delivered alert is gone, an unknown key changes nothing`() {
        val q = queue()
        val a = q.raise(FaultType.AC_NOT_RESPONDING, ms(17, 9, 0))!!
        q.delivered("nope"); q.failed("nope", ms(17, 9, 0))
        assertEquals(listOf(a), q.snapshot())
        q.delivered(a.key)
        assertEquals(emptyList(), q.snapshot())
        assertTrue(q.due(ms(17, 10, 0)).isEmpty())
    }

    @Test fun `talking-remote-only consent means nothing is ever due`() {
        consent = Consent.TALKING_REMOTE_ONLY
        val q = queue()
        for (t in FaultType.entries) assertNull(q.raise(t, ms(17, 9, 0)))
        assertEquals(emptyList(), q.due(ms(19, 9, 0)))
    }

    @Test fun `withdrawn consent drops what is queued`() {
        val q = queue()
        q.raise(FaultType.AC_NOT_RESPONDING, ms(17, 23, 0))
        q.raise(FaultType.DOCK_UNPLUGGED, ms(17, 23, 0))
        consent = Consent(setOf(FaultType.DOCK_UNPLUGGED), camera = false, network = true)
        assertEquals(listOf(FaultType.DOCK_UNPLUGGED), q.due(ms(18, 6, 0)).map { it.type })
        assertEquals(1, q.snapshot().size)
        consent = all.copy(network = false)
        assertEquals(emptyList(), q.due(ms(18, 6, 0)))
        assertEquals(emptyList(), q.snapshot())
    }

    @Test fun `snapshot and restore round-trip`() {
        val q = queue()
        q.raise(FaultType.AC_NOT_RESPONDING, ms(17, 23, 0))
        q.raise(FaultType.TV_NOT_RESPONDING, ms(17, 9, 0))
        val saved = q.snapshot()
        val r = queue().also { it.restore(saved) }
        assertEquals(saved, r.snapshot())
        assertEquals(FaultType.TV_NOT_RESPONDING, r.due(ms(17, 9, 0)).single().type)
    }

    @Test fun `backoff schedule`() {
        assertEquals(listOf(30_000L, 120_000L, 600_000L, 1_800_000L, 3_600_000L, 3_600_000L), (1..6).map { Backoff.delayMs(it) })
    }
}
