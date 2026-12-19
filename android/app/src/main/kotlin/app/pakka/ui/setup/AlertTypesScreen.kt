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

/** The alert each type sends, as the parent hears it read out (Hinglish) and in English. The relay's text must match. */
data class AlertText(val hinglish: String, val english: String, val raisedYet: Boolean)

val ALERT_TEXT: Map<FaultType, AlertText> = mapOf(
    FaultType.AC_NOT_RESPONDING to AlertText("AC jawab nahi de raha.", "The AC is not responding.", raisedYet = true),
    FaultType.POWER_RESTORE_FAILED to AlertText("Bijli aane ke baad AC wapas nahi chala.", "Power came back, but the AC did not restart.", raisedYet = true),
    FaultType.TV_NOT_RESPONDING to AlertText("TV jawab nahi de raha.", "The TV is not responding.", raisedYet = false),
    FaultType.DOCK_UNPLUGGED to AlertText("Pakka ka charger nikal gaya.", "Pakka's charger is unplugged.", raisedYet = false),
)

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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("What the child gets about ${labelName(label)}, and when", t.titleMedium)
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
                        Text("\"${a.hinglish}\"", t.titleMedium)
                        Text(a.english + if (a.raisedYet) "" else " (not raised by this build yet)", t.bodySmall, c.inkSoft)
                    }
                    Choice("Haan", on, enabled) { onChange(type, true) }
                    Choice("Nahi", !on, enabled) { onChange(type, false) }
                }
            }
        }
        Text("Night alerts (10 pm to 6 am) wait on the phone until 6 am and say only \"raat mein\".", t.bodyMedium)
        Text("No voice, video, photo, or when anyone is awake is ever sent.", t.bodyMedium)
        Text("Not an emergency service: call 112. Elderline 14567 (8 am–8 pm).", t.titleMedium, c.fault)
    }
}

/** The parent's Haan or Nahi: a bigger label than other chips. */
@Composable
private fun Choice(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) =
    PakkaChip(label, selected, enabled, style = MaterialTheme.typography.titleMedium, onClick = onClick)

@Composable
private fun Text(text: String, style: TextStyle = MaterialTheme.typography.bodyLarge, color: Color = SetupColors.ink) = PakkaText(text, style, color)
