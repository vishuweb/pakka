package app.pakka.ui.setup

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.pakka.alerts.HomeLabel
import app.pakka.setup.FinishPage
import app.pakka.setup.LaterItem
import app.pakka.setup.FinishLater
import app.pakka.setup.Profile
import app.pakka.setup.SetupBar
import app.pakka.setup.SetupCopy
import app.pakka.setup.SetupFlow
import app.pakka.setup.SetupStep
import app.pakka.setup.TRY_PHRASE
import app.pakka.setup.TryOutcome
import app.pakka.ui.theme.DayBedside
import app.pakka.ui.theme.PakkaAction
import app.pakka.ui.theme.PakkaCard
import app.pakka.ui.theme.PakkaChip
import app.pakka.ui.theme.PakkaIcons
import app.pakka.ui.theme.PakkaMotion
import app.pakka.ui.theme.PakkaScreen
import app.pakka.ui.theme.PakkaText
import app.pakka.ui.theme.PakkaTheme
import app.pakka.ui.theme.SetupColors
import app.pakka.ui.theme.StepBarView

/**
 * A16 and batch 6: the first run for the child, You · Mic · Stand · AC (owner, 19 Dec). Three short cards on what Pakka
 * does (S1; the full text is under Settings › About Pakka), who it is for, the microphone page before the system prompt
 * (M1, FR-PRIV-5), where the phone stands (S9), pairing the AC (S3), a real try on the embedded dock (S8), then the
 * finish page (S7). The TV and fan, display check, alerts and power-cut check are offered there and on Settings'
 * 'Finish setting up' card. [tryDock] draws the real dock for the try; [tryBackEnabled] is false while it is busy.
 */
