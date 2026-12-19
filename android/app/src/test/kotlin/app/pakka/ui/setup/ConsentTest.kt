package app.pakka.ui.setup

import app.pakka.alerts.HomeLabel
import app.pakka.alerts.Registration
import app.pakka.alerts.RelayAccount
import app.pakka.core.alerts.FaultType
import app.pakka.ui.MAIN
import app.pakka.ui.codeOnly
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConsentTest {
    private val account = RelayAccount(HomeLabel.NANI, Registration("h1", "tok", "K7PX2M9Q", "https://relay.example/c/ct1"))

    @Test
    fun theChildsQrOpensTheBotWithTheLinkCodeElseTheStatusPage() {
        assertEquals("https://t.me/PakkaBot?start=K7PX2M9Q", childLink(AlertsView("https://r", "PakkaBot", account, emptySet(), 0)))
        assertEquals("https://relay.example/c/ct1", childLink(AlertsView("https://r", null, account, emptySet(), 0)))
        assertNull(childLink(AlertsView("https://r", "PakkaBot", null, emptySet(), 0)))
    }

    @Test
    fun everyAlertTypeHasItsTextAndNoneHoldsANameOrATime() {
        assertEquals(FaultType.entries.toSet(), ALERT_TEXT.keys)
        ALERT_TEXT.values.forEach { t ->
            assertTrue(t.line.isNotBlank() && t.english.isNotBlank())
            assertTrue(Regex("\\d").find(t.line + t.english) == null, "no times or numbers: $t")
        }
        // The headline holds the home's label (a role word, never a name) and nothing else that varies.
        for (type in FaultType.entries) for (l in HomeLabel.entries) {
            val h = headline(type, l)
            assertTrue(labelName(l) in h && Regex("\\d").find(h) == null, h)
        }
        assertEquals("Nani", labelName(HomeLabel.NANI))
        assertEquals("Ghar", labelName(HomeLabel.GHAR))
    }

    /** The parent's Haan agrees to this text, so it is what the child's Telegram shows (relay/src/messages.ts, layout A). */
    @Test
    fun theAlertTextIsWhatTheChildsTelegramShows() {
        fun t(type: FaultType, l: HomeLabel = HomeLabel.MAA) = headline(type, l) to ALERT_TEXT.getValue(type).line
        assertEquals("Maa ka AC jawab nahi de raha" to "Pakka ko AC se jawab nahi mila.", t(FaultType.AC_NOT_RESPONDING))
        assertEquals("Maa ka TV jawab nahi de raha" to "Pakka ko TV se jawab nahi mila.", t(FaultType.TV_NOT_RESPONDING))
        assertEquals(
            "Bijli aane ke baad Maa ka AC wapas nahi chala" to "Bijli wapas aayi. Pakka ne AC chalana chaha, par AC se jawab nahi mila.",
            t(FaultType.POWER_RESTORE_FAILED),
        )
        assertEquals("Maa ke Pakka ka charger nikal gaya" to "Phone ab battery par chal raha hai.", t(FaultType.DOCK_UNPLUGGED))
        assertEquals("Ghar ke Pakka ka charger nikal gaya", headline(FaultType.DOCK_UNPLUGGED, HomeLabel.GHAR))
        assertEquals("Nani ka AC jawab nahi de raha", headline(FaultType.AC_NOT_RESPONDING, HomeLabel.NANI))
        assertEquals("Maa ko call karein.", callLine(HomeLabel.MAA))
        assertEquals("Ghar pe call karein.", callLine(HomeLabel.GHAR))
        assertEquals("Yeh raat mein hua tha. Pakka raat mein khabar nahi bhejta.", AlertsNight.LINE)
    }

    /**
     * A6: "Not an emergency service: call 112" is on the alerts screen once, at the top, before Register and before any
     * Haan. This reads the two sources (comments left out) because the line is a composable's text; if the copy moves to
     * string resources, move this check with it.
     */
    @Test
    fun theEmergencyLineIsOnTheAlertsScreenOnce() {
        val src = listOf("ConsentScreen.kt", "AlertTypesScreen.kt").joinToString("\n") { codeOnly(File(MAIN, "ui/setup/$it").readText()) }
        assertEquals(1, Regex("call 112").findAll(src).count(), "the 112 line, once")
        assertEquals(2, Regex("\\bEMERGENCY\\b").findAll(src).count(), "defined once and shown once")
    }

    @Test
    fun theFixedLinesUseTheRequiredWording() {
        assertEquals("AC, TV and fan control works offline; only alerts need data.", ConsentCopy.OFFLINE)
        assertTrue(ConsentCopy.EMERGENCY.startsWith("Not an emergency service: call 112."), ConsentCopy.EMERGENCY)
        assertTrue("Elderline 14567" in ConsentCopy.EMERGENCY)
        assertEquals("Turn alerts off", ConsentCopy.OFF_BUTTON)
    }

    @Test
    fun turningAlertsOffSaysWhoStopsHearingAndWhatKeepsWorking() {
        val body = ConsentCopy.offBody("Nani")
        assertEquals(2, Regex("Nani").findAll(body).count(), body)
        assertTrue("AC, TV and fan control keeps working" in body, body)
        assertFalse("relay" in body.lowercase(), body)
        assertFalse("pakka" in body.lowercase(), body)
        for (w in listOf(ConsentCopy.OFF_TITLE, ConsentCopy.OFF_CONFIRM, ConsentCopy.OFF_KEEP)) assertFalse("pakka" in w.lowercase(), w)
    }

    /** Phone test, 19 Dec: registered with no alert approved looked like "alerts on". The screen says so, above the Haan buttons. */
    @Test
    fun registeredWithNoAlertApprovedSaysNothingIsOnYet() {
        val line = ConsentCopy.noneOn("Maa")
        assertTrue(line.startsWith("No alert is on yet"), line)
        assertTrue("Maa" in line && "Haan" in line, line)
    }

    /** A home labelled Ghar is a house, and a house taps nothing: the lines that name who taps Haan say "the parent". */
    @Test
    fun aHomeLabelledGharNamesTheParentAsTheOneWhoTapsHaan() {
        assertEquals("Maa", whoSaysHaan(HomeLabel.MAA))
        assertEquals("the parent", whoSaysHaan(HomeLabel.GHAR))
        assertTrue("until the parent taps Haan" in ConsentCopy.noneOn(whoSaysHaan(HomeLabel.GHAR)))
        val off = ConsentCopy.offBody(labelName(HomeLabel.GHAR), whoSaysHaan(HomeLabel.GHAR))
        assertTrue("alerts about Ghar" in off && "the parent taps Haan" in off && "Ghar taps" !in off, off)
    }

    /** The headlines are Telegram's (layout A); the screen says so, since the child's page words them differently. */
    @Test
    fun theAlertTextSaysItIsWhatTelegramShows() {
        assertEquals("What the child's Telegram shows about Maa, and when", alertsHeading(HomeLabel.MAA))
    }
}
