package app.pakka.core.privacy

import kotlin.test.Test
import kotlin.test.assertEquals

class ReceiptTest {
    @Test fun `the receipt counts mic seconds and frames and says nothing sent`() {
        val r = Receipt()
        r.micMs(2_500); r.micMs(1_200)
        r.frame()
        r.sent(network = false)
        assertEquals("mic 4 s · 1 frame deleted · nothing sent", r.line())
    }

    @Test fun `plural frames, and an alert that left is said`() {
        val r = Receipt()
        r.micMs(4_000); r.frame(); r.frame(); r.sent(network = true)
        assertEquals("mic 4 s · 2 frames deleted · 1 alert sent", r.line())
        r.sent(network = true)
        assertEquals("mic 4 s · 2 frames deleted · 2 alerts sent", r.line())
    }

    @Test fun `mic time is rounded up, never down`() {
        val r = Receipt()
        r.micMs(300)
        assertEquals("mic 1 s · 0 frames deleted · nothing sent", r.line())
        assertEquals(1, r.micSeconds); assertEquals(0, r.frames); assertEquals(0, r.networkSends)
        assertEquals("mic 0 s · 0 frames deleted · nothing sent", Receipt().line())
    }
}
