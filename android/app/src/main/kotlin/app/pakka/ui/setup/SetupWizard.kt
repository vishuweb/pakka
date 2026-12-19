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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.pakka.alerts.HomeLabel
import app.pakka.core.ir.fan.FanEncoders
import app.pakka.core.ir.tv.StbEncoders
import app.pakka.core.ir.tv.TvEncoders
import app.pakka.dock.TestDevice
import app.pakka.setup.Favourites
import app.pakka.setup.Profile
import app.pakka.setup.SetupChecklist
import app.pakka.setup.SetupCopy
import app.pakka.setup.SetupFlow
import app.pakka.setup.SetupStep
import app.pakka.ui.theme.PakkaAction
import app.pakka.ui.theme.PakkaButton
import app.pakka.ui.theme.PakkaCard
import app.pakka.ui.theme.PakkaChip
import app.pakka.ui.theme.PakkaScreen
import app.pakka.ui.theme.PakkaText
import app.pakka.ui.theme.PakkaTheme
import app.pakka.ui.theme.SetupColors

/**
 * A16: the first-run setup for the child. The short consent screen (what Pakka does and doesn't, with the Hinglish
 * lines to read out to the parent), the microphone disclosure right before the system prompt (FR-PRIV-5), who Pakka is
 * for (or the demo profile), the placement note and the AC's setup screens: pairing (A13), the display check with its own
 * camera disclosure (A11), alerts (A15) and the power-cut check (A10). Then the TV and fan with a test each (UI-UX §4.3
 * step 8) and the finish list (step 12). Step 4 (keep running) and the teach-back are final-only.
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
    onCrop: () -> Unit,
    onAlerts: () -> Unit,
    onDrill: () -> Unit,
    devices: DeviceSetup,
    onDevices: DeviceSetupActions,
    checklist: () -> List<SetupChecklist.Item>,
    onFinish: () -> Unit,
) {
    // The step lives in the activity, so the wizard resumes where it was after pairing, crop or alerts.
    val now by rememberUpdatedState(step)
    val granted by rememberUpdatedState(micGranted)
    val advance = { onStep(SetupFlow({ granted }, now).next()) }
    val retreat = { onStep(SetupFlow({ granted }, now).back()) }
    var asked by remember { mutableStateOf<Int?>(null) }
    // The system prompt answered (either way): move on from the mic step.
    LaunchedEffect(micAnswers) {
        if (now == SetupStep.MIC && asked != null && micAnswers != asked) {
            asked = null
            advance()
        }
    }
    // Each step is its own screen; a step forward slides in from the right, a step back from the left.
    // The opaque surface stops the window background showing through while the two pages fade.
    AnimatedContent(
        step, Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
        transitionSpec = { stepTransition() }, label = "setup step",
    ) { shown ->
        // The page that is sliding out stays drawn for a moment: it takes no taps, and its Continue and Back act
        // only while it is the current step, so a quick double tap cannot skip a step. Its system Back is off too.
        val live = shown == now
        val next = { if (shown == now) advance() }
        val back = { if (shown == now) retreat() }
        val leaving = transition.targetState == EnterExitState.PostExit
        val t = MaterialTheme.typography
        Box(if (leaving) Modifier.pointerInput(Unit) { blockTaps() } else Modifier) {
            when (shown) {
                SetupStep.ABOUT -> Page(
                    "What Pakka does", null, live, main = PakkaAction("We read it together: continue", onClick = next),
                    readFirst = "Scroll to the end: read every line with the parent first.",
                ) {
                    Text("Read this with the parent. Each line has the words to say to them.", t.bodyMedium, SetupColors.inkSoft)
                    SetupCopy.ABOUT.forEach { l ->
                        PakkaCard(spacing = 4.dp) {
                            Text(l.english, t.bodyLarge)
                            Text(l.hinglish, t.bodyMedium, SetupColors.inkSoft)
                        }
                    }
                }
                SetupStep.MIC -> Page(
                    "Microphone", back, live,
                    main = if (micGranted) {
                        PakkaAction("Continue", onClick = next)
                    } else {
                        PakkaAction("Ask for microphone access") {
                            asked = micAnswers
                            onAskMic()
                        }
                    },
                    others = if (micGranted) emptyList() else listOf(PakkaAction("Not now", onClick = next)),
                ) {
                    Text(SetupCopy.MIC, t.bodyLarge)
                    if (micGranted) Text("Microphone access is on.", t.titleMedium, SetupColors.pass)
                }
                SetupStep.PROFILE -> {
                    var label by remember { mutableStateOf(profile?.label ?: Profile.DEMO.label) }
                    Page(
                        "Who is Pakka for?", back, live,
                        main = PakkaAction("Continue") {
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
                            HomeLabel.entries.forEach { l -> Chip(l.name.lowercase().replaceFirstChar { it.uppercase() }, l == label) { label = l } }
                        }
                    }
                }
                SetupStep.NEXT_STEPS -> Page("Set up the AC", back, live, main = PakkaAction("Continue", onClick = next)) {
                    Text(SetupCopy.PLACEMENT, t.bodyLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PakkaButton("Pair the AC", onClick = onPair)
                        PakkaButton("Display check", onClick = onCrop)
                        PakkaButton("Alerts", onClick = onAlerts)
                        PakkaButton("Power-cut check", onClick = onDrill)
                    }
                    Text("Each can be done now or later from the dock (long press). Without pairing, the dock asks for it.", t.bodyMedium, SetupColors.inkSoft)
                }
                SetupStep.DEVICES -> Page("TV and fan", back, live, main = PakkaAction("Continue", onClick = next)) {
                    DevicePicker("TV", SetupCopy.DEVICES_TV, TvEncoders.all.map { it.id }, devices.tv, devices.tvTested, TestDevice.TV, onDevices) {
                        onDevices.pickTv(it)
                    }
                    DevicePicker("set-top box", SetupCopy.DEVICES_STB, StbEncoders.all.map { it.id }, devices.stb, devices.stbTested, TestDevice.STB, onDevices) {
                        onDevices.pickStb(it)
                    }
                    if (devices.stb != null) FavouriteChannels(devices.favourites, onDevices::favourite)
                    DevicePicker("fan", SetupCopy.DEVICES_FAN, FanEncoders.all.map { it.id }, devices.fan, devices.fanTested, TestDevice.FAN, onDevices) {
                        onDevices.pickFan(it)
                    }
                    if (devices.fan != null && devices.fanTested) {
                        Text("Does your fan beep when it gets a command from its remote?", t.bodyLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("Yes, it beeps", devices.fanBeeps == true) { onDevices.fanBeeps(true) }
                            Chip("No beep", devices.fanBeeps == false) { onDevices.fanBeeps(false) }
                        }
                    }
                }
                SetupStep.FINISH -> Page("Check and finish", back, live, main = PakkaAction("Finish: go to the dock", onClick = onFinish)) {
                    Text("What is set up now. Anything here can be done later from the dock (long press).", t.bodyMedium, SetupColors.inkSoft)
                    checklist().forEach { item ->
                        PakkaCard(spacing = 2.dp) {
                            Text(
                                "${item.label}: " + when (item.state) {
                                    SetupChecklist.State.DONE -> "done"
                                    SetupChecklist.State.OFF -> "off"
                                    SetupChecklist.State.MISSING -> "to do"
                                },
                                t.titleMedium,
                                if (item.state == SetupChecklist.State.DONE) SetupColors.pass else SetupColors.ink,
                            )
                            Text(item.note, t.bodyMedium, SetupColors.inkSoft)
                        }
                    }
                }
            }
        }
    }
}

/** Wizard step 8's saved choices (A16). Device ids are the encoder ids ("LG_TV"); null is none. */
data class DeviceSetup(
    val tv: String? = null,
    val tvTested: Boolean = false,
    val stb: String? = null,
    val stbTested: Boolean = false,
    val favourites: Map<Int, String> = emptyMap(),
    val fan: String? = null,
    val fanTested: Boolean = false,
    val fanBeeps: Boolean? = null,
)

