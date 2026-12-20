package app.pakka.ui.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import app.pakka.alerts.AlertsCopy
import app.pakka.alerts.HomeLabel
import app.pakka.core.alerts.FaultType
import app.pakka.ui.theme.PakkaCard
import app.pakka.ui.theme.PakkaChip
import app.pakka.ui.theme.PakkaText
import app.pakka.ui.theme.SetupColors

/**
 * The alert each type sends, as the child's Telegram shows it (relay/src/messages.ts, layout A): the bold [headline],
 * then what happened ([line]); [english] says the same for the child. The parent's Haan agrees to this text, so it
 * must match the relay's.
 */
data class AlertText(val line: String, val english: String, val raisedYet: Boolean)

val ALERT_TEXT: Map<FaultType, AlertText> = mapOf(
    FaultType.AC_NOT_RESPONDING to AlertText(
        "Pakka ko AC se jawab nahi mila.", // Draft: Hindi review
        "The AC is not responding: Pakka got no answer from it.",
        raisedYet = true,
    ),
    FaultType.POWER_RESTORE_FAILED to AlertText(
        "Bijli wapas aayi. Pakka ne AC chalana chaha, par AC se jawab nahi mila.", // Draft: Hindi review
        "Power came back, but the AC didn't start again: Pakka tried to turn it on and got no answer.",
        raisedYet = true,
    ),
    FaultType.TV_NOT_RESPONDING to AlertText(
        "Pakka ko TV se jawab nahi mila.", // Draft: Hindi review
        "The TV is not responding: Pakka got no answer from it.",
        raisedYet = false,
    ),
    FaultType.DOCK_UNPLUGGED to AlertText(
        "Phone ab battery par chal raha hai.", // Draft: Hindi review
        "Pakka's charger came out: the phone is now on its battery.",
        raisedYet = false,
    ),
)

/** The line every alert adds after what happened: whom the child should call (the relay's callLine). */
fun callLine(l: HomeLabel): String =
    if (l == HomeLabel.GHAR) "Ghar pe call karein." else "${labelName(l)} ko call karein." // Draft: Hindi review

/** Night alerts: held on the phone from 10 pm and sent at 6 am or later, with this line. */
object AlertsNight {
    const val LINE = "Yeh raat mein hua tha. Pakka raat mein khabar nahi bhejta." // Draft: Hindi review
}

/** The alert's bold first line, with the home's label in it, word for word as the relay's headline() builds it. */
fun headline(type: FaultType, l: HomeLabel): String {
    val who = labelName(l)
    return when (type) {
        FaultType.AC_NOT_RESPONDING -> "$who ka AC jawab nahi de raha"
        FaultType.TV_NOT_RESPONDING -> "$who ka TV jawab nahi de raha"
        FaultType.POWER_RESTORE_FAILED -> "Bijli aane ke baad $who ka AC wapas nahi chala"
        FaultType.DOCK_UNPLUGGED -> "$who ke Pakka ka charger nikal gaya"
    }
}

/** Who taps Haan, in the screens' English lines: the label's person, or "the parent" for a home labelled Ghar. */
fun whoSaysHaan(l: HomeLabel): String = if (l == HomeLabel.GHAR) "the parent" else labelName(l)

/**
 * The heading over the alert texts. They are Telegram's words; without a bot the child's QR opens the status page,
 * which words the same alerts more briefly. When they go is said under the cards.
 */
fun alertsHeading(l: HomeLabel): String = "What the child's Telegram shows about ${labelName(l)}"

/** What TalkBack hears for a Haan or Nahi: the choice and the alert it is for (S7-11). */
fun choiceDescription(choice: String, type: FaultType, l: HomeLabel): String = "$choice: ${headline(type, l)}"

/** A home label as words. */
fun labelName(l: HomeLabel): String = when (l) {
    HomeLabel.GHAR -> "Ghar"
    else -> l.name.lowercase().replaceFirstChar { it.uppercase() }
}

/**
 * Setup step 11 (UI-UX §4.3), A15: one row per alert type with the exact text the child gets. The child reads it to
 * the parent; **the parent's own tap on "Haan" is the yes** for that type, and "Nahi" withdraws it. Night alerts wait
 * until 6 am. Every alert carries the 112 line. Types this build doesn't raise yet are marked.
 */
@Composable
fun AlertTypes(
    label: HomeLabel,
    allowed: Set<FaultType>,
    enabled: Boolean,
    pending: FaultType? = null,
    note: Pair<FaultType, String>? = null,
    onChange: (FaultType, Boolean) -> Unit,
) {
    val c = SetupColors
    val t = MaterialTheme.typography
    // P1-15: On or Off once the saved choice comes back from the relay, not at the tap.
    val feel = rememberSetupHaptics()
    FeelOnChange(allowed, feel, ::alertFeel)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(alertsHeading(label), t.titleMedium)
        Text("Read each one to the parent. The parent's own tap on \"Haan\" is the yes; nothing else turns an alert on.", t.bodyMedium, c.inkSoft)
        FaultType.entries.forEach { type ->
            val a = ALERT_TEXT.getValue(type)
            val on = type in allowed
            PakkaCard(selected = on) {
                // The words across the card's full width, then the parent's two 56 dp choices under them (S7-11).
                Text(headline(type, label), t.titleMedium)
                Text(a.line, t.bodyMedium)
                Text(a.english + if (a.raisedYet) "" else " (Pakka doesn't send this one yet)", t.bodySmall, c.inkSoft)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Choice("Haan", on, enabled, choiceDescription("Haan", type, label), Modifier.weight(1f)) { onChange(type, true) }
                    Choice("Nahi", !on, enabled, choiceDescription("Nahi", type, label), Modifier.weight(1f)) { onChange(type, false) }
                }
                // S7-9: "Saving…", then the result, in this card; TalkBack reads it when it changes.
                ConsentCopy.cardLine(type, pending, note)?.let { line ->
                    val color = when {
                        line == ConsentCopy.SAVING -> c.inkSoft
                        ConsentCopy.isOkNote(line) -> c.ink
                        else -> c.fault
                    }
                    Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { Text(line, t.bodyMedium, color) }
                }
            }
        }
        Text("Every alert also says \"${callLine(label)}\" and ends with the 112 and Elderline line shown at the top.", t.bodyMedium)
        Text("Night alerts (10 pm to 6 am) wait on the phone and go at 6 am or later, adding: \"${AlertsNight.LINE}\"", t.bodyMedium)
        Text(AlertsCopy.PRIVACY, t.bodyMedium)
    }
}

/** The parent's Haan or Nahi: a bigger label than other chips, 56 dp tall, named with its alert for TalkBack. */
@Composable
private fun Choice(label: String, selected: Boolean, enabled: Boolean, description: String, modifier: Modifier, onClick: () -> Unit) =
    PakkaChip(
        label, selected, modifier.heightIn(min = 56.dp), enabled = enabled, style = MaterialTheme.typography.titleMedium,
        description = description, onClick = onClick,
    )

@Composable
private fun Text(text: String, style: TextStyle = MaterialTheme.typography.bodyLarge, color: Color = SetupColors.ink) = PakkaText(text, style, color)
