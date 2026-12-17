package app.pakka.core.model

import kotlin.test.Test
import kotlin.test.assertEquals

class AcStateTest {
    @Test fun `requested fields win, the rest come from the base`() {
        val base = AcState(true, AcMode.DRY, 24, FanLevel.HIGH, swing = true, sleep = false)
        val out = base.with(AcPatch(tempC = 26, sleep = true))
        assertEquals(AcState(true, AcMode.DRY, 26, FanLevel.HIGH, swing = true, sleep = true), out)
    }

    @Test fun `comfort state is cool 26 auto`() {
        assertEquals(AcMode.COOL, AcState.COMFORT.mode)
        assertEquals(26, AcState.COMFORT.tempC)
    }
}