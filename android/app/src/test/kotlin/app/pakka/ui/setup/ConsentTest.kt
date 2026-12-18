package app.pakka.ui.setup

import app.pakka.alerts.HomeLabel
import app.pakka.alerts.Registration
import app.pakka.alerts.RelayAccount
import app.pakka.core.alerts.FaultType
import kotlin.test.Test
import kotlin.test.assertEquals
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
            assertTrue(t.hinglish.isNotBlank() && t.english.isNotBlank())
            assertTrue(Regex("\\d").find(t.hinglish + t.english) == null, "no times or numbers: $t")
        }
        assertEquals("Nani", labelName(HomeLabel.NANI))
        assertEquals("Ghar", labelName(HomeLabel.GHAR))
    }
}