interface DeviceSetupActions {
    fun pickTv(id: String?)
    fun pickStb(id: String?)
    fun pickFan(id: String?)

    /** A favourite channel's digits, or null to clear the slot. */
    fun favourite(slot: Int, digits: String?)

    /** Sends the device's test key (TV or box volume up, fan speed 2). */
    fun test(device: TestDevice)

    /** The child's answer: did the device react? */
    fun tested(device: TestDevice, ok: Boolean)
    fun fanBeeps(beeps: Boolean)
}

/** One device: none or a brand, then Test and "did it react?". A failed test leaves it to test again or choose none. */
@Composable
private fun DevicePicker(
    noun: String, copy: String, ids: List<String>, picked: String?, tested: Boolean, device: TestDevice,
    actions: DeviceSetupActions, onPick: (String?) -> Unit,
) {
    var asking by remember(picked) { mutableStateOf(false) }
    var failed by remember(picked) { mutableStateOf(false) }
    val t = MaterialTheme.typography
    PakkaCard(spacing = 8.dp) {
        Text(copy, t.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("No $noun", picked == null) { onPick(null) }
            ids.forEach { id -> Chip(SetupCopy.name(id), picked == id) { onPick(id) } }
        }
        if (picked == null) return@PakkaCard
        when {
            tested -> Text("Tested: the $noun reacted.", t.titleMedium, SetupColors.pass)
            asking -> {
                Text(
                    when (device) {
                        TestDevice.TV -> "Did the TV's volume go up?"
                        TestDevice.STB -> "Did the volume bar on the TV go up?"
                        TestDevice.FAN -> "Did the fan change speed?"
                    },
                    t.bodyLarge,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PakkaButton("Yes") { asking = false; actions.tested(device, true) }
                    PakkaButton("No") { asking = false; failed = true; actions.tested(device, false) }
                }
            }
            else -> {
                if (failed) Text(SetupCopy.DEVICES_RETRY, t.bodyMedium, SetupColors.inkSoft)
                PakkaButton("Test the $noun") { asking = true; actions.test(device) }
            }
        }
    }
}

