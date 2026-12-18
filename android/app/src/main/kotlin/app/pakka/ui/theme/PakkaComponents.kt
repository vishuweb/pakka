package app.pakka.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/*
 * The setup and settings screens' building blocks: Material 3 components under [PakkaTheme].
 * Tonal surfaces rather than borders; every control keeps a 48 dp touch target.
 */

/**
 * A full screen: a large top app bar that collapses as the content scrolls (a small one when [scrollable] is
 * false, for screens with their own list), a back arrow when [onBack] is given, and the content in a column.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PakkaScreen(
    title: String,
    onBack: (() -> Unit)? = null,
    backEnabled: Boolean = true,
    scrollable: Boolean = true,
    spacing: Dp = 12.dp,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = TopAppBarDefaults.topAppBarColors(
        containerColor = MaterialTheme.colorScheme.surface,
        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
    )
    val nav: @Composable () -> Unit = {
        if (onBack != null) PakkaIconButton(PakkaIcons.ArrowBack, "Back", enabled = backEnabled, onClick = onBack)
    }
    val heading: @Composable () -> Unit = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        if (scrollable) {
            val collapse = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
            Column(Modifier.fillMaxSize().nestedScroll(collapse.nestedScrollConnection)) {
                LargeTopAppBar(heading, navigationIcon = nav, actions = actions, windowInsets = WindowInsets(0), colors = colors, scrollBehavior = collapse)
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(spacing),
                    content = content,
                )
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                TopAppBar(heading, navigationIcon = nav, actions = actions, windowInsets = WindowInsets(0), colors = colors)
                Column(
                    Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(spacing),
                    content = content,
                )
            }
        }
    }
}

/**
 * A tonal card in the surface-container tone. When [selected] it is a step higher with a primary outline, so a
 * chosen chip inside it (secondary container) still stands out.
 */
@Composable
fun PakkaCard(modifier: Modifier = Modifier, selected: Boolean = false, spacing: Dp = 4.dp, content: @Composable ColumnScope.() -> Unit) =
    Card(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(spacing), content = content) }

@Composable
fun PakkaIconButton(icon: ImageVector, description: String, enabled: Boolean = true, onClick: () -> Unit) =
    IconButton(onClick, enabled = enabled) { Icon(icon, contentDescription = description) }

/** Text at [size] sp in the content colour; headings (22 sp and up) get tighter lines. */
@Composable
fun PakkaText(text: String, size: Int, weight: FontWeight = FontWeight.Normal, color: Color = Color.Unspecified) =
    Text(text, color = color, fontSize = size.sp, fontWeight = weight, lineHeight = if (size >= 22) 1.25.em else 1.45.em)

/** A secondary action: an outlined pill. */
@Composable
fun PakkaButton(label: String, enabled: Boolean = true, size: Int = 15, onClick: () -> Unit) =
    OutlinedButton(onClick, Modifier.heightIn(min = 48.dp), enabled = enabled, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, fontSize = size.sp)
    }

/** The screen's main action: a filled pill in the primary colour. */
@Composable
fun PakkaPrimary(label: String, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, Modifier.heightIn(min = 52.dp), enabled = enabled, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, fontSize = 16.sp)
    }

/** A minor action in a top bar or beside other text. */
@Composable
fun PakkaTextButton(label: String, enabled: Boolean = true, onClick: () -> Unit) =
    TextButton(onClick, enabled = enabled) { Text(label, style = MaterialTheme.typography.labelLarge) }

/**
 * One choice among several: a filter chip with a check mark when chosen. A filter chip reads as a checkbox, so
 * the semantics are replaced: TalkBack hears a radio button, as before the redesign.
 */
@Composable
fun PakkaChip(label: String, on: Boolean, enabled: Boolean = true, size: Int = 15, onClick: () -> Unit) =
    Box(
        Modifier.clearAndSetSemantics {
            role = Role.RadioButton
            selected = on
            contentDescription = label
            if (enabled) onClick { onClick(); true } else disabled()
        },
    ) {
        FilterChip(
            selected = on, onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = 40.dp),
            label = { Text(label, fontSize = size.sp) },
            leadingIcon = if (on) {
                { Icon(PakkaIcons.Check, contentDescription = null, Modifier.size(FilterChipDefaults.IconSize)) }
            } else null,
        )
    }

/** A scrolling row of [PakkaChip]s with one chosen. */
@Composable
fun PakkaChipRow(labels: List<String>, selected: Int, size: Int = 15, onPick: (Int) -> Unit) =
    Row(Modifier.selectableGroup().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, l -> PakkaChip(l, i == selected, size = size) { onPick(i) } }
    }

/** A one-line text field with a floating label and a hint. */
@Composable
fun PakkaField(label: String, value: String, hint: String, type: KeyboardType, onChange: (String) -> Unit) =
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(label) }, placeholder = { Text(hint) },
        keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false),
    )

/** Progress from 0 to 1. */
@Composable
fun PakkaProgress(fraction: Float) =
    LinearProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
