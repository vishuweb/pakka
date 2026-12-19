package app.pakka.setup

import android.content.Context
import androidx.core.content.edit
import app.pakka.alerts.HomeLabel
import app.pakka.camera.DisplayCheck
import app.pakka.core.power.DrillCheck

/**
 * S3: the first run, You · Mic · Stand · AC (owner, 19 Dec): what Pakka does, who it is for, the microphone, where the
 * phone stands, pairing the AC, the try (only with an AC), then the finish page. The TV and fan, the display check,
 * alerts and the power-cut check come later, from Settings.
 */
enum class SetupStep { ABOUT, PROFILE, MIC, STAND, AC, TRY, FINISH }

/** Who Pakka is for. The label pre-fills the alert registration; the demo profile is Maa. */
data class Profile(val label: HomeLabel) {
    fun encode() = "v1;label=${label.name}"

    companion object {
        val DEMO = Profile(HomeLabel.MAA)

        fun decode(s: String): Profile? {
            if (!s.startsWith("v1;")) return null
            val label = s.split(';').firstOrNull { it.startsWith("label=") }?.removePrefix("label=") ?: return null
            return runCatching { Profile(HomeLabel.valueOf(label)) }.getOrNull()
        }
    }
}

interface SetupStore {
    fun done(): Boolean
    fun finish(nowMs: Long)
    fun profile(): Profile?
    fun save(p: Profile)

    /** Set up again: the wizard shows at the next start and every skipped row comes back; the profile stays. */
    fun reset()

    /** S3: the 'Finish setting up' rows the child skipped. */
    fun skipped(): Set<LaterItem>
    fun skip(item: LaterItem)
}

class PrefsSetupStore(context: Context) : SetupStore {
    private val prefs = context.getSharedPreferences("pakka_setup", Context.MODE_PRIVATE)
    override fun done() = prefs.contains(KEY_DONE)
    override fun finish(nowMs: Long) = prefs.edit { putLong(KEY_DONE, nowMs) }
    override fun profile() = prefs.getString(KEY_PROFILE, null)?.let(Profile::decode)
    override fun save(p: Profile) = prefs.edit { putString(KEY_PROFILE, p.encode()) }
    override fun reset() = prefs.edit { remove(KEY_DONE); remove(KEY_SKIPPED) }

    // Names from an older or newer build that this one doesn't know are ignored.
    override fun skipped(): Set<LaterItem> =
        prefs.getStringSet(KEY_SKIPPED, null).orEmpty().mapNotNull { n -> LaterItem.entries.firstOrNull { it.name == n } }.toSet()

    override fun skip(item: LaterItem) = prefs.edit { putStringSet(KEY_SKIPPED, skipped().map { it.name }.toSet() + item.name) }

    private companion object {
        const val KEY_DONE = "done_ms"
        const val KEY_PROFILE = "profile"
        const val KEY_SKIPPED = "later_skipped"
    }
}

/**
 * The wizard's order. The mic page shows only while access isn't given (or while it is on screen), and always before
 * the system prompt; the try shows only once there is an AC to try ([acReady]: paired, or the virtual AC).
 */
class SetupFlow(
    private val micGranted: () -> Boolean,
    from: SetupStep = SetupStep.ABOUT,
    private val acReady: () -> Boolean = { true },
) {
    var step = from
        private set

    private fun shown(s: SetupStep) = (s != SetupStep.MIC || !micGranted()) && (s != SetupStep.TRY || acReady())

    fun next(): SetupStep {
        step = SetupStep.entries.firstOrNull { it.ordinal > step.ordinal && shown(it) } ?: step
        return step
    }

    fun back(): SetupStep {
        step = SetupStep.entries.lastOrNull { it.ordinal < step.ordinal && shown(it) } ?: SetupStep.ABOUT
        return step
    }

    enum class Start { WIZARD, MIC_ONLY, DOCK }

    companion object {
        /** At app start: the wizard until setup is done; then only the mic disclosure if access was never given. */
        fun start(done: Boolean, micGranted: Boolean) = when {
            !done -> Start.WIZARD
            !micGranted -> Start.MIC_ONLY
            else -> Start.DOCK
        }
    }
}

/** Wizard step 12 (UI-UX §4.3): what is set up, what was left off by choice, and what is still missing. */
object SetupChecklist {
    enum class State { DONE, OFF, MISSING }

    data class Item(val label: String, val state: State, val note: String)

