package app.pakka.ui.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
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
 * which words the same alerts more briefly.
 */
fun alertsHeading(l: HomeLabel): String = "What the child's Telegram shows about ${labelName(l)}, and when"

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
fun AlertTypes(label: HomeLabel, allowed: Set<FaultType>, enabled: Boolean, onChange: (FaultType, Boolean) -> Unit) {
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
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(headline(type, label), t.titleMedium)
                        Text(a.line, t.bodyMedium)
                        Text(a.english + if (a.raisedYet) "" else " (Pakka doesn't send this one yet)", t.bodySmall, c.inkSoft)
                    }
                    Choice("Haan", on, enabled) { onChange(type, true) }
                    Choice("Nahi", !on, enabled) { onChange(type, false) }
                }
            }
        }
        Text("Every alert also says \"${callLine(label)}\" and ends with the 112 and Elderline line shown at the top.", t.bodyMedium)
        Text("Night alerts (10 pm to 6 am) wait on the phone and go at 6 am or later, adding: \"${AlertsNight.LINE}\"", t.bodyMedium)
        Text("No voice, video, photo, or when anyone is awake is ever sent.", t.bodyMedium)
    }
}

/** The parent's Haan or Nahi: a bigger label than other chips. */
@Composable
private fun Choice(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) =
    PakkaChip(label, selected, enabled, style = MaterialTheme.typography.titleMedium, onClick = onClick)

@Composable
private fun Text(text: String, style: TextStyle = MaterialTheme.typography.bodyLarge, color: Color = SetupColors.ink) = PakkaText(text, style, color)
