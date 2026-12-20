package app.pakka.setup

import app.pakka.alerts.HomeLabel
import app.pakka.core.ir.Encoders
import app.pakka.core.ir.fan.FanEncoders
import app.pakka.core.ir.tv.StbEncoders
import app.pakka.core.ir.tv.TvEncoders
import app.pakka.core.model.CommandIntent
import app.pakka.core.nlu.IntentGrammar
import app.pakka.core.nlu.Phrases
import app.pakka.core.nlu.Understood
import app.pakka.ui.MAIN
import app.pakka.ui.codeOnly
import app.pakka.ui.dock.DeviceGlyph
import app.pakka.ui.dock.DockUiState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A16 and batch 6: the first run (You · Mic · Stand · AC, the try, the finish page), the mic page before the system prompt (FR-PRIV-5), and its copy. */
class SetupTest {
    private class MemStore : SetupStore {
        var doneAt: Long? = null
        var p: Profile? = null
        override fun done() = doneAt != null
        override fun finish(nowMs: Long) { doneAt = nowMs }
        override fun profile() = p
        override fun save(p: Profile) { this.p = p }
        val skips = mutableSetOf<LaterItem>()
        override fun reset() { doneAt = null; skips.clear() }
        override fun skipped(): Set<LaterItem> = skips.toSet()
        override fun skip(item: LaterItem) { skips += item }
    }

    /** S3: You · Mic · Stand · AC, then the try (only with an AC) and the finish page. */
    @Test
    fun theFirstRunIsYouMicStandAcThenTheTryThenFinish() {
        var granted = false
        var ac = false
        val f = SetupFlow(micGranted = { granted }, acReady = { ac })
        assertEquals(SetupStep.ABOUT, f.step)
        assertEquals(
            listOf(SetupStep.PROFILE, SetupStep.MIC, SetupStep.STAND, SetupStep.AC, SetupStep.FINISH), List(5) { f.next() },
            "with no AC there is nothing to try",
        )
        assertEquals(SetupStep.FINISH, f.next(), "the last step stays")
        assertEquals(SetupStep.AC, f.back(), "with no AC, back from the finish page is the AC page")
        ac = true
        assertEquals(SetupStep.TRY, f.next())
        assertEquals(SetupStep.FINISH, f.next())
        assertEquals(
            listOf(SetupStep.TRY, SetupStep.AC, SetupStep.STAND, SetupStep.MIC, SetupStep.PROFILE, SetupStep.ABOUT, SetupStep.ABOUT),
            List(7) { f.back() },
        )
        granted = true
        assertEquals(SetupStep.PROFILE, f.next())
        assertEquals(SetupStep.STAND, f.next(), "with access already given there is no mic page")
        assertEquals(SetupStep.PROFILE, f.back())
        assertEquals(SetupStep.PROFILE, SetupFlow({ true }, SetupStep.MIC).back(), "on the mic page, Back is the profile")
        assertEquals(SetupStep.STAND, SetupFlow({ true }, SetupStep.MIC).next(), "the mic page moves on once access is given")
        assertEquals(SetupStep.STAND, SetupFlow({ false }, SetupStep.AC).back(), "the wizard resumes where it was")
    }

    /**
     * FR-PRIV-5: the system mic prompt opens only from the mic page's 'Allow microphone' (the wizard's MIC step, or the
     * mic page alone after setup), with the three rows on screen above it. The AC page sends the child there instead.
     */
    @Test
    fun theSystemMicPromptOpensOnlyFromTheMicPage() {
        val wizard = codeOnly(File(MAIN, "ui/setup/SetupWizard.kt").readText())
        val calls = Regex("""\bonAskMic\(\)""").findAll(wizard).toList()
        assertEquals(2, calls.size, "the wizard's MIC page and the mic page alone")
        for (c in calls) {
            val before = wizard.substring(maxOf(0, c.range.first - 160), c.range.first)
            assertTrue("SetupCopy.MIC_ALLOW" in before, "only from 'Allow microphone': $before")
        }
        val activity = codeOnly(File(MAIN, "dock/DockActivity.kt").readText())
        val launches = Regex("""askMic\.launch""").findAll(activity).count()
        assertEquals(launches, Regex("""onAskMic = \{ askMic\.launch""").findAll(activity).count(), "only through onAskMic")
        val acPage = wizard.substringAfter("SetupStep.AC ->").substringBefore("SetupStep.TRY ->")
        assertFalse("onAskMic" in acPage, "the AC page goes to the mic page, it never asks")
        assertTrue("go(SetupStep.MIC)" in acPage, acPage)
    }

