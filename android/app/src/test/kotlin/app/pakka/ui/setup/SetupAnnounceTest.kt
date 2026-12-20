package app.pakka.ui.setup

import app.pakka.ui.MAIN
import app.pakka.ui.codeOnly
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What TalkBack reads out on its own on the setup screens. A live region is announced when the words of a node that is
 * already on screen change, not when a new node appears, so each one stays put while its words change. Reads the sources.
 */
class SetupAnnounceTest {
    private fun code(name: String) = codeOnly(File(MAIN, "ui/setup/$name").readText())

    /** W1: the note is one node for the whole check (waiting, power seen off, the result), so the result is read out. */
    @Test
    fun theDrillNoteIsOneLiveRegionWhoseWordsChange() {
        val drill = code("DrillScreen.kt")
        assertEquals(1, Regex("""liveRegion = """).findAll(drill).count(), "one live region")
        assertTrue(
            drill.contains("clearAndSetSemantics { contentDescription = note; liveRegion = LiveRegionMode.Polite }"),
            "the region carries the note's words itself",
        )
    }

    /**
     * P2: the mic listens for the AC's beep right after each pairing stage begins (putting the AC back opens it at once),
     * so nothing on the progress is read out on its own. The result is announced as a new pane: the mic has closed by then.
     */
    @Test
    fun pairingAnnouncesNothingWhileTheMicListens() {
        val pairing = code("PairingScreen.kt")
        assertFalse(pairing.contains("liveRegion"), "no live region while pairing runs")
        assertTrue(pairing.contains("paneTitle = v.title"), "the result is announced when it appears")
    }
}