    /**
     * [ac]: the paired or forced family; [drill]: the power-cut check's result, null if never run; [alerts]: the home is
     * registered for alerts; [approvedAlerts]: the alert types the parent said Haan to.
     */
    fun items(
        mic: Boolean, ac: String?, demo: Boolean, crop: Boolean, tv: String?, tvTested: Boolean,
        fan: String?, fanTested: Boolean, drill: Boolean?, alerts: Boolean,
        stb: String?, stbTested: Boolean, favourites: Int, approvedAlerts: Int = 0,
    ): List<Item> = listOf(
        if (mic) Item("Microphone", State.DONE, "on")
        else Item("Microphone", State.MISSING, "off: presses still work, but nothing is heard"),
        when {
            // Demo mode sends only to the virtual AC, which acts as the paired brand.
            ac != null -> Item("AC", State.DONE, if (demo) "the virtual AC (demo mode), acting as ${SetupCopy.acName(ac)}" else SetupCopy.acName(ac))
            demo -> Item("AC", State.DONE, "the virtual AC (demo mode)")
            else -> Item("AC", State.MISSING, "not paired: the dock will ask for pairing")
        },
        if (crop) Item("Display check", State.DONE, "set up") else Item("Display check", State.OFF, "off: the AC is checked by its beep"),
        device("TV", tv, tvTested, "no TV"),
        device("Set-top box", stb, stbTested, "no set-top box").let { i ->
            if (i.state == State.DONE) i.copy(note = i.note + ", $favourites favourite channel" + if (favourites == 1) "" else "s") else i
        },
        device("Fan", fan, fanTested, "no fan"),
        when (drill) {
            true -> Item("Power-cut check", State.DONE, SetupCopy.powerCut(true))
            false -> Item("Power-cut check", State.MISSING, SetupCopy.powerCut(false))
            null -> Item("Power-cut check", State.OFF, SetupCopy.powerCut(null))
        },
        when {
            !alerts -> Item("Alerts", State.OFF, "off: a talking remote only")
            // Registered, but no Haan yet, so nothing is sent (phone test, 19 Dec: the list said "on").
            approvedAlerts <= 0 -> Item("Alerts", State.MISSING, "registered, but no alert is on yet: open Alerts, and the parent taps Haan")
            else -> Item("Alerts", State.DONE, "on for $approvedAlerts kind" + if (approvedAlerts == 1) "" else "s")
        },
    )

    private fun device(label: String, id: String?, tested: Boolean, none: String) = when {
        id == null -> Item(label, State.OFF, none)
        tested -> Item(label, State.DONE, "${SetupCopy.name(id)}, tested")
        else -> Item(label, State.MISSING, "${SetupCopy.name(id)}, not tested yet")
    }
}

/** Favourite channels (FR-TV-1, wizard step 8): the parent says "pehla channel" for slot 1. */
object Favourites {
    const val SLOTS = 5

    /** A channel number as the child typed it: 1 to 4 digits, or null. */
    fun clean(input: String): String? = input.trim().takeIf { it.length in 1..4 && it.all { c -> c in '0'..'9' } }
}

/** One line of the consent screen: what the child reads, and the Hinglish line to read out to the parent. */
data class ConsentLine(val english: String, val hinglish: String)

/** The setup copy for this build (UI-UX §5.3, C1–C7). */
object SetupCopy {
    val ABOUT = listOf(
        ConsentLine(
            "This phone is now the parent's AC remote. Press the bed button or tap the screen and speak. Speaking is optional: " +
                "a question comes, and pressing again means yes. Each request is read back, and goes to the AC only after that yes.",
            "Yeh phone ab aapka remote hai. Bistar wala button dabaiye aur boliye. Bolna zaroori nahi: ek sawaal aayega, phir dabaiye to haan.",
        ),
        ConsentLine(
            "Pakka checks each AC command by the AC's beep, or by its display if the display check is set up. " +
                "No sound or text of what the parent says is kept or sent; the log on this phone keeps only the command, like \"AC 24\".",
            "Kaam hua ya nahi, yeh AC ki beep sunkar ya uska screen dekhkar jaancha jaata hai. Aapki awaaz na rakhi jaati hai, na bheji jaati hai.",
        ),
        ConsentLine(
            "With the display check, the camera looks only at the AC's display. Each photo is read on this phone and deleted; " +
                "none is kept or sent. The receipt on the dock counts them.",
            "Camera sirf AC ka screen dekhta hai. Photo phone par hi padhi jaati hai aur turant mita di jaati hai.",
        ),
        ConsentLine(
            "Power cuts, only if the power-cut check passes at setup: when power comes back, the mic listens without the button " +
                "for up to about 6 minutes, for the AC's own restart beep. If there is none, Pakka sends the last confirmed " +
                "setting; by day it says so before sending, and a press cancels.",
            "Bijli lautne par, AC ki beep sunne ke liye mic lagbhag 6 minute tak bina button ke chalta hai.",
        ),
        ConsentLine(
            "Turn the phone face down for quiet (\"chup\"): the mic and camera stay off until it is turned back up. A press " +
                "still works then, but nothing can be checked, so results say \"sent\".",
            "Phone ulta kar dein to chup: mic aur camera band.",
        ),
        ConsentLine(
            "Alerts are off until the parent agrees. If the AC fails and the parent said yes, the child gets only \"AC not responding\": " +
                "never a voice, video, or what the parent does and when. Night alerts wait until 6 am.",
            "Agar AC nahi chala aur aap haan kahein, to aapke bachche ko sirf itna jayega: \"AC jawab nahi de raha\". Raat ki khabar subah 6 baje jaati hai.",
        ),
        ConsentLine(
            "AC, TV and fan control works offline; only alerts need data. Pakka runs the AC, and an LG, Samsung or Sony TV, " +
                "a Tata Play set-top box and an Atomberg fan, once each is picked and tested in Settings.",
            "AC, TV aur pankha bina internet chalte hain; sirf khabar bhejne mein data lagta hai.",
        ),
        ConsentLine(
            "Not an emergency service: call 112.",
            "Yeh emergency seva nahi hai. Emergency mein 112 pe phone kijiye.",
        ),
    )

