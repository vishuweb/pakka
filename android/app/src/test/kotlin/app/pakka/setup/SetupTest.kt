package app.pakka.setup

import app.pakka.alerts.HomeLabel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A16 (Round 2): the consent screen, the mic disclosure before the system prompt (FR-PRIV-5) and the demo profile. */
class SetupTest {
    private class MemStore : SetupStore {
        var doneAt: Long? = null
        var p: Profile? = null
        override fun done() = doneAt != null
        override fun finish(nowMs: Long) { doneAt = nowMs }
        override fun profile() = p
        override fun save(p: Profile) { this.p = p }
        override fun reset() { doneAt = null }
    }

    @Test
    fun theConsentScreenComesFirstAndTheMicDisclosureBeforeThePrompt() {
        var granted = false
        val f = SetupFlow(micGranted = { granted })
        assertEquals(SetupStep.ABOUT, f.step)
        assertEquals(SetupStep.MIC, f.next())
        assertEquals(SetupStep.PROFILE, f.next(), "the mic step moves on whether access was given or not")
        assertEquals(SetupStep.NEXT_STEPS, f.next())
        assertEquals(SetupStep.NEXT_STEPS, f.next(), "the last step stays")
        assertEquals(SetupStep.PROFILE, f.back())
        assertEquals(SetupStep.MIC, f.back())
        assertEquals(SetupStep.ABOUT, f.back())
        assertEquals(SetupStep.ABOUT, f.back())
        granted = true
        assertEquals(SetupStep.PROFILE, f.next(), "with access already given there is no mic step")
        assertEquals(SetupStep.ABOUT, f.back())
        assertEquals(SetupStep.PROFILE, SetupFlow({ false }, SetupStep.NEXT_STEPS).back(), "the wizard resumes where it was")
        assertEquals(SetupStep.MIC, SetupFlow({ false }, SetupStep.PROFILE).back())
    }

    @Test
    fun withSetupDoneButNoMicOnlyTheDisclosureIsShown() {
        assertEquals(SetupFlow.Start.DOCK, SetupFlow.start(done = true, micGranted = true))
        assertEquals(SetupFlow.Start.MIC_ONLY, SetupFlow.start(done = true, micGranted = false))
        assertEquals(SetupFlow.Start.WIZARD, SetupFlow.start(done = false, micGranted = true))
    }

    @Test
    fun theDemoProfileIsMaaAndFinishingIsRemembered() {
        val s = MemStore()
        assertFalse(s.done())
        assertNull(s.profile())
        s.save(Profile.DEMO)
        assertEquals(HomeLabel.MAA, s.profile()?.label)
        s.finish(1_797_582_600_000L)
        assertTrue(s.done())
        s.reset()
        assertFalse(s.done())
        assertEquals(Profile.DEMO, s.profile(), "setting up again keeps the profile")
        assertEquals(HomeLabel.PAPA, Profile.decode(Profile(HomeLabel.PAPA).encode())?.label)
        assertNull(Profile.decode("nonsense"))
    }

    @Test
    fun theCopySaysWhatThisBuildDoesAndNoBannedClaims() {
        val all = (SetupCopy.ABOUT.flatMap { listOf(it.english, it.hinglish) } + SetupCopy.MIC + SetupCopy.PLACEMENT + SetupCopy.DRILL.values)
            .joinToString("\n")
        assertTrue("Not an emergency service: call 112" in all)
        assertTrue("AC, TV and fan control works offline; only alerts need data" in all)
        assertFalse("TV and fan control come later" in all, "A14 built them")
        assertTrue("face down" in all && "Phone ulta kar dein to chup" in all, "C6, chup (A17)")
        assertTrue("only \"AC not responding\"" in all, "the alert says exactly what goes")
        assertTrue("6 am" in all)
        for (banned in listOf("first", "zero-touch", "most ACs", "always valid", "DPDP", "proves", "all offline", "obeyed", "record", "safe")) {
            assertFalse(all.contains(banned, ignoreCase = true), "\"$banned\" in the setup copy")
        }
        for (window in listOf("button", "yes", "beep", "pairing", "power cut", "TV")) assertTrue(window in SetupCopy.MIC, "the mic text names the $window window")
        assertTrue(SetupCopy.ABOUT.any { "about 6 minutes" in it.english && "power-cut check" in it.english }, "C5: the restore window, and only after the check")
        assertTrue("stays off" in SetupCopy.DRILL.getValue(app.pakka.core.power.DrillCheck.Result.FAILED))
    }
}
