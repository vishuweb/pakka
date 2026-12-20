package app.pakka.ui.theme

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first

/*
 * The setup and settings screens' building blocks: Material 3 components under [PakkaTheme].
 * Tonal surfaces rather than borders; every control keeps a 48 dp touch target. Text names a type role, never a size.
 * Buttons follow Material's standard motion scheme: a press morphs their shape, and nothing overshoots.
 */

/** One action of a screen's bottom bar. [hint] is one line above a disabled main button, saying why it is disabled. */
@Immutable
data class PakkaAction(val label: String, val enabled: Boolean = true, val hint: String? = null, val onClick: () -> Unit)

/** S2: the first run's step bar: four parts, [current] is 0-based. */
@Immutable
data class StepBarView(val labels: List<String>, val current: Int) {
    val text: String get() = "Step ${current + 1} of ${labels.size}"

    /** What TalkBack reads for the whole bar: "Step 3 of 4: Stand". */
    val spoken: String get() = "$text: ${labels[current]}"
}

/**
 * S2: one 4 dp pill per part (filled up to the current one), the part names under them (the current one stronger), then
 * "Step k of 4". One TalkBack node. Nothing moves at rest.
 */
@Composable
fun PakkaStepBar(v: StepBarView) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clearAndSetSemantics { contentDescription = v.spoken },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            v.labels.indices.forEach { i ->
                Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(if (i <= v.current) c.primary else c.surfaceContainerHighest))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            v.labels.forEachIndexed { i, l ->
                Text(
                    l, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = if (i == v.current) t.labelMedium.copy(fontWeight = FontWeight.SemiBold) else t.labelMedium,
                    color = if (i == v.current) c.onSurface else c.onSurfaceVariant,
                )
            }
        }
        Text(v.text, style = t.labelMedium, color = c.onSurfaceVariant)
    }
}

/**
 * [main] as the bar shows it. A page that must be read to its end ([readFirst] is the hint saying so) keeps its main
 * button off until the end has been on screen ([readAll]).
 */
internal fun gatedMain(main: PakkaAction?, readFirst: String?, readAll: Boolean): PakkaAction? =
    if (main == null || readFirst == null || readAll) main else main.copy(enabled = false, hint = readFirst)

/**
 * A full screen: a small top app bar pinned at the top (tinted when the content scrolls under it), a back arrow when
 * [onBack] is given, the content in a column, and at the bottom the bar with the screen's one filled [main] button and
 * its [others] as text buttons. System Back does what the arrow does, and only while the arrow is enabled. When
 * [scrollable] is false the screen brings its own list. With [readFirst] (a page of lines to read with the parent),
 * the main button stays off, with that hint above it, until the content has been scrolled to its end once.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PakkaScreen(
    title: String,
    onBack: (() -> Unit)? = null,
    backEnabled: Boolean = true,
    scrollable: Boolean = true,
    spacing: Dp = 12.dp,
    main: PakkaAction? = null,
    others: List<PakkaAction> = emptyList(),
    readFirst: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    stepBar: StepBarView? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(enabled = onBack != null && backEnabled) { onBack?.invoke() }
    val colors = TopAppBarDefaults.topAppBarColors(
        containerColor = MaterialTheme.colorScheme.surface,
        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
    )
    val nav: @Composable () -> Unit = {
        if (onBack != null) PakkaIconButton(PakkaIcons.ArrowBack, "Back", enabled = backEnabled, onClick = onBack)
    }
    val bar = TopAppBarDefaults.pinnedScrollBehavior()
    val scroll = rememberScrollState()
    val mustRead = readFirst != null && scrollable
    var readAll by remember { mutableStateOf(false) }
    // Before the first layout the end counts as below the screen; a page that fits unlocks as soon as it is measured.
    if (mustRead) LaunchedEffect(scroll) { snapshotFlow { scroll.canScrollForward }.first { !it }; readAll = true }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().nestedScroll(bar.nestedScrollConnection)) {
            TopAppBar(
                { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = nav, actions = actions, windowInsets = WindowInsets(0), colors = colors, scrollBehavior = bar,
            )
            // S2: pinned under the bar, outside the scrolling column.
            stepBar?.let { PakkaStepBar(it) }
            Column(
                Modifier.fillMaxWidth().weight(1f)
                    .then(if (scrollable) Modifier.verticalScroll(scroll) else Modifier)
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = if (scrollable) 24.dp else 0.dp),
                verticalArrangement = Arrangement.spacedBy(spacing),
                content = content,
            )
            PakkaActionBar(gatedMain(main, readFirst.takeIf { mustRead }, readAll), others, divider = scrollable && scroll.canScrollForward)
        }
    }
}

/**
 * The bottom bar: the screen's one filled button, full width, with the other choices as full-width text buttons under
 * it. A [divider] shows that the content goes on below. Draws nothing when there are no actions. Screens built on
 * [PakkaScreen] get it from there; a screen without one draws it itself.
 */
@Composable
fun PakkaActionBar(main: PakkaAction?, others: List<PakkaAction> = emptyList(), divider: Boolean = false) {
    if (main == null && others.isEmpty()) return
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
    ) {
        if (divider) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (main != null) {
                if (!main.enabled && main.hint != null) {
                    Text(main.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Button(main.onClick, ButtonDefaults.shapes(), Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = main.enabled) {
                    Text(main.label, style = MaterialTheme.typography.labelLarge)
                }
            }
            others.forEach { a -> PakkaTextButton(a.label, Modifier.fillMaxWidth().heightIn(min = 48.dp), a.enabled, a.onClick) }
        }
    }
}