@Composable
fun SetupWizard(
    step: SetupStep,
    onStep: (SetupStep) -> Unit,
    micGranted: Boolean,
    micAnswers: Int,
    profile: Profile?,
    onAskMic: () -> Unit,
    onProfile: (Profile) -> Unit,
    onPair: () -> Unit,
    acReady: Boolean,
    acName: String?,
    demo: Boolean,
    later: List<LaterItem>,
    onOpenLater: (LaterItem) -> Unit,
    tryDock: @Composable (Modifier) -> Unit,
    tried: TryOutcome?,
    tryBackEnabled: Boolean,
    onFinish: () -> Unit,
) {
    // The step lives in the activity, so the wizard resumes where it was after pairing or a later screen.
    val now by rememberUpdatedState(step)
    val granted by rememberUpdatedState(micGranted)
    val ready by rememberUpdatedState(acReady)
    val advance = { onStep(SetupFlow({ granted }, now, { ready }).next()) }
    val retreat = { onStep(SetupFlow({ granted }, now, { ready }).back()) }
    var asked by remember { mutableStateOf<Int?>(null) }
    // The system prompt answered (either way): move on from the mic page.
    LaunchedEffect(micAnswers) {
        if (now == SetupStep.MIC && asked != null && micAnswers != asked) {
            asked = null
            advance()
        }
    }
    val slide = with(LocalDensity.current) { 30.dp.roundToPx() }
    // P1-13: each step is its own screen; forward comes in from the right, back from the left (shared axis X, 30 dp).
    // The opaque surface stops the window background showing through while the two pages fade.
    AnimatedContent(
        step, Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
        transitionSpec = { stepTransition(slide) }, label = "setup step",
    ) { shown ->
        // The page that is sliding out stays drawn for a moment: it takes no taps, and its buttons and Back act only
        // while it is the current step, so a quick double tap cannot skip a step. Its system Back is off too.
        val live = shown == now
        val next = { if (shown == now) advance() }
        val back = { if (shown == now) retreat() }
        val go = { s: SetupStep -> if (shown == now) onStep(s) }
        val leaving = transition.targetState == EnterExitState.PostExit
        val t = MaterialTheme.typography
        val c = MaterialTheme.colorScheme
        val bar = SetupBar.of(shown)
        Box(if (leaving) Modifier.pointerInput(Unit) { blockTaps() } else Modifier) {
            when (shown) {
                SetupStep.ABOUT -> Page(
                    "What Pakka does", null, live, bar, main = PakkaAction("Next", onClick = next),
                    readFirst = "Scroll to the end: read every line with the parent first.",
                ) {
                    Text(SetupCopy.WELCOME_INTRO, t.bodyMedium, SetupColors.inkSoft)
                    SetupCopy.WELCOME.forEach { card ->
                        PakkaCard {
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                WelcomePictureIcon(card.picture)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("\"${card.hinglish}\"", t.titleLarge.copy(fontWeight = FontWeight.SemiBold))
                                    Text(card.english, t.bodyMedium, c.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    Text(SetupCopy.WELCOME_FOOT, t.bodyMedium)
                }
                SetupStep.PROFILE -> {
                    var label by remember { mutableStateOf(profile?.label ?: Profile.DEMO.label) }
                    Page(
                        "Who is Pakka for?", back, live, bar,
                        main = PakkaAction("Next") {
                            onProfile(Profile(label))
                            next()
                        },
                        others = listOf(
                            PakkaAction("Use the demo profile (Maa)") {
                                onProfile(Profile.DEMO)
                                next()
                            },
                        ),
                    ) {
                        Text("Alerts name the parent by this word only, never by name.", t.bodyMedium, SetupColors.inkSoft)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            HomeLabel.entries.forEach { l -> Chip(labelName(l), l == label) { label = l } }
                        }
                    }
                }
                SetupStep.MIC -> Page(
                    "Microphone", back, live, bar,
                    main = if (micGranted) {
                        PakkaAction("Next", onClick = next)
                    } else {
                        PakkaAction(SetupCopy.MIC_ALLOW) {
                            asked = micAnswers
                            onAskMic()
                        }
                    },
                    others = if (micGranted) emptyList() else listOf(PakkaAction("Not now", onClick = next)),
                ) { MicContent(micGranted) }
                SetupStep.STAND -> Page("Place the phone", back, live, bar, main = PakkaAction("Next", onClick = next)) {
                    PlacementPicture(Modifier.align(Alignment.CenterHorizontally))
                    SetupCopy.PLACEMENT.forEach { Text(it, t.bodyLarge) }
                    Text(SetupCopy.PLACEMENT_NEXT, t.bodyMedium, c.onSurfaceVariant)
                    PakkaCard(spacing = 4.dp) {
                        Text(SetupCopy.CHUP, t.bodyLarge)
                    }
                }
                SetupStep.AC -> {
                    val (main, others) = when {
                        demo -> PakkaAction("Next", onClick = next) to listOf(PakkaAction("Try pairing", onClick = onPair))
                        acReady -> PakkaAction("Next", onClick = next) to listOf(PakkaAction("Pair again", onClick = onPair))
                        else -> PakkaAction("Start pairing", onClick = onPair) to listOf(PakkaAction("Not now", onClick = next))
                    }
                    // The AC page never asks for the microphone itself: it sends the child to the mic page (FR-PRIV-5).
                    val micOff = !micGranted && !demo
                    Page("Pair the AC", back, live, bar, main = main, others = others + listOfNotNull(
                        PakkaAction("Go to Microphone") { go(SetupStep.MIC) }.takeIf { micOff },
                    )) {
                        Text(
                            when {
                                demo -> "Demo: the virtual AC is ready. Pairing can find its hidden code."
                                acReady && acName != null -> "Paired: $acName."
                                else -> "Pakka sends to the AC and listens for its beep to find its code. Keep the AC's remote at hand."
                            },
                            t.bodyLarge,
                        )
                        if (micOff) Text("The microphone is off, so pairing can't hear the AC's beep.", t.bodyMedium, c.onSurfaceVariant)
                    }
                }
                SetupStep.TRY -> Page(
                    "Try it", back, live && tryBackEnabled, bar, scrollable = false,
                    main = if (tried?.confirmed == true) PakkaAction("Next", onClick = next) else null,
                    others = if (tried?.confirmed == true) emptyList() else listOf(PakkaAction("Skip for now", onClick = next)),
                ) {
                    if (micGranted) {
                        Text("Boliye: \"$TRY_PHRASE\"", t.titleLarge.copy(fontWeight = FontWeight.SemiBold))
                        Text(
                            "Press the big button below (or the bed button), say this, then press again when Pakka asks for yes. The AC really changes.",
                            t.bodyMedium,
                        )
                    } else {
                        Text(
                            "The microphone is off, so just press the button: Pakka offers a setting. Press again for yes. The AC really changes.",
                            t.bodyMedium,
                        )
                    }
                    tryDock(Modifier.fillMaxWidth().weight(1f).heightIn(min = 260.dp))
                    tried?.let { o -> Text(TryOutcome.line(o, demo), t.bodyLarge, if (o == TryOutcome.NoAnswer) c.error else c.onSurface) }
                }
                SetupStep.FINISH -> {
                    val view = FinishPage.of(acReady, tried, demo)
                    val tiles = FinishPage.TILES.filter { it in later }
                    Page("Finish", back, live, null, main = PakkaAction("Start Pakka", onClick = onFinish)) {
                        Column(
                            Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            // The dock's own amber button, not a tick: the tick is for a display reading only.
                            Box(Modifier.size(112.dp).clip(CircleShape).background(DayBedside.accent), contentAlignment = Alignment.Center) {
                                Icon(PakkaIcons.Mic, contentDescription = null, Modifier.size(48.dp), tint = DayBedside.onAccent)
                            }
                            Text(view.heading, t.headlineMedium.copy(fontWeight = FontWeight.SemiBold), align = TextAlign.Center)
                            Text(view.english, t.bodyLarge, align = TextAlign.Center)
                            view.line?.let { Text(it, t.bodyLarge, c.onSurface, TextAlign.Center) }
                        }
                        if (tiles.isNotEmpty()) {
                            Text("Add more now, or later from Settings", t.titleSmall, c.onSurfaceVariant)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                tiles.forEach { item ->
                                    val copy = FinishLater.COPY.getValue(item)
                                    PakkaCard(
                                        Modifier.widthIn(min = 150.dp, max = 220.dp).clip(MaterialTheme.shapes.large)
                                            .clickable(role = Role.Button) { onOpenLater(item) },
                                    ) {
                                        Icon(laterIcon(item), contentDescription = null, Modifier.size(28.dp), tint = c.primary)
                                        Text(copy.title, t.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                                        Text(copy.line, t.bodyMedium, c.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        Text(SetupCopy.SETTINGS_WAY_IN, t.bodyMedium, c.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/**
 * M1: the short microphone page, shared by the wizard's mic step and [MicDisclosure] so the two can't drift apart. Three
 * rows, then 'Kab sunta hai?', which opens the full list ([SetupCopy.MIC]) in place: all of it is on this page, above
 * 'Allow microphone', before the system prompt (FR-PRIV-5).
 */
@Composable
private fun ColumnScope.MicContent(micGranted: Boolean) {
    val t = MaterialTheme.typography
    val c = MaterialTheme.colorScheme
    var more by rememberSaveable { mutableStateOf(false) }
    Text(SetupCopy.MIC_TITLE, t.headlineSmall.copy(fontWeight = FontWeight.SemiBold))
    Text(SetupCopy.MIC_SUB, t.bodyLarge)
    SetupCopy.MIC_ROWS.forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(c.secondaryContainer), contentAlignment = Alignment.Center) {
                Icon(
                    when (row.icon) {
                        SetupCopy.MicIcon.TOUCH -> PakkaIcons.TouchApp
                        SetupCopy.MicIcon.EAR -> PakkaIcons.Hearing
                        SetupCopy.MicIcon.LOCK -> PakkaIcons.Lock
                    },
                    contentDescription = null, Modifier.size(28.dp), tint = c.onSecondaryContainer,
                )
            }
            Column(Modifier.weight(1f)) {
                Text("\"${row.hinglish}\"", t.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                Text(row.english, t.bodyMedium, c.onSurfaceVariant)
            }
        }
    }
    Row(
        Modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button) { more = !more }
            .semantics { stateDescription = if (more) "expanded" else "collapsed" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(SetupCopy.MIC_MORE, t.labelLarge, c.primary)
        Icon(PakkaIcons.ChevronRight, contentDescription = null, Modifier.rotate(if (more) 90f else 0f), tint = c.primary)
    }
    if (more) PakkaCard { Text(SetupCopy.MIC, t.bodyMedium) }
    if (micGranted) Text(SetupCopy.MIC_ON, t.bodyLarge, c.onSurface)
}

/** The microphone page alone, when setup is done but access was never given (FR-PRIV-5: never a bare prompt). */
@Composable
fun MicDisclosure(micAnswers: Int, onAskMic: () -> Unit, onDone: () -> Unit) {
    var asked by remember { mutableStateOf<Int?>(null) }
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(micAnswers) {
        if (asked != null && micAnswers != asked) {
            asked = null
            done()
        }
    }
    Page(
        "Microphone", onBack = null,
        main = PakkaAction(SetupCopy.MIC_ALLOW) {
            asked = micAnswers
            onAskMic()
        },
        others = listOf(PakkaAction("Not now", onClick = onDone)),
    ) { MicContent(micGranted = false) }
}

/**
 * One wizard page; [backEnabled] is false on the page sliding out, so only the current page answers Back (G6). [stepBar]
 * is the four-part bar (S2); the finish page and the mic page alone have none.
 */
@Composable
private fun Page(
    title: String,
    onBack: (() -> Unit)?,
    backEnabled: Boolean = true,
    stepBar: StepBarView? = null,
    scrollable: Boolean = true,
    main: PakkaAction? = null,
    others: List<PakkaAction> = emptyList(),
    readFirst: String? = null,
    body: @Composable ColumnScope.() -> Unit,
) = PakkaScreen(
    title, onBack, backEnabled = backEnabled, scrollable = scrollable, main = main, others = others, readFirst = readFirst,
    stepBar = stepBar, content = body,
)

@Composable
private fun Text(
    text: String, style: TextStyle = MaterialTheme.typography.bodyLarge, color: Color = SetupColors.ink, align: TextAlign? = null,
) = if (align == null) PakkaText(text, style, color) else PakkaText(text, style.copy(textAlign = align), color)

/** Swallows every touch before the page's own buttons see it. */
private suspend fun PointerInputScope.blockTaps() {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}

@Composable
private fun Chip(label: String, on: Boolean, onClick: () -> Unit) = PakkaChip(label, on, onClick = onClick)

@Preview(widthDp = 380, heightDp = 800)
@Composable
private fun SetupWizardPreview() {
    PakkaTheme {
        SetupWizard(
            SetupStep.FINISH, {}, false, 0, null, {}, {}, {}, acReady = true, acName = "Voltas", demo = false,
            later = listOf(LaterItem.DEVICES, LaterItem.ALERTS), onOpenLater = {}, tryDock = {}, tried = TryOutcome.Beep(24),
            tryBackEnabled = true, onFinish = {},
        )
    }
}

/** P1-13: Material's shared axis X: 30 dp, in over 300 ms (emphasised decelerate), out over 200 ms (emphasised accelerate). */
private fun AnimatedContentTransitionScope<SetupStep>.stepTransition(slide: Int): ContentTransform {
    val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
    return (slideInHorizontally(tween(300, easing = PakkaMotion.EmphDecel)) { slide * dir } + fadeIn(tween(300, easing = PakkaMotion.EmphDecel))) togetherWith
        (slideOutHorizontally(tween(200, easing = PakkaMotion.EmphAccel)) { -slide * dir } + fadeOut(tween(200, easing = PakkaMotion.EmphAccel)))
}
