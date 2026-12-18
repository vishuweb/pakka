package app.pakka.setup

import android.content.Context
import androidx.core.content.edit
import app.pakka.alerts.HomeLabel
import app.pakka.core.power.DrillCheck

/** A16 (Round 2, spec §11.1): the short consent screen, the mic disclosure, the profile, then the existing setup screens. */
enum class SetupStep { ABOUT, MIC, PROFILE, NEXT_STEPS }

/** Who Pakka is for. The label pre-fills the alert registration; the demo profile is Maa. TV and fan come with A14. */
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

    /** Set up again: the wizard shows at the next start; the profile stays. */
    fun reset()
}

class PrefsSetupStore(context: Context) : SetupStore {
    private val prefs = context.getSharedPreferences("pakka_setup", Context.MODE_PRIVATE)
    override fun done() = prefs.contains(KEY_DONE)
    override fun finish(nowMs: Long) = prefs.edit { putLong(KEY_DONE, nowMs) }
    override fun profile() = prefs.getString(KEY_PROFILE, null)?.let(Profile::decode)
    override fun save(p: Profile) = prefs.edit { putString(KEY_PROFILE, p.encode()) }
    override fun reset() = prefs.edit { remove(KEY_DONE) }

    private companion object {
        const val KEY_DONE = "done_ms"
        const val KEY_PROFILE = "profile"
    }
}

/** The wizard's order. The mic step is shown only while access isn't given, and always just before the system prompt. */
class SetupFlow(private val micGranted: () -> Boolean, from: SetupStep = SetupStep.ABOUT) {
    var step = from
        private set

    private fun order() = SetupStep.entries.filter { it != SetupStep.MIC || !micGranted() || step == SetupStep.MIC }

    fun next(): SetupStep {
        val o = order()
        step = o.getOrElse(o.indexOf(step) + 1) { step }
        return step
    }

    fun back(): SetupStep {
        val o = SetupStep.entries.filter { it != SetupStep.MIC || !micGranted() }
        val i = o.indexOf(step).takeIf { it >= 0 } ?: SetupStep.entries.indexOf(step)
        step = o.getOrElse(i - 1) { o.first() }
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
            "With the display check, the camera looks only at the AC's display. Each frame is read on this phone and deleted; " +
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
            "Agar AC nahi chala aur aap haan kahein, to {naam} ko sirf itna jayega: \"AC jawab nahi de raha\". Raat ki khabar subah 6 baje jaati hai.",
        ),
        ConsentLine(
            "AC, TV and fan control works offline; only alerts need data. This build runs the AC, and an LG or Samsung TV and an " +
                "Atomberg fan once they are picked in the debug screen; the set-top box comes later.",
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

    /** A10 Step 3 (FR-PWR-6): the power-cut check. */
    const val DRILL_HOW =
        "Pakka can turn the AC back on after a power cut, but only if the dock's charger and the AC lose power together. " +
            "Plug the dock's charger into the same supply as the AC. Press Start, switch the AC's switchboard off for about " +
            "a minute, then on again."

    val DRILL = mapOf(
        DrillCheck.Result.WAITING to "Waiting for the power to go off (up to 3 minutes)…",
        DrillCheck.Result.CUT_SEEN to "Pakka saw the power go off. Switch it back on.",
        DrillCheck.Result.PASSED to "Passed: power-cut recovery is on. After a cut, the mic listens for up to about 6 minutes for the AC's own beep.",
        DrillCheck.Result.FAILED to "Pakka didn't see the power go off, so the dock and the AC aren't on the same supply (an inverter, or " +
            "another board). Power-cut recovery stays off; everything else works.",
    )

    val PLACEMENT =
        "Put the phone on its stand with its back to the AC and the screen to the pillow, at most 1.5 m from the parent. " +
            "After pairing, the placement check sends 5 commands from this spot."
}
