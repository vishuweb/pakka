package app.pakka.core.privacy

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ReceiptTest {
    @Test fun `the receipt counts mic seconds and frames and says nothing sent`() {
        val r = Receipt()
        r.micMs(2_500); r.micMs(1_200)
        r.frame()
        r.sent(network = false)
        assertEquals("mic 4 s · 1 photo deleted · nothing sent", r.line())
    }

    @Test fun `plural frames, and an alert that left is said`() {
        val r = Receipt()
        r.micMs(4_000); r.frame(); r.frame(); r.sent(network = true)
        assertEquals("mic 4 s · 2 photos deleted · 1 alert sent", r.line())
        r.sent(network = true)
        assertEquals("mic 4 s · 2 photos deleted · 2 alerts sent", r.line())
    }

    @Test fun `mic time is rounded up, never down`() {
        val r = Receipt()
        r.micMs(300)
        assertEquals("mic 1 s · 0 photos deleted · nothing sent", r.line())
        assertEquals(1, r.micSeconds); assertEquals(0, r.frames); assertEquals(0, r.networkSends)
        assertEquals("mic 0 s · 0 photos deleted · nothing sent", Receipt().line())
    }

    @Test fun `camera frames are added per action, and frames kept for the test set are not called deleted`() {
        val r = Receipt()
        r.micMs(4_000); r.frames(30)
        assertEquals("mic 4 s · 30 photos deleted · nothing sent", r.line())
        r.frames(10, saved = 4)
        assertEquals("mic 4 s · 36 photos deleted, 4 saved · nothing sent", r.line())
        assertEquals(36, r.frames); assertEquals(4, r.framesSaved)
        assertFailsWith<IllegalArgumentException> { r.frames(2, saved = 3) }
        assertFailsWith<IllegalArgumentException> { r.frames(-1) }
    }

    /** G1: the receipt uses the copy deck's word, "photo", never the developer word "frame". */
    @Test fun theReceiptSaysPhotoNotFrame() {
        val r = Receipt()
        r.frames(3, saved = 1)
        assertEquals("mic 0 s · 2 photos deleted, 1 saved · nothing sent", r.line())
        r.frame()
        assertEquals(false, "frame" in r.line(), r.line())
    }
}
