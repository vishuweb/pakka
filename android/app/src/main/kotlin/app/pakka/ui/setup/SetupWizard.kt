package app.pakka.ui.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import app.pakka.ui.theme.SetupColors

/**
 * A16: the first-run setup for the child. The short consent screen (what Pakka does and doesn't, with the Hinglish
 * lines to read out to the parent), the microphone disclosure right before the system prompt (FR-PRIV-5), who Pakka is
 * for (or the demo profile), the placement note and the AC's setup screens: pairing (A13), the display crop with its own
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
    val next = { onStep(SetupFlow({ granted }, now).next()) }
    val back = { onStep(SetupFlow({ granted }, now).back()) }
    var asked by remember { mutableStateOf<Int?>(null) }
    // The system prompt answered (either way): move on from the mic step.
    LaunchedEffect(micAnswers) {
        if (now == SetupStep.MIC && asked != null && micAnswers != asked) {
            asked = null
            next()
        }
    }
    Page(
        title = when (step) {
            SetupStep.ABOUT -> "What Pakka does"
            SetupStep.MIC -> "Microphone"
            SetupStep.PROFILE -> "Who is Pakka for?"
            SetupStep.NEXT_STEPS -> "Set up the AC"
            SetupStep.DEVICES -> "TV and fan"
            SetupStep.FINISH -> "Check and finish"
        },
        onBack = if (step == SetupStep.ABOUT) null else back,
    ) {
        when (step) {
            SetupStep.ABOUT -> {
                Text("Read this with the parent. Each line has the words to say to them.", 15, color = SetupColors.inkSoft)
                SetupCopy.ABOUT.forEach { l ->
                    Column(Modifier.border(1.dp, SetupColors.outline, RoundedCornerShape(6.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(l.english, 17)
                        Text(l.hinglish, 15, color = SetupColors.inkSoft)
                    }
                }
                Primary("We read it together: continue", next)
            }
            SetupStep.MIC -> {
                Text(SetupCopy.MIC, 17)
                if (micGranted) {
                    Text("Microphone access is on.", 16, FontWeight.SemiBold, color = SetupColors.pass)
                    Primary("Continue", next)
                } else {
                    Primary("Ask for microphone access") {
                        asked = micAnswers
                        onAskMic()
                    }
                    Button("Not now", next)
                }
            }
            SetupStep.PROFILE -> {
                var label by remember { mutableStateOf(profile?.label ?: Profile.DEMO.label) }
                Text("Alerts name the parent by this word only, never by name.", 15, color = SetupColors.inkSoft)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HomeLabel.entries.forEach { l -> Chip(l.name.lowercase().replaceFirstChar { it.uppercase() }, l == label) { label = l } }
                }
                Primary("Continue") {
                    onProfile(Profile(label))
                    next()
                }
                Button("Use the demo profile (Maa)") {
                    onProfile(Profile.DEMO)
                    next()
                }
            }
            SetupStep.NEXT_STEPS -> {
                Text(SetupCopy.PLACEMENT, 17)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button("Pair the AC", onPair)
                    Button("Display check", onCrop)
                    Button("Alerts", onAlerts)
                    Button("Power-cut check", onDrill)
                }
                Text("Each can be done now or later from the dock (long press). Without pairing, the dock asks for it.", 14, color = SetupColors.inkSoft)
                Primary("Continue", next)
            }
            SetupStep.DEVICES -> {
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
                    Text("Does your fan beep when it gets a command from its remote?", 16)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("Yes, it beeps", devices.fanBeeps == true) { onDevices.fanBeeps(true) }
                        Chip("No beep", devices.fanBeeps == false) { onDevices.fanBeeps(false) }
                    }
                }
                Primary("Continue", next)
            }
            SetupStep.FINISH -> {
                Text("What is set up now. Anything here can be done later from the dock (long press).", 15, color = SetupColors.inkSoft)
                checklist().forEach { item ->
                    Column(Modifier.border(1.dp, SetupColors.outline, RoundedCornerShape(6.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "${item.label}: " + when (item.state) {
                                SetupChecklist.State.DONE -> "done"
                                SetupChecklist.State.OFF -> "off"
                                SetupChecklist.State.MISSING -> "to do"
                            },
                            17, FontWeight.SemiBold,
                            color = if (item.state == SetupChecklist.State.DONE) SetupColors.pass else SetupColors.ink,
                        )
                        Text(item.note, 15, color = SetupColors.inkSoft)
                    }
                }
                Primary("Finish: go to the dock", onFinish)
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
    Column(Modifier.border(1.dp, SetupColors.outline, RoundedCornerShape(6.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(copy, 16)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("No $noun", picked == null) { onPick(null) }
            ids.forEach { id -> Chip(SetupCopy.name(id), picked == id) { onPick(id) } }
        }
        if (picked == null) return@Column
        when {
            tested -> Text("Tested: the $noun reacted.", 16, FontWeight.SemiBold, color = SetupColors.pass)
            asking -> {
                Text(
                    when (device) {
                        TestDevice.TV -> "Did the TV's volume go up?"
                        TestDevice.STB -> "Did the volume bar on the TV go up?"
                        TestDevice.FAN -> "Did the fan change speed?"
                    },
                    16,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button("Yes") { asking = false; actions.tested(device, true) }
                    Button("No") { asking = false; failed = true; actions.tested(device, false) }
                }
            }
            else -> {
                if (failed) Text(SetupCopy.DEVICES_RETRY, 15, color = SetupColors.inkSoft)
                Button("Test the $noun") { asking = true; actions.test(device) }
            }
        }
    }
}

/** Five channel-number boxes, digits only; each is saved as typed (an empty box clears its slot). */
@Composable
private fun FavouriteChannels(saved: Map<Int, String>, onChange: (Int, String?) -> Unit) {
    Column(Modifier.border(1.dp, SetupColors.outline, RoundedCornerShape(6.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(SetupCopy.DEVICES_FAVOURITES, 16)
        for (slot in 1..Favourites.SLOTS) {
            var text by remember(slot) { mutableStateOf(saved[slot] ?: "") }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("$slot", 17, FontWeight.SemiBold)
                BasicTextField(
                    value = text,
                    onValueChange = { v ->
                        text = v.filter { it in '0'..'9' }.take(4)
                        onChange(slot, Favourites.clean(text))
                    },
                    modifier = Modifier.widthIn(min = 120.dp).heightIn(min = 48.dp).border(1.dp, SetupColors.ink, RoundedCornerShape(6.dp))
                        .padding(horizontal = 12.dp, vertical = 12.dp).semantics { contentDescription = "Favourite channel $slot, channel number" },
                    textStyle = TextStyle(color = SetupColors.ink, fontSize = 17.sp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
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
    Page("Microphone", onBack = null) {
        Text(SetupCopy.MIC, 17)
        Primary("Ask for microphone access") {
            asked = micAnswers
            onAskMic()
        }
        Button("Not now", onDone)
    }
}

@Composable
private fun Page(title: String, onBack: (() -> Unit)?, body: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(SetupColors.surface).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            onBack?.let { Button("Back", it) }
            Text(title, 24, FontWeight.SemiBold)
        }
        body()
    }
}

@Composable
private fun Text(text: String, size: Int, weight: FontWeight = FontWeight.Normal, color: Color = SetupColors.ink) =
    BasicText(text, style = TextStyle(color = color, fontSize = size.sp, fontWeight = weight))

@Composable
private fun Button(label: String, onClick: () -> Unit) =
    BasicText(
        label,
        Modifier.heightIn(min = 48.dp).border(1.dp, SetupColors.ink, RoundedCornerShape(6.dp)).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        style = TextStyle(color = SetupColors.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium),
    )

/** UI-UX §4.3: the main action is mango with a 2 dp ink border. */
@Composable
private fun Primary(label: String, onClick: () -> Unit) =
    BasicText(
        label,
        Modifier.heightIn(min = 56.dp).background(SetupColors.mango, RoundedCornerShape(6.dp)).border(2.dp, SetupColors.ink, RoundedCornerShape(6.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        style = TextStyle(color = SetupColors.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    )

@Composable
private fun Chip(label: String, on: Boolean, onClick: () -> Unit) =
    BasicText(
        label,
        Modifier.heightIn(min = 48.dp).border(if (on) 2.dp else 1.dp, if (on) SetupColors.ink else SetupColors.outline, RoundedCornerShape(14.dp))
            .selectable(selected = on, role = Role.RadioButton, onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        style = TextStyle(color = SetupColors.ink, fontSize = 16.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal),
    )

@Preview(widthDp = 380, heightDp = 800)
@Composable
private fun SetupWizardPreview() {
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
