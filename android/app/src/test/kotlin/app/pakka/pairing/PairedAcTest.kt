package app.pakka.pairing

import app.pakka.core.audio.BeepEvent
import app.pakka.core.audio.BeepKind
import app.pakka.core.audio.dsp.BeepTemplate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PairedAcTest {
    @Test
    fun aPairedAcSurvivesTheRoundTrip() {
        val p = PairedAc(
            "VOLTAS_122LZF", forced = false,
            templates = mapOf(BeepKind.SET to BeepTemplate(2_700, 120, 1), BeepKind.START to BeepTemplate(2_650, 90, 2)),
        )
        assertEquals(p, PairedAc.decode(p.encode()))
        val forced = PairedAc("LG", forced = true, templates = emptyMap(), copies = 2)
        assertEquals(forced, PairedAc.decode(forced.encode()))
    }

    @Test
    fun aDamagedRecordReadsAsNothing() {
        assertNull(PairedAc.decode(""))
        assertNull(PairedAc.decode("LG|maybe|1|SET:x:1:1"))
        assertNull(PairedAc.decode("LG|0|SET:2700:120:1"))   // the copies field is missing
        assertNull(PairedAc.decode("LG|0|3|"))
    }

    @Test
    fun calibrationNeedsAtLeastTwoOfTheThreePresses() {
        fun e(ms: Int, count: Int = 1) = BeepEvent(0, ms, 2_700, count)
        assertNull(BeepCalibration.setTemplate(listOf(e(120))))
        assertEquals(BeepTemplate(2_700, 120, 1), BeepCalibration.setTemplate(listOf(e(118), e(120), e(122))))
        assertEquals(BeepTemplate(2_700, 121, 1), BeepCalibration.setTemplate(listOf(e(120), e(90, count = 2), e(122))))
    }
}
