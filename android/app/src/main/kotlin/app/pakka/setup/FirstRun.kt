package app.pakka.setup

import app.pakka.ui.dock.DeviceGlyph
import app.pakka.ui.dock.DockUiState
import app.pakka.ui.theme.StepBarView

/** S2: the four parts of the first run, in the owner's order: You · Mic · Stand · AC. */
enum class SetupPart(val label: String) { YOU("You"), MIC("Mic"), STAND("Stand"), AC("AC") }

/** S2: which part a page belongs to, and the step bar it shows. The finish page comes after the four, so it has none. */
object SetupBar {
    fun part(s: SetupStep): SetupPart? = when (s) {
        SetupStep.ABOUT, SetupStep.PROFILE -> SetupPart.YOU
        SetupStep.MIC -> SetupPart.MIC
        SetupStep.STAND -> SetupPart.STAND
        SetupStep.AC, SetupStep.TRY -> SetupPart.AC
        SetupStep.FINISH -> null
    }

    /** The bar keeps four parts even when the mic page is skipped, so the count never changes under the child. */
    fun of(s: SetupStep): StepBarView? = part(s)?.let { StepBarView(SetupPart.entries.map { p -> p.label }, it.ordinal) }
}

/** S3: what can be set up after the first run, from the Settings card or the finish page's tiles. */
enum class LaterItem { AC, DEVICES, DISPLAY, ALERTS, POWER_CUT }

data class LaterCopy(val title: String, val line: String)

/** S3: the 'Finish setting up · N left' card. It counts stored state only. */
object FinishLater {
    /**
     * [devicesPicked]: TV, set-top box and fan picked; [devicesUntested]: of those, not tested yet. [displayAvailable]:
     * false in demo mode (no real display to read). [drill]: the power-cut check's result, null if never run.
     */
    data class Facts(
        val acReady: Boolean,
        val devicesPicked: Int,
        val devicesUntested: Int,
        val displayAvailable: Boolean,
        val displaySetUp: Boolean,
        val alertsOn: Boolean,
        val drill: Boolean?,
        val skipped: Set<LaterItem>,
    )

    /** What is left, in card order. A failed power-cut check is a result, not left; a skipped row is dropped. */
    fun left(f: Facts): List<LaterItem> = buildList {
        if (!f.acReady) add(LaterItem.AC)
        if (f.devicesPicked == 0 || f.devicesUntested > 0) add(LaterItem.DEVICES)
        if (f.displayAvailable && f.acReady && !f.displaySetUp) add(LaterItem.DISPLAY)
        if (!f.alertsOn) add(LaterItem.ALERTS)
        if (f.acReady && f.drill == null) add(LaterItem.POWER_CUT)
    }.filterNot { it in f.skipped }

    fun title(n: Int) = "Finish setting up · $n left"

    /** One name per feature (G7), the same as the Settings rows. */
    val COPY: Map<LaterItem, LaterCopy> = linkedMapOf(
        LaterItem.AC to LaterCopy("Pair the AC", "Pakka can't run the AC until it is paired."),
        LaterItem.DEVICES to LaterCopy("TV and fan", "Pick the brands, then test each one."),
        LaterItem.DISPLAY to LaterCopy("Display check", "The camera reads the AC's display after each command."),
        LaterItem.ALERTS to LaterCopy("Alerts", "A message to you if the AC doesn't respond. Needs data; off until the parent agrees."),
        LaterItem.POWER_CUT to LaterCopy("Power-cut check", "Checks whether Pakka can turn the AC back on after a power cut."),
    )
}

/** S8: the words the try page coaches. The fixed phrases know them, so the try works without the model. */
const val TRY_PHRASE = "AC 24 kar do"

/**
 * S8: what the try showed. Only the AC confirming counts ([confirmed]): its display read (VERIFIED) or its beep
 * (ACKNOWLEDGED). A send with no beep, or no answer at all, never ends the try.
 */
sealed interface TryOutcome {
    val confirmed: Boolean

    data class Display(val tempC: Int) : TryOutcome {
        override val confirmed get() = true
    }

    data class Beep(val tempC: Int?) : TryOutcome {
        override val confirmed get() = true
    }

    data object NoBeep : TryOutcome {
        override val confirmed get() = false
    }

    data object NoAnswer : TryOutcome {
        override val confirmed get() = false
    }

    companion object {
        /** The try after the dock showed [s]: a confirmed try is kept; only AC results change it. */
        fun next(prev: TryOutcome?, s: DockUiState): TryOutcome? {
            if (prev?.confirmed == true) return prev
            return when (s) {
                is DockUiState.Verified -> Display(s.value)
                is DockUiState.Acknowledged -> if (s.device == DeviceGlyph.AC) Beep(s.value) else prev
                is DockUiState.SentUnconfirmed -> if (s.device == DeviceGlyph.AC) NoBeep else prev
                is DockUiState.Failed -> if (s.device == DeviceGlyph.AC || s.device == DeviceGlyph.AC_OFF) NoAnswer else prev
                else -> prev
            }
        }

        /** What was observed, in the child's words. Never a success word: a beep "received the command". */
        fun line(o: TryOutcome, demo: Boolean): String = when (o) {
            is Display -> "The AC's display shows ${o.tempC}."
            is Beep -> if (demo) "The virtual AC beeped: it received the command (simulated)." else "The AC beeped: it received the command."
            NoBeep -> "Sent, but no beep was heard. Check that the back of the phone faces the AC, then try again."
            NoAnswer -> "The AC didn't respond. Check that it is switched on at the wall and the phone faces it, then try again."
        }
    }
}

/** S7: the finish page's words. */
data class FinishView(val heading: String, val english: String, val line: String?)

object FinishPage {
    /** The optional features offered as tiles; the power-cut check stays on the Settings card. */
    val TILES = listOf(LaterItem.DEVICES, LaterItem.ALERTS, LaterItem.DISPLAY)

    /**
     * 'Pakka taiyaar hai' (the product name, on the child's screen only) only with an AC and a try that was confirmed or
     * not made; otherwise the page says what it saw.
     */
    fun of(acReady: Boolean, tried: TryOutcome?, demo: Boolean): FinishView = when {
        !acReady -> FinishView("AC not paired yet", "Pair it later from Settings. The TV and fan can be added below.", null)
        tried == null -> FinishView(READY, READY_EN, "Not tried yet. On the dock: press, say \"$TRY_PHRASE\", then press again for yes.")
        tried.confirmed -> FinishView(READY, READY_EN, triedLine(tried, demo))
        else -> FinishView("Almost ready", "The AC is paired, but the try wasn't confirmed.", TryOutcome.line(tried, demo))
    }

    private const val READY = "Pakka taiyaar hai"
    private const val READY_EN = "Pakka is ready."

    private fun triedLine(t: TryOutcome, demo: Boolean) = when (t) {
        is TryOutcome.Display -> "Tried: the AC's display showed ${t.tempC}."
        else -> if (demo) "Tried on the virtual AC: it beeped (simulated)." else "Tried: the AC beeped, so it received the command."
    }
}