    @Test
    fun theStepBarHasFourPartsAndSaysWhichStep() {
        assertEquals(listOf("You", "Mic", "Stand", "AC"), SetupBar.of(SetupStep.ABOUT)?.labels)
        val text = SetupStep.entries.associateWith { SetupBar.of(it)?.text }
        assertEquals("Step 1 of 4", text[SetupStep.ABOUT])
        assertEquals("Step 1 of 4", text[SetupStep.PROFILE])
        assertEquals("Step 2 of 4", text[SetupStep.MIC])
        assertEquals("Step 3 of 4", text[SetupStep.STAND])
        assertEquals("Step 4 of 4", text[SetupStep.AC])
        assertEquals("Step 4 of 4", text[SetupStep.TRY])
        assertNull(text[SetupStep.FINISH], "the finish page comes after the four steps")
        assertEquals("Step 3 of 4: Stand", SetupBar.of(SetupStep.STAND)?.spoken)
    }

    private fun facts(
        acReady: Boolean = true, picked: Int = 0, untested: Int = 0, displayAvailable: Boolean = true, displaySetUp: Boolean = false,
        alertsOn: Boolean = false, drill: Boolean? = null, skipped: Set<LaterItem> = emptySet(),
    ) = FinishLater.Facts(acReady, picked, untested, displayAvailable, displaySetUp, alertsOn, drill, skipped)

    @Test
    fun finishLaterCountsWhatIsLeft() {
        val paired = FinishLater.left(facts())
        assertEquals(listOf(LaterItem.DEVICES, LaterItem.DISPLAY, LaterItem.ALERTS, LaterItem.POWER_CUT), paired)
        assertEquals("Finish setting up · 4 left", FinishLater.title(paired.size))
        assertFalse(LaterItem.DISPLAY in FinishLater.left(facts(displayAvailable = false)), "demo has no display check")
        assertEquals(listOf(LaterItem.AC, LaterItem.DEVICES, LaterItem.ALERTS), FinishLater.left(facts(acReady = false)))
        assertFalse(LaterItem.POWER_CUT in FinishLater.left(facts(drill = false)), "a failed check is a result, not left")
        assertTrue(LaterItem.DEVICES in FinishLater.left(facts(picked = 1, untested = 1)), "picked but not tested")
        assertFalse(LaterItem.DEVICES in FinishLater.left(facts(picked = 2, untested = 0)))
        assertFalse(LaterItem.ALERTS in FinishLater.left(facts(skipped = setOf(LaterItem.ALERTS))), "a skipped row goes")
        assertTrue(FinishLater.left(facts(picked = 1, displaySetUp = true, alertsOn = true, drill = true)).isEmpty())
    }

    @Test
    fun skippingIsRememberedUntilSetUpAgain() {
        val s = MemStore()
        s.save(Profile.DEMO)
        s.skip(LaterItem.DISPLAY)
        s.skip(LaterItem.ALERTS)
        assertEquals(setOf(LaterItem.DISPLAY, LaterItem.ALERTS), s.skipped())
        s.reset()
        assertTrue(s.skipped().isEmpty(), "set up again brings every row back")
        assertEquals(Profile.DEMO, s.profile())
    }

