package app.pakka.setup

import app.pakka.alerts.HomeLabel
import app.pakka.core.ir.Encoders
import app.pakka.core.ir.fan.FanEncoders
import app.pakka.core.ir.tv.StbEncoders
import app.pakka.core.ir.tv.TvEncoders
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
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
        assertEquals(SetupStep.DEVICES, f.next())
        assertEquals(SetupStep.FINISH, f.next())
        assertEquals(SetupStep.DEVICES, f.back())
        assertEquals(SetupStep.NEXT_STEPS, f.back())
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
        assertFalse("debug screen" in all, "the TV and fan are picked in setup (wizard step 8)")
        assertTrue("only \"AC not responding\"" in all, "the alert says exactly what goes")
        assertTrue("6 am" in all)
        for (banned in listOf("first", "zero-touch", "most ACs", "always valid", "DPDP", "proves", "all offline", "obeyed", "record", "safe")) {
            assertFalse(all.contains(banned, ignoreCase = true), "\"$banned\" in the setup copy")
        }
        for (window in listOf("button", "yes", "beep", "pairing", "power cut", "TV")) assertTrue(window in SetupCopy.MIC, "the mic text names the $window window")
        assertTrue(SetupCopy.ABOUT.any { "about 6 minutes" in it.english && "power-cut check" in it.english }, "C5: the restore window, and only after the check")
        assertTrue("does nothing on its own" in SetupCopy.DRILL.getValue(app.pakka.core.power.DrillCheck.Result.FAILED))
    }

    /** G7: one name per feature. The checks are "Display check" and "Power-cut check"; no second noun for either. */
    @Test
    fun featureNamesAreDisplayCheckAndPowerCutCheck() {
        val lists = listOf(true, false, null).flatMap { drill ->
            listOf(true, false).flatMap { crop ->
                SetupChecklist.items(
                    mic = true, ac = "LG", demo = false, crop = crop, tv = null, tvTested = false,
                    fan = null, fanTested = false, drill = drill, alerts = false,
                    stb = null, stbTested = false, favourites = 0,
                )
            }
        }
        val labels = lists.map { it.label }.toSet()
        assertTrue("Display check" in labels && "Power-cut check" in labels, "$labels")
        val words = lists.map { it.note } + SetupCopy.DRILL.values + SetupCopy.ABOUT.flatMap { listOf(it.english, it.hinglish) }
        for (w in words) for (bad in listOf("recovery", "crop")) assertFalse(w.contains(bad, ignoreCase = true), "\"$bad\" in \"$w\"")
        assertEquals(listOf("Passed", SetupCopy.powerCut(false), SetupCopy.powerCut(null)),
            listOf(true, false, null).map { d -> lists.first { it.label == "Power-cut check" && it.note == SetupCopy.powerCut(d) }.note },
            "the finish list uses the shared words")
    }

    @Test
    fun afterTheAcComeTheTvAndFanThenTheFinishList() {
        val f = SetupFlow({ true }, SetupStep.NEXT_STEPS)
        assertEquals(SetupStep.DEVICES, f.next())
        assertEquals(SetupStep.FINISH, f.next())
        assertEquals(SetupStep.FINISH, f.next(), "the last step stays")
        assertEquals(SetupStep.DEVICES, f.back())
        assertEquals(SetupStep.NEXT_STEPS, f.back())
    }

    @Test
    fun theFinishListSaysWhatIsDoneOffOrMissing() {
        val all = SetupChecklist.items(
            mic = true, ac = "LG", demo = false, crop = true, tv = "LG_TV", tvTested = true,
            fan = "ATOMBERG_FAN", fanTested = true, drill = true, alerts = true,
            stb = "TATA_PLAY", stbTested = true, favourites = 3, approvedAlerts = 2,
        )
        assertTrue(all.all { it.state == SetupChecklist.State.DONE }, "$all")
        assertEquals(listOf("Microphone", "AC", "Display check", "TV", "Set-top box", "Fan", "Power-cut check", "Alerts"), all.map { it.label })
        assertEquals("Tata Play, tested, 3 favourite channels", all.first { it.label == "Set-top box" }.note)

        val bare = SetupChecklist.items(
            mic = false, ac = null, demo = false, crop = false, tv = null, tvTested = false,
            fan = "ATOMBERG_FAN", fanTested = false, drill = false, alerts = false,
            stb = null, stbTested = false, favourites = 0,
        ).associate { it.label to it.state }
        assertEquals(SetupChecklist.State.OFF, bare["Set-top box"])
        assertEquals(SetupChecklist.State.MISSING, bare["Microphone"])
        assertEquals(SetupChecklist.State.MISSING, bare["AC"])
        assertEquals(SetupChecklist.State.OFF, bare["Display check"])
        assertEquals(SetupChecklist.State.OFF, bare["TV"], "no TV is a choice, not a gap")
        assertEquals(SetupChecklist.State.MISSING, bare["Fan"], "picked but not tested")
        assertEquals(SetupChecklist.State.MISSING, bare["Power-cut check"], "failed: recovery stays off")
        assertEquals(SetupChecklist.State.OFF, bare["Alerts"])

        val demo = SetupChecklist.items(
            mic = true, ac = null, demo = true, crop = false, tv = null, tvTested = false,
            fan = null, fanTested = false, drill = null, alerts = false,
            stb = null, stbTested = false, favourites = 0,
        ).associate { it.label to it.state }
        assertEquals(SetupChecklist.State.DONE, demo["AC"], "demo mode runs the virtual AC")
        assertEquals(SetupChecklist.State.OFF, demo["Power-cut check"], "not done: recovery stays off")
    }

    /** Phone test, 19 Dec: the home was registered but no alert type approved, and the list said "on". */
    @Test
    fun registeredWithNoAlertApprovedIsStillToDo() {
        fun alerts(registered: Boolean, approved: Int) = SetupChecklist.items(
            mic = true, ac = "LG", demo = false, crop = false, tv = null, tvTested = false,
            fan = null, fanTested = false, drill = null, alerts = registered,
            stb = null, stbTested = false, favourites = 0, approvedAlerts = approved,
        ).first { it.label == "Alerts" }
        val none = alerts(registered = true, approved = 0)
        assertEquals(SetupChecklist.State.MISSING, none.state)
        assertTrue("no alert is on yet" in none.note && "Haan" in none.note, none.note)
        assertEquals(SetupChecklist.Item("Alerts", SetupChecklist.State.DONE, "on for 1 kind"), alerts(registered = true, approved = 1))
        assertEquals("on for 3 kinds", alerts(registered = true, approved = 3).note)
        assertEquals(SetupChecklist.State.OFF, alerts(registered = false, approved = 0).state)
    }

    @Test
    fun theFinishListNamesTheAcBrandNotItsId() {
        val ac = SetupChecklist.items(
            mic = true, ac = "VOLTAS_122LZF", demo = false, crop = false, tv = null, tvTested = false,
            fan = null, fanTested = false, drill = null, alerts = false,
            stb = null, stbTested = false, favourites = 0,
        ).first { it.label == "AC" }
        assertEquals("Voltas", ac.note)
    }

    /** Demo mode sends only to the virtual AC, so a paired brand there is the virtual AC acting as it, and says so. */
    @Test
    fun inDemoModeTheFinishListSaysTheAcIsVirtual() {
        val ac = SetupChecklist.items(
            mic = true, ac = "VOLTAS_122LZF", demo = true, crop = false, tv = null, tvTested = false,
            fan = null, fanTested = false, drill = null, alerts = false,
            stb = null, stbTested = false, favourites = 0,
        ).first { it.label == "AC" }
        assertEquals(SetupChecklist.State.DONE, ac.state)
        assertTrue("virtual AC" in ac.note && "demo" in ac.note, ac.note)
        assertTrue("Voltas" in ac.note && "VOLTAS" !in ac.note, ac.note)
    }

    /** G1: an AC is named by its brand, never by a raw id; an id with no brand of its own reads as its leading word. */
    @Test
    fun acNamesNeverShowARawId() {
        for (id in Encoders.all.map { it.id } + Encoders.toggleOnly) {
            val name = SetupCopy.acName(id)
            assertTrue(Regex("^(LG|[A-Z][a-z]+)$").matches(name), "$id reads as \"$name\"")
        }
        assertEquals("LG", SetupCopy.acName("LG2"))
        assertEquals("Voltas", SetupCopy.acName("VOLTAS_122LZF"))
        assertEquals("Daikin", SetupCopy.acName("DAIKIN280"))
        assertEquals("Hitachi", SetupCopy.acName("HITACHI_AC1"))
        assertEquals("Whirlpool", SetupCopy.acName("WHIRLPOOL"))
    }

    @Test
    fun theFinishListCopyHasNoBannedClaims() {
        val words = SetupChecklist.items(
            mic = false, ac = null, demo = false, crop = false, tv = "LG_TV", tvTested = false,
            fan = null, fanTested = false, drill = null, alerts = false,
            stb = "TATA_PLAY", stbTested = true, favourites = 0,
        ).joinToString(" ") { it.label + " " + it.note } + " " + SetupCopy.DEVICES_TV + " " + SetupCopy.DEVICES_FAN + " " + SetupCopy.DEVICES_STB + " " + SetupCopy.DEVICES_FAVOURITES
        for (banned in listOf("first", "zero-touch", "always valid", "all offline", "obeyed")) assertFalse(banned in words.lowercase(), banned)
    }

    @Test
    fun everyDeviceHasANameForTheChild() {
        val ids = TvEncoders.all.map { it.id } + StbEncoders.all.map { it.id } + FanEncoders.all.map { it.id }
        for (id in ids) assertNotEquals(id, SetupCopy.name(id), id)
        assertEquals("Sony", SetupCopy.name("SONY_TV"))
    }

    @Test
    fun aFavouriteChannelIsOneToFourDigits() {
        assertEquals("105", Favourites.clean(" 105 "))
        assertEquals("1", Favourites.clean("1"))
        assertEquals("1001", Favourites.clean("1001"))
        assertEquals(null, Favourites.clean(""))
        assertEquals(null, Favourites.clean("10012"), "five digits is not a channel")
        assertEquals(null, Favourites.clean("1o5"))
        assertEquals(5, Favourites.SLOTS)
    }
}
