package app.pakka.ui.setup

import app.pakka.camera.DisplayCheck
import app.pakka.setup.SetupCopy
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** C1, C2, C5: the display check's picture size, its status words, and turning it off. */
class DisplayCheckScreenTest {
    @Test
    fun statusWordsAreOffOnOrNeedsSettingAgain() {
        assertEquals("Off", SetupCopy.displayCheck(DisplayCheck.Off))
        assertEquals("On (showed 26)", SetupCopy.displayCheck(DisplayCheck.On(26)))
        assertEquals("Needs setting again", SetupCopy.displayCheck(DisplayCheck.NeedsSetting))
        val words = listOf(DisplayCheck.Off, DisplayCheck.On(26), DisplayCheck.NeedsSetting).map(SetupCopy::displayCheck) +
            SetupCopy.DISPLAY_CHECK_AGAIN
        for (w in words) for (bad in listOf("crop", "frame", "pakka")) assertFalse(w.contains(bad, ignoreCase = true), "\"$w\" has \"$bad\"")
    }

    @Test
    fun onAnUpright360dpPhoneThePictureFitsTheWidth() {
        val (w, h) = cropPictureDp(328f, 780f, 0.75f)
        assertTrue(w <= 328f, "$w")
        assertTrue(h <= 0.7f * 780f + 0.01f, "$h")
        assertTrue(abs(w / h - 0.75f) < 0.001f, "the frame's shape is kept: $w x $h")
    }

    @Test
    fun onALandscapePhoneThePictureFitsTheHeight() {
        val (w, h) = cropPictureDp(688f, 360f, 4f / 3)
        assertEquals(336f, w, 0.01f)
        assertEquals(252f, h, 0.01f)
    }

    @Test
    fun onABigScreenItStopsAt640() {
        val (w, h) = cropPictureDp(1000f, 1200f, 4f / 3)
        assertEquals(640f, w, 0.01f)
        assertEquals(480f, h, 0.01f)
    }

    @Test
    fun turningOffSaysTheBeepStillChecksAndNothingElse() {
        val text = SetupCopy.TURN_OFF_DISPLAY_TEXT
        assertTrue("beep" in text && "deleted" in text, text)
        for (bad in listOf("crop", "pakka", "safe", "record")) assertFalse(text.contains(bad, ignoreCase = true), "\"$bad\" in \"$text\"")
        assertEquals("Turn off display check", SetupCopy.TURN_OFF_DISPLAY)
        assertEquals("Turn off the display check?", SetupCopy.TURN_OFF_DISPLAY_TITLE)
        assertEquals("Display check is off. AC commands are checked by their beep.", SetupCopy.DISPLAY_OFF_NOTE)
    }
}