    val MIC =
        "Pakka needs the microphone. It opens only: for a few seconds after the button or a tap on the screen (to hear the request), " +
            "for a few seconds after each AC command (to hear the AC's beep), for a few seconds around each TV command (to hear " +
            "whether the TV's sound changed), during pairing, and for up to about 6 minutes after a " +
            "power cut (only if the power-cut check passed). The yes is always a press, never a word. " +
            "Each time is counted on the dock's receipt. Sound is used on this phone only; nothing is saved or sent. " +
            "Without it, Pakka can still ask and send by button presses, but can't hear requests or check by beep."

    /** M1: the short mic page; the full list ([MIC]) is one tap away on the same page, above 'Allow microphone'. */
    const val MIC_TITLE = "Pakka ko sunna hai"
    const val MIC_SUB = "Pakka needs the microphone to hear the parent."

    enum class MicIcon { TOUCH, EAR, LOCK }

    data class MicRow(val icon: MicIcon, val hinglish: String, val english: String)

    // Draft: Hindi review. No "sirf" (only): the mic also opens after a power cut, which row 2 names. The log keeps the
    // command words ("AC 24"), so the promise is about sound, not about nothing being saved.
    val MIC_ROWS = listOf(
        MicRow(MicIcon.TOUCH, "Chhoone ke baad, kuch second", "For a few seconds after a press or a tap."),
        MicRow(MicIcon.EAR, "AC ki beep sunta hai", "For the AC's beep: after each command, and after a power cut if that check passed."),
        MicRow(MicIcon.LOCK, "Awaaz save ya bheji nahi jaati", "Sound is not saved or sent."),
    )
    const val MIC_MORE = "Kab sunta hai?"
    const val MIC_ALLOW = "Allow microphone"
    const val MIC_ON = "Microphone is on."

    /** S1: the first page, three short cards; the full [ABOUT] text is under Settings › About Pakka. */
    enum class WelcomePicture { PRESS, DEVICES, PHONE }

    data class WelcomeCard(val picture: WelcomePicture, val hinglish: String, val english: String)

    const val WELCOME_INTRO = "Read each line to the parent."
    val WELCOME = listOf(
        WelcomeCard(
            WelcomePicture.PRESS, "Dabaiye, phir boliye",
            "Press the bed button or tap the screen, then speak (speaking is optional). Pakka reads the request back; a second press means yes.",
        ),
        WelcomeCard(WelcomePicture.DEVICES, "AC, TV, pankha", "Runs the AC, TV and fan. AC, TV and fan control works offline; only alerts need data."),
        WelcomeCard(WelcomePicture.PHONE, "Awaaz isi phone par rehti hai", "What the parent says is heard on this phone only. No sound is kept or sent."),
    )
    const val WELCOME_FOOT = "Not an emergency service: call 112."
    const val ABOUT_TITLE = "About Pakka"

    /** S7: the finish page's footer; Settings opens from a 3 s hold on a top corner of the dock (O2). */
    const val SETTINGS_WAY_IN = "More in Settings: hold a top corner of the dock for 3 seconds."

    /** TV and fan (A16), now under Settings › TV and fan. */
    const val DEVICES_TV = "TV: pick its brand (LG, Samsung and Sony so far), then press Test. Pakka sends volume up once; " +
        "say whether the TV's volume went up."
    const val DEVICES_STB = "Set-top box: Tata Play so far. Press Test: Pakka sends the box's volume up once; say whether " +
        "the volume bar on the TV went up."
    const val DEVICES_FAVOURITES = "Favourite channels: type up to 5 channel numbers. The parent says \"pehla channel\" " +
        "for box 1, \"doosra channel\" for box 2, and so on."
    const val DEVICES_FAN = "Fan: Atomberg fans so far. Press Test: Pakka sends speed 2; say whether the fan changed speed."
    const val DEVICES_RETRY = "Check that the back of the phone points at it, then test again, or choose none."