    @Test
    fun theLaterCopyHasNoDeveloperWordsOrBannedClaims() {
        assertEquals(LaterItem.entries.toSet(), FinishLater.COPY.keys)
        val all = FinishLater.COPY.values.joinToString("\n") { it.title + " " + it.line }
        for (bad in listOf("relay", "crop", "frame", "probe", "family", "emitter", "this build", "first", "zero-touch", "always valid", "all offline", "obeyed")) {
            assertFalse(all.contains(bad, ignoreCase = true), "\"$bad\" in the card copy")
        }
        assertTrue("Needs data" in FinishLater.COPY.getValue(LaterItem.ALERTS).line && "parent agrees" in FinishLater.COPY.getValue(LaterItem.ALERTS).line)
        assertTrue("Checks whether" in FinishLater.COPY.getValue(LaterItem.POWER_CUT).line, "promises nothing")
    }

    /** M1: the short mic page, with the full list one tap away. */
    @Test
    fun theMicSummaryClaimsNoOnlyAndNamesThePowerCut() {
        assertEquals(3, SetupCopy.MIC_ROWS.size)
        for (r in SetupCopy.MIC_ROWS) for (w in listOf("sirf", "only", "never")) {
            assertFalse((r.hinglish + " " + r.english).contains(w, ignoreCase = true), "\"$w\" in $r")
        }
        assertTrue(SetupCopy.MIC_ROWS.any { "power cut" in it.english })
        assertEquals("Kab sunta hai?", SetupCopy.MIC_MORE)
    }

    /** S9: the stand page. */
    @Test
    fun thePlacementCopyNamesTheBackTheScreenAndTheDistance() {
        assertEquals(3, SetupCopy.PLACEMENT.size)
        val lines = SetupCopy.PLACEMENT.joinToString(" ")
        for (w in listOf("AC", "pillow", "1.5 m")) assertTrue(w in lines, w)
        assertEquals("1.5 m tak", SetupCopy.PLACEMENT_LABEL)
        assertTrue("1.5 metres" in SetupCopy.PLACEMENT_PICTURE)
    }

    /** S1: three short cards, with the offline line and the 112 line on the first page. */
    @Test
    fun theWelcomeIsThreeShortCardsWithTheOfflineAnd112Lines() {
        assertEquals(3, SetupCopy.WELCOME.size)
        assertEquals(listOf("Dabaiye, phir boliye", "AC, TV, pankha", "Awaaz isi phone par rehti hai"), SetupCopy.WELCOME.map { it.hinglish })
        for (c in SetupCopy.WELCOME) assertTrue(c.hinglish.split(' ').size <= 6, c.hinglish)
        val english = SetupCopy.WELCOME.joinToString(" ") { it.english } + " " + SetupCopy.WELCOME_FOOT
        assertTrue("AC, TV and fan control works offline; only alerts need data" in english)
        assertTrue("Not an emergency service: call 112" in english)
    }

    @Test
    fun noGenderedFormsInTheParentsLines() {
        val gendered = Regex("(raha|rahi) (hoon|hun)|karunga|karungi|bhejunga|bhejungi")
        val lines = SetupCopy.WELCOME.map { it.hinglish } + SetupCopy.MIC_ROWS.map { it.hinglish } + SetupCopy.CHUP
        for (l in lines) assertFalse(gendered.containsMatchIn(l.lowercase()), l)
    }

    /** S8: the coached words work on the fixed phrases, without the model. */
    @Test
    fun theTryPhraseIsOneTheGrammarKnows() {
        val m = IntentGrammar(Phrases.DEFAULT).match(TRY_PHRASE.lowercase())
        assertEquals(Understood.Matched(CommandIntent.AC_SET_TEMP, mapOf("temp" to 24)), m)
    }

    @Test
    fun onlyTheAcConfirmingCountsAsATry() {
        assertEquals(TryOutcome.Display(24), TryOutcome.next(null, DockUiState.Verified(24)))
        assertEquals(TryOutcome.Beep(24), TryOutcome.next(null, DockUiState.Acknowledged(24)))
        assertNull(TryOutcome.next(null, DockUiState.Acknowledged(null, DeviceGlyph.TV)))
        val noBeep = TryOutcome.next(null, DockUiState.SentUnconfirmed(DeviceGlyph.AC, 24))
        assertEquals(TryOutcome.NoBeep, noBeep)
        assertFalse(noBeep!!.confirmed)
        assertNull(TryOutcome.next(null, DockUiState.SentUnconfirmed(DeviceGlyph.FAN, 2)))
        assertEquals(TryOutcome.NoAnswer, TryOutcome.next(null, DockUiState.Failed(DeviceGlyph.AC)))
        assertEquals(TryOutcome.Beep(24), TryOutcome.next(TryOutcome.Beep(24), DockUiState.Failed(DeviceGlyph.AC)), "a confirmed try stays")
        assertEquals(TryOutcome.Beep(24), TryOutcome.next(TryOutcome.NoBeep, DockUiState.Acknowledged(24)))
        assertNull(TryOutcome.next(null, DockUiState.IdleDay(null)))
    }

