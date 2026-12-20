package app.pakka.ui.setup

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.pakka.setup.FinishLater
import app.pakka.setup.LaterItem
import app.pakka.ui.theme.PakkaCard
import app.pakka.ui.theme.PakkaIcons
import app.pakka.ui.theme.PakkaText
import app.pakka.ui.theme.PakkaTextButton

/** The icon each later item shows, on this card and on the finish page's tiles. */
internal fun laterIcon(item: LaterItem): ImageVector = when (item) {
    LaterItem.AC -> PakkaIcons.AcUnit
    LaterItem.DEVICES -> PakkaIcons.Tv
    LaterItem.DISPLAY -> PakkaIcons.Videocam
    LaterItem.ALERTS -> PakkaIcons.Notifications
    LaterItem.POWER_CUT -> PakkaIcons.PowerSettingsNew
}

/**
 * S3: 'Finish setting up · N left', first on Settings. One row per item left: the row opens its screen, 'Skip' drops
 * it until 'Set up again'. Draws nothing when nothing is left. No green, no tick: it counts stored state only.
 */
@Composable
fun FinishSetupCard(left: List<LaterItem>, onOpen: (LaterItem) -> Unit, onSkip: (LaterItem) -> Unit) {
    if (left.isEmpty()) return
    val t = MaterialTheme.typography
    val c = MaterialTheme.colorScheme
    PakkaCard(spacing = 4.dp) {
        PakkaText(FinishLater.title(left.size), t.titleMedium.copy(fontWeight = FontWeight.SemiBold), c.onSurface)
        left.forEach { item ->
            val copy = FinishLater.COPY.getValue(item)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(MaterialTheme.shapes.medium)
                        .clickable(role = Role.Button) { onOpen(item) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(laterIcon(item), contentDescription = null, Modifier.size(24.dp), tint = c.primary)
                    Column(Modifier.weight(1f)) {
                        PakkaText(copy.title, t.bodyLarge, c.onSurface)
                        PakkaText(copy.line, t.bodyMedium, c.onSurfaceVariant)
                    }
                }
                PakkaTextButton("Skip", Modifier.semantics { contentDescription = "Skip ${copy.title}" }) { onSkip(item) }
            }
        }
    }
}