    private val NAMES = mapOf(
        "LG_TV" to "LG", "SAMSUNG_TV" to "Samsung", "SONY_TV" to "Sony", "TATA_PLAY" to "Tata Play", "ATOMBERG_FAN" to "Atomberg",
    )

    /** A device's name for the child: "LG", not "LG_TV". */
    fun name(id: String): String = NAMES[id] ?: id

    /**
     * An AC family's brand for the child: "Voltas", never the id ("VOLTAS_122LZF"). A family without a brand of its
     * own here reads as the leading word of its id in title case ("HITACHI_AC1" is "Hitachi"), so no id is ever shown.
     */
    fun acName(id: String): String = when {
        id.startsWith("LG") -> "LG"
        id.startsWith("VOLTAS") -> "Voltas"
        id.startsWith("DAIKIN") -> "Daikin"
        id.startsWith("SAMSUNG") -> "Samsung"
        id == "MIDEA" -> "Midea"
        id == "GREE" -> "Gree"
        id == "COOLIX" -> "Coolix"
        else -> id.substringBefore('_').lowercase().replaceFirstChar { it.uppercase() }
    }

    /** C2: the display check's state in three plain words, for its screen and the Settings row. Never green. */
    fun displayCheck(c: DisplayCheck): String = when (c) {
        DisplayCheck.Off -> "Off"
        is DisplayCheck.On -> "On (showed ${c.shown})"
        DisplayCheck.NeedsSetting -> "Needs setting again"
    }

    /** C2: under "Needs setting again", what to do. */
    const val DISPLAY_CHECK_AGAIN =
        "The phone moved or the camera changed since it was set. Take a new picture and set the box again."

    /** C5: turning the display check off asks first, since the box has to be set again from the start. */
    const val TURN_OFF_DISPLAY = "Turn off display check"
    const val TURN_OFF_DISPLAY_TITLE = "Turn off the display check?"
    const val TURN_OFF_DISPLAY_TEXT = "The camera stops reading the AC's display, and the box you set is deleted. AC commands " +
        "are then checked by their beep only. You can set it up again later."
    const val DISPLAY_OFF_NOTE = "Display check is off. AC commands are checked by their beep."

    /**
     * G7: the power-cut check's result in one set of words, for its screen, the finish list and the Settings row. What
     * a pass turns on is said in [DRILL]'s PASSED line, so the feature keeps one name.
     */
    fun powerCut(passed: Boolean?): String = when (passed) {
        true -> "Passed"
        false -> "Failed: after a power cut, the phone does nothing on its own"
        null -> "Not done yet: after a power cut, the phone does nothing on its own"
    }

    /** S1: what a pass turns on, under [DRILL_HOW], before the check is run. */
    const val DRILL_MIC =
        "If it passes, after a power cut the mic listens without a press for up to about 6 minutes, for the AC's own beep."

    /** A10 Step 3 (FR-PWR-6), W1: the power-cut check's intro; the steps are [DrillSteps]. */
    const val DRILL_HOW =
        "After a power cut the AC can be turned back on, but only if the phone's charger and the AC lose power together. " +
            "This check tests that."

    val DRILL = mapOf(
        DrillCheck.Result.WAITING to "Waiting for the power to go off (up to 3 minutes).",
        DrillCheck.Result.CUT_SEEN to "The phone saw the power go off. Switch it back on.",
        // What PowerRestore does after a cut once this passed: listen for the AC's restart beep, else resend.
        DrillCheck.Result.PASSED to "Passed. After a power cut, the mic listens for up to about 6 minutes for the AC's own restart " +
            "beep; if there is none, the phone sends the last confirmed setting.",
        DrillCheck.Result.FAILED to "The phone didn't see the power go off, so its charger and the AC aren't on the same supply (an " +
            "inverter, or another board). After a power cut, the phone does nothing on its own; everything else works.",
    )

    /** S9: the stand page, under its picture. */
    val PLACEMENT = listOf("1. Back of the phone to the AC", "2. Screen to the pillow", "3. At most 1.5 m from the parent")
    const val PLACEMENT_LABEL = "1.5 m tak"
    const val PLACEMENT_PICTURE = "Picture: the phone in its stand beside the bed. Its back faces the AC and its screen faces the " +
        "pillow, at most 1.5 metres away."
    const val PLACEMENT_NEXT = "Place it before pairing: pairing sends to the AC from this spot and checks it."
    const val CHUP = "Face down means quiet: the mic and camera stay off. Tell the parent: \"Phone ulta kar dein to chup.\""
}