/** Five channel-number boxes, digits only; each is saved as typed (an empty box clears its slot). */
@Composable
private fun FavouriteChannels(saved: Map<Int, String>, onChange: (Int, String?) -> Unit) {
    val t = MaterialTheme.typography
    PakkaCard(spacing = 8.dp) {
        Text(SetupCopy.DEVICES_FAVOURITES, t.bodyLarge)
        for (slot in 1..Favourites.SLOTS) {
            var text by remember(slot) { mutableStateOf(saved[slot] ?: "") }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("$slot", t.titleMedium)
                OutlinedTextField(
                    value = text,
                    onValueChange = { v ->
                        text = v.filter { it in '0'..'9' }.take(4)
                        onChange(slot, Favourites.clean(text))
                    },
                    modifier = Modifier.widthIn(min = 120.dp).semantics { contentDescription = "Favourite channel $slot, channel number" },
                    placeholder = { androidx.compose.material3.Text("Channel no.") },
                    textStyle = t.bodyLarge,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = MaterialTheme.shapes.small,
                )
            }
        }
    }
}

/** The microphone disclosure alone, when setup is done but access was never given (FR-PRIV-5: never a bare prompt). */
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
        main = PakkaAction("Ask for microphone access") {
            asked = micAnswers
            onAskMic()
        },
        others = listOf(PakkaAction("Not now", onClick = onDone)),
    ) {
        Text(SetupCopy.MIC, MaterialTheme.typography.bodyLarge)
    }
}

/** One wizard page; [backEnabled] is false on the page sliding out, so only the current page answers Back (G6). */
@Composable
private fun Page(
    title: String,
    onBack: (() -> Unit)?,
    backEnabled: Boolean = true,
    main: PakkaAction? = null,
    others: List<PakkaAction> = emptyList(),
    readFirst: String? = null,
    body: @Composable () -> Unit,
) = PakkaScreen(title, onBack, backEnabled = backEnabled, main = main, others = others, readFirst = readFirst) { body() }

@Composable
private fun Text(text: String, style: TextStyle = MaterialTheme.typography.bodyLarge, color: Color = SetupColors.ink) = PakkaText(text, style, color)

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
            SetupStep.DEVICES, {}, false, 0, null, {}, {}, {}, {}, {}, {}, DeviceSetup(tv = "LG_TV", fan = "ATOMBERG_FAN", fanTested = true),
            object : DeviceSetupActions {
                override fun pickTv(id: String?) = Unit
                override fun pickStb(id: String?) = Unit
                override fun pickFan(id: String?) = Unit
                override fun favourite(slot: Int, digits: String?) = Unit
                override fun test(device: TestDevice) = Unit
                override fun tested(device: TestDevice, ok: Boolean) = Unit
                override fun fanBeeps(beeps: Boolean) = Unit
            },
            { emptyList() }, {},
        )
    }
}

private fun AnimatedContentTransitionScope<SetupStep>.stepTransition(): ContentTransform {
    val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
    return (slideInHorizontally(tween(300)) { it / 5 * dir } + fadeIn(tween(300))) togetherWith
        (slideOutHorizontally(tween(200)) { -it / 5 * dir } + fadeOut(tween(200)))
}
