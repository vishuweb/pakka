package app.pakka.core.tv

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A14 Step 1: FR-TV-2 and FR-TV-3 on mic levels in dBFS. */
class SoundCheckTest {
    @Test
    fun soundIsPresentFromTheThresholdUp() {
        assertTrue(SoundCheck.present(SoundCheck.PRESENT_DB))
        assertTrue(SoundCheck.present(-30.0))
        assertFalse(SoundCheck.present(SoundCheck.PRESENT_DB - 0.1))
        assertFalse(SoundCheck.present(-120.0))
    }

    @Test
    fun aToggleGoesOnlyWhenTheSoundSaysTheOppositeState() {
        assertTrue(SoundCheck.shouldSendPower(on = false, discrete = false, soundPresent = true))
        assertFalse(SoundCheck.shouldSendPower(on = false, discrete = false, soundPresent = false))
        assertTrue(SoundCheck.shouldSendPower(on = true, discrete = false, soundPresent = false))
        assertFalse(SoundCheck.shouldSendPower(on = true, discrete = false, soundPresent = true))
        assertFalse(SoundCheck.shouldSendPower(on = true, discrete = false, soundPresent = null), "no mic: no blind toggle")
    }

    @Test
    fun aDiscreteCodeAlwaysGoes() {
        for (on in listOf(true, false)) for (s in listOf(true, false, null)) {
            assertTrue(SoundCheck.shouldSendPower(on, discrete = true, soundPresent = s))
        }
    }

    @Test
    fun aChangeCountsOnlyInTheExpectedDirectionAndSize() {
        assertTrue(SoundCheck.moved(-70.0, -64.0, up = true, minDb = 6.0))
        assertFalse(SoundCheck.moved(-70.0, -64.1, up = true, minDb = 6.0))
        assertFalse(SoundCheck.moved(-40.0, -70.0, up = true, minDb = 6.0))
        assertTrue(SoundCheck.moved(-40.0, -70.0, up = false, minDb = 6.0))
        assertFalse(SoundCheck.moved(-70.0, -40.0, up = false, minDb = 6.0))
    }
}
