package app.pakka.ui.setup

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pakka.alerts.HomeLabel
import app.pakka.core.alerts.FaultType
import app.pakka.ui.theme.SetupColors

/** The alert each type sends, as the parent hears it read out (Hinglish) and in English. The relay's text must match. */
data class AlertText(val hinglish: String, val english: String, val raisedYet: Boolean)

val ALERT_TEXT: Map<FaultType, AlertText> = mapOf(
    FaultType.AC_NOT_RESPONDING to AlertText("AC jawab nahi de raha.", "The AC is not responding.", raisedYet = true),
    FaultType.POWER_RESTORE_FAILED to AlertText("Bijli aane ke baad AC wapas nahi chala.", "Power came back, but the AC did not restart.", raisedYet = false),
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("What the child gets about ${labelName(label)}, and when", 18, FontWeight.SemiBold)
        Text("Read each one to the parent. The parent's own tap on \"Haan\" is the yes; nothing else turns an alert on.", 14, color = c.inkSoft)
        FaultType.entries.forEach { type ->
            val t = ALERT_TEXT.getValue(type)
            val on = type in allowed
            Row(
                Modifier.fillMaxWidth().border(1.dp, if (on) c.pass else c.outline, RoundedCornerShape(6.dp)).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("\"${t.hinglish}\"", 17, FontWeight.Medium)
                    Text(t.english + if (t.raisedYet) "" else " (not raised by this build yet)", 13, color = c.inkSoft)
                }
                Choice("Haan", on, enabled) { onChange(type, true) }
                Choice("Nahi", !on, enabled) { onChange(type, false) }
            }
        }
        Text("Night alerts (10 pm to 6 am) wait on the phone until 6 am and say only \"raat mein\".", 14)
        Text("No voice, video, photo, or when anyone is awake is ever sent.", 14)
        Text("Not an emergency service: call 112. Elderline 14567 (8 am–8 pm).", 15, FontWeight.SemiBold, color = c.fault)
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val ink = if (enabled) SetupColors.ink else SetupColors.outline
    BasicText(
        label,
        Modifier.border(if (selected) 3.dp else 1.dp, if (selected) ink else SetupColors.outline, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
        style = TextStyle(color = ink, fontSize = 18.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
    )
}

@Composable
private fun Text(text: String, size: Int, weight: FontWeight = FontWeight.Normal, color: Color = SetupColors.ink) =
    BasicText(text, style = TextStyle(color = color, fontSize = size.sp, fontWeight = weight))