    @Test
    fun theTryLinesSayOnlyWhatWasObserved() {
        val beep = TryOutcome.line(TryOutcome.Beep(24), demo = false)
        assertTrue("received the command" in beep, beep)
        val lines = listOf(TryOutcome.Beep(24), TryOutcome.Display(24), TryOutcome.NoBeep, TryOutcome.NoAnswer)
            .flatMap { listOf(TryOutcome.line(it, false), TryOutcome.line(it, true)) }
        for (l in lines) for (w in listOf("pakka", "confirmed", "worked", "success")) assertFalse(l.contains(w, ignoreCase = true), "\"$w\" in $l")
        assertTrue("display shows" in TryOutcome.line(TryOutcome.Display(24), false))
        assertTrue("simulated" in TryOutcome.line(TryOutcome.Beep(24), demo = true))
    }

    /** S7: ready only with an AC and a try that was confirmed (or not made), and never a success word. */
    @Test
    fun theFinishPageSaysReadyOnlyWithAnAcAndNamesHowItWasChecked() {
        assertEquals("AC not paired yet", FinishPage.of(false, null, false).heading)
        val ready = "Pakka taiyaar hai"
        assertEquals(ready, FinishPage.of(true, null, false).heading)
        assertEquals(ready, FinishPage.of(true, TryOutcome.Beep(24), false).heading)
        assertEquals(ready, FinishPage.of(true, TryOutcome.Display(24), false).heading)
        assertEquals("Almost ready", FinishPage.of(true, TryOutcome.NoBeep, false).heading)
        assertEquals("Almost ready", FinishPage.of(true, TryOutcome.NoAnswer, false).heading)
        assertTrue("received the command" in FinishPage.of(true, TryOutcome.Beep(24), false).line.orEmpty())
        assertTrue("display showed" in FinishPage.of(true, TryOutcome.Display(24), false).line.orEmpty())
        assertTrue("simulated" in FinishPage.of(true, TryOutcome.Beep(24), true).line.orEmpty())
        val views = listOf(null, TryOutcome.Beep(24), TryOutcome.Display(24), TryOutcome.NoBeep, TryOutcome.NoAnswer)
            .flatMap { t -> listOf(true, false).flatMap { d -> listOf(FinishPage.of(true, t, d), FinishPage.of(false, t, d)) } }
        for (v in views) for (w in listOf("pakka", "confirmed", "success", "worked")) {
            assertFalse(v.line.orEmpty().contains(w, ignoreCase = true), "\"$w\" in ${v.line}")
        }
    }

    @Test
    fun theFinishTilesAreTheOptionalOnes() {
        assertEquals(listOf(LaterItem.DEVICES, LaterItem.ALERTS, LaterItem.DISPLAY), FinishPage.TILES)
        for (t in FinishPage.TILES) assertTrue(t in FinishLater.COPY, "$t")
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
        val all = (SetupCopy.ABOUT.flatMap { listOf(it.english, it.hinglish) } + SetupCopy.MIC + SetupCopy.PLACEMENT + SetupCopy.DRILL.values +
            SetupCopy.WELCOME.flatMap { listOf(it.english, it.hinglish) } + SetupCopy.WELCOME_INTRO + SetupCopy.WELCOME_FOOT + SetupCopy.DRILL_MIC +
            SetupCopy.CHUP + SetupCopy.PLACEMENT_NEXT + SetupCopy.MIC_ROWS.flatMap { listOf(it.english, it.hinglish) })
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
