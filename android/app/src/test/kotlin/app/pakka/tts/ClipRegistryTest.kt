package app.pakka.tts

import app.pakka.core.nlu.Clip
import app.pakka.core.nlu.DayPart
import app.pakka.core.nlu.ReadBack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Plan 2 A6 Step 1: every clip the dock can say has a recording (UI-UX §5.2 is the source). */
class ClipRegistryTest {
    private val registry = ClipRegistry()

    @Test
    fun everyCorePhraseHasARecording() {
        val missing = ReadBack.ALL_PHRASE_IDS.filter { !registry.has(Clip.Phrase(it)) }
        assertEquals(emptyList(), missing)
    }

    @Test
    fun everyVoiceLineFragmentHasARecording() {
        val missing = VoiceLines.FRAGMENTS.filter { !registry.has(Clip.Phrase(it)) }
        assertEquals(emptyList(), missing)
    }

    @Test
    fun numbersAndClockHoursHaveRecordings() {
        assertTrue((1..30).all { registry.has(Clip.Num(it)) })
        val hours = listOf(
            DayPart.SUBAH to (4..11), DayPart.DOPAHAR to listOf(12, 1, 2, 3),
            DayPart.SHAAM to (4..7), DayPart.RAAT to listOf(8, 9, 10, 11, 12, 1, 2, 3),
        )
        for ((part, hs) in hours) for (h in hs) assertTrue(registry.has(Clip.Hour(h, part)), "$part $h")
    }

    @Test
    fun everyVoiceLineIsBuiltOnlyFromRecordedClips() {
        val lines = VoiceLines.samples()
        assertEquals(VoiceLines.IDS, lines.keys, "one sample per line V02..V30 the dock uses")
        for ((id, clips) in lines) {
            assertTrue(clips.isNotEmpty(), id)
            for (c in clips) assertTrue(registry.has(c), "$id: $c")
        }
    }

    @Test
    fun resourceNames() {
        assertEquals("p_sone_wala", ClipRegistry.nameOf(Clip.Phrase("sone_wala")))
        assertEquals("n26", ClipRegistry.nameOf(Clip.Num(26)))
        assertEquals("h_subah_4", ClipRegistry.nameOf(Clip.Hour(4, DayPart.SUBAH)))
    }

    @Test
    fun resultLinesMatchTheCopyDeck() {
        assertEquals(
            listOf(Clip.Phrase("ac_pe"), Clip.Num(26), Clip.Phrase("hai_pakka"), Clip.Hour(4, DayPart.SUBAH), Clip.Phrase("band_hoga")),
            VoiceLines.v07(26, Clip.Hour(4, DayPart.SUBAH)),
        )
        assertEquals(
            listOf(Clip.Phrase("ac_ne_beep_kiya"), Clip.Num(26), Clip.Phrase("bheja_hai")),
            VoiceLines.v08(26, null),
        )
        // V12: the bracket plays only when alerts are on; "bata diya" only after the relay confirmed delivery.
        assertEquals(
            listOf(Clip.Phrase("ac_ne_jawab_nahi"), Clip.Phrase("do_baar_bheja"), Clip.Phrase("remote_se"), Clip.Num(26), Clip.Phrase("kar_lijiye")),
            VoiceLines.v12(26, VoiceLines.Alert.OFF),
        )
        assertEquals(listOf(Clip.Phrase("naam"), Clip.Phrase("ko_bata_diya")), VoiceLines.v12(26, VoiceLines.Alert.DELIVERED).takeLast(2))
        assertEquals(listOf(Clip.Phrase("naam"), Clip.Phrase("ko_khabar_jayegi")), VoiceLines.v12(26, VoiceLines.Alert.QUEUED).takeLast(2))
    }

    @Test
    fun onlyV07SaysPakka() {
        for ((id, clips) in VoiceLines.samples()) {
            if (id == "V07") continue
            assertTrue(clips.none { it == Clip.Phrase("hai_pakka") }, id)
        }
    }
}
