package app.pakka.alerts

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RelayDefaultsTest {
    private val built = "https://built.example"

    @Test
    fun aSavedAddressWinsOverTheBuiltInOne() {
        assertEquals("https://mine.example", RelayDefaults.pick("https://mine.example", built))
        assertEquals("https://mine.example", RelayDefaults.pick("  https://mine.example ", built))
    }

    @Test
    fun aBlankSavedAddressFallsBackToTheBuild() {
        assertEquals(built, RelayDefaults.pick(null, built))
        assertEquals(built, RelayDefaults.pick("  ", built))
        assertEquals(built, RelayDefaults.pick(null, " $built "))
    }

    @Test
    fun noAddressAnywhereMeansNone() {
        assertNull(RelayDefaults.pick(null, ""))
        assertNull(RelayDefaults.pick("", " "))
    }

    @Test
    fun theBotNameLosesItsAt() {
        assertEquals("ExampleHomeBot", RelayDefaults.pickBot("@ExampleHomeBot", ""))
        assertEquals("ExampleHomeBot", RelayDefaults.pickBot(null, "ExampleHomeBot"))
        assertEquals("ExampleHomeBot", RelayDefaults.pickBot(null, "@ExampleHomeBot"))
        assertNull(RelayDefaults.pickBot(" ", ""))
    }

    /**
     * A registered home stays on the host it registered at, whatever a later APK has built in or Developer saved, so the
     * device token never goes to another host, and a build without the address still reaches the home's own.
     */
    @Test
    fun aRegisteredHomeKeepsTheAddressItRegisteredAt() {
        val at = "https://old.example"
        assertEquals(at, RelayDefaults.inEffect(at, null, "https://new.example"), "a rebuild with another address")
        assertEquals(at, RelayDefaults.inEffect(at, null, ""), "a build with no address at all")
        assertEquals(at, RelayDefaults.inEffect(at, "https://mine.example", built))
        assertEquals("ExampleHomeBot", RelayDefaults.inEffectBot("@ExampleHomeBot", null, "OtherAlertBot"))
    }

    @Test
    fun beforeRegisteringTheSavedOrBuiltAddressApplies() {
        assertEquals(built, RelayDefaults.inEffect(null, null, built))
        assertEquals(built, RelayDefaults.inEffect(" ", null, built), "a home registered by an older version pinned nothing")
        assertEquals("https://mine.example", RelayDefaults.inEffect(null, "https://mine.example", built))
        assertNull(RelayDefaults.inEffect(null, null, ""))
        assertEquals("OtherAlertBot", RelayDefaults.inEffectBot(null, null, "OtherAlertBot"))
    }

    @Test
    fun changingTheAddressWhileRegisteredIsRefused() {
        assertNotNull(RelaySetup.problem("https://x.example", "", registered = true))
        assertNotNull(RelaySetup.problem("", "", registered = true), "nothing changes while registered")
    }

    @Test
    fun plainHttpOnlyToTheLan() {
        assertNotNull(RelaySetup.problem("http://relay.example", "", registered = false))
        assertNull(RelaySetup.problem("http://192.168.1.5:8787", "", registered = false))
        assertNull(RelaySetup.problem("https://relay.example", "ExampleHomeBot", registered = false))
        assertNull(RelaySetup.problem("", "", registered = false), "blank means the build's own values")
        assertNotNull(RelaySetup.problem("", "Pakka Bot", registered = false))
        assertNull(RelaySetup.problem("", "@ExampleHomeBot", registered = false), "a leading @ is dropped when saved")
    }

    @Test
    fun botNamesFollowTelegramsRule() {
        assertTrue(RelaySetup.botOk("ExampleHomeBot"))
        assertTrue(RelaySetup.botOk("pakka_alerts_bot"))
        assertFalse(RelaySetup.botOk("abot"), "shorter than 5")
        assertFalse(RelaySetup.botOk("Pakka Bot"))
        assertFalse(RelaySetup.botOk("PakkaAlerts"), "must end in bot")
        assertFalse(RelaySetup.botOk("a".repeat(30) + "bot"), "longer than 32")
    }

    /** The failure words the child sees name what happened, in plain words. */
    @Test
    fun theRegisterWordsAvoidDeveloperWords() {
        val words = listOf(RelaySetup.MISSING, RelaySetup.NOT_ALLOWED, RelaySetup.NOT_REGISTERED, RelaySetup.NOT_SEALED, RelaySetup.REGISTERED)
        for (w in words) {
            assertFalse("relay" in w.lowercase(), w)
            assertFalse("this build" in w.lowercase(), w)
        }
        assertTrue(RelaySetup.REGISTERED.startsWith("Registered"), "the alerts screen's ok-check reads this prefix")
    }

    /**
     * The hosted relay's address and the bot's name come only from ~/.gradle/gradle.properties (pakka.relay.url and
     * pakka.relay.bot). The repo is public, so neither the build script nor the project's properties may carry them.
     */
    @Test
    fun theRepoCarriesNoRelayAddress() {
        val script = File("build.gradle.kts")
        assertTrue(script.isFile, "run from the app module")
        val text = script.readText()
        assertFalse("workers.dev" in text)
        assertTrue(text.contains("quotedProp(\"pakka.relay.url\")") && text.contains("quotedProp(\"pakka.relay.bot\")"))
        for (line in text.lines().filter { "relay" in it.lowercase() }) {
            assertFalse("https://" in line || "http://" in line, line)
        }
        val props = File("../gradle.properties").readText()
        assertFalse("pakka.relay" in props, "set the relay in ~/.gradle/gradle.properties, not the repo")
        assertFalse("workers.dev" in File("../../relay/README.md").readText())
    }
}