/**
 * A tonal card in the surface-container tone. When [selected] it is a step higher with a primary outline, so a
 * chosen chip inside it (secondary container) still stands out. Both colours ease in; the outline is always 2 dp
 * wide and only its colour changes (a 0 dp border would be drawn as a hairline).
 */
@Composable
fun PakkaCard(modifier: Modifier = Modifier, selected: Boolean = false, spacing: Dp = 4.dp, content: @Composable ColumnScope.() -> Unit) {
    val s = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (selected) s.surfaceContainerHighest else s.surfaceContainer, tween(200), label = "card fill")
    val edge by animateColorAsState(if (selected) s.primary else s.primary.copy(alpha = 0f), tween(200), label = "card outline")
    Card(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = fill, contentColor = s.onSurface),
        border = BorderStroke(2.dp, edge),
    ) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(spacing), content = content) }
}

@Composable
fun PakkaIconButton(icon: ImageVector, description: String, enabled: Boolean = true, onClick: () -> Unit) =
    IconButton(onClick, enabled = enabled) { Icon(icon, contentDescription = description) }

/** Text in a type role ([style]), in the content colour unless [color] is given. */
@Composable
fun PakkaText(text: String, style: TextStyle = MaterialTheme.typography.bodyLarge, color: Color = Color.Unspecified) =
    Text(text, style = style, color = color)

/**
 * A step inside a page (Test, Listen, Take it again, the arrows, Yes or No): a filled tonal pill, clearly a button
 * and quieter than the bar's main button.
 */
@Composable
fun PakkaButton(label: String, enabled: Boolean = true, onClick: () -> Unit) =
    FilledTonalButton(
        onClick, ButtonDefaults.shapes(), Modifier.heightIn(min = 48.dp), enabled = enabled,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
    ) { Text(label, style = MaterialTheme.typography.labelLarge) }

/** A minor action: in a top bar, in a dialog, or one of the bottom bar's other choices. */
@Composable
fun PakkaTextButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    TextButton(onClick, ButtonDefaults.shapes(), modifier, enabled = enabled) { Text(label, style = MaterialTheme.typography.labelLarge) }

/**
 * One choice among several: a filter chip, filled when chosen, with a visible edge when not. No tick, because a tick
 * means a display reading. A filter chip reads as a checkbox, so the semantics are replaced: TalkBack hears a radio
 * button, as before the redesign. A label longer than the row wraps inside its chip rather than being cut.
 */
@Composable
fun PakkaChip(
    label: String,
    on: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: TextStyle = MaterialTheme.typography.labelLarge,
    description: String = label,
    onClick: () -> Unit,
) =
    // The box passes its minimum size on, so a chip given a weight or a 56 dp height fills it.
    Box(
        modifier.clearAndSetSemantics {
            role = Role.RadioButton
            selected = on
            contentDescription = description
            if (enabled) onClick { onClick(); true } else disabled()
        },
        propagateMinConstraints = true,
    ) {
        FilterChip(
            selected = on, onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = 40.dp),
            label = { Text(label, style = style) },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primary,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = enabled, selected = on,
                borderColor = MaterialTheme.colorScheme.outline, selectedBorderColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }

/** [PakkaChip]s with one chosen, in one selectable group. They wrap onto more lines rather than scroll sideways. */
@Composable
fun PakkaChipRow(labels: List<String>, selected: Int, onPick: (Int) -> Unit) =
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, l -> PakkaChip(l, i == selected) { onPick(i) } }
    }

/** A one-line text field with a floating label and a hint. */
@Composable
fun PakkaField(label: String, value: String, hint: String, type: KeyboardType, onChange: (String) -> Unit) =
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(label) }, placeholder = { Text(hint) },
        keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false),
    )

/** Progress from 0 to 1. A new value fills in on Material's progress spring rather than jumping. */
@Composable
fun PakkaProgress(fraction: Float) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), ProgressIndicatorDefaults.ProgressAnimationSpec, label = "progress")
    LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
}

/**
 * P1-14: a real wait of seconds to minutes is still running (a picture, a check, pairing, the power-cut check, a
 * registration). The wavy bar is indeterminate: it says only "still working", never how far along or how it will end,
 * and it always sits over the line saying what is being waited for. It loops, so it is shown only while the wait
 * runs, and only on setup screens; never on the dock. Its still form, with the phone's animations off, is the line
 * alone: a bar that doesn't move would read as empty or stuck, and the line already says what is being waited for.
 */
@Composable
fun PakkaBusy(
    label: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) = Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val moving = LocalAnimationsOn.current
    if (moving) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
    Text(label, style = style, color = color)
}

/**
 * A question before an action that deletes something the child set up (it can be set up again later). Both labels
 * come from the caller, and neither is styled as destructive. A tap outside the dialog counts as [dismiss].
 */
@Composable
fun PakkaConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    dismiss: String = "Cancel",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { PakkaTextButton(confirm, onClick = onConfirm) },
    dismissButton = { PakkaTextButton(dismiss, onClick = onDismiss) },
)
