package app.pakka.ui.setup

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import app.pakka.setup.SetupCopy
import app.pakka.ui.theme.PakkaCard
import app.pakka.ui.theme.PakkaScreen
import app.pakka.ui.theme.PakkaText
import app.pakka.ui.theme.SetupColors

/**
 * S1: the full text of what Pakka does and doesn't, with the words to say to the parent, under Settings › About Pakka.
 * The first run shows the three short cards instead; each feature's own screen carries its part of this before it
 * turns on.
 */
@Composable
fun AboutScreen(onClose: () -> Unit) {
    val t = MaterialTheme.typography
    PakkaScreen(SetupCopy.ABOUT_TITLE, onBack = onClose) {
        PakkaText("Each line has the words to say to the parent.", t.bodyMedium, SetupColors.inkSoft)
        SetupCopy.ABOUT.forEach { l ->
            PakkaCard(spacing = 4.dp) {
                PakkaText(l.english, t.bodyLarge, SetupColors.ink)
                PakkaText(l.hinglish, t.bodyMedium, SetupColors.inkSoft)
            }
        }
    }
}
