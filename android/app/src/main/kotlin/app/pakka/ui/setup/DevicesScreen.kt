package app.pakka.ui.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.pakka.core.ir.fan.FanEncoders
import app.pakka.core.ir.tv.StbEncoders
import app.pakka.core.ir.tv.TvEncoders
import app.pakka.dock.TestDevice
import app.pakka.setup.Favourites
import app.pakka.setup.SetupCopy
import app.pakka.ui.theme.PakkaAction
import app.pakka.ui.theme.PakkaButton
import app.pakka.ui.theme.PakkaCard
import app.pakka.ui.theme.PakkaChip
import app.pakka.ui.theme.PakkaScreen
import app.pakka.ui.theme.PakkaText
import app.pakka.ui.theme.SetupColors

/**
 * S3: the TV, set-top box and fan, each picked and tested (UI-UX §4.3 step 8). Opened from Settings' 'Finish setting up'
 * card or the finish page's tile; no longer a first-run page.
 */
@Composable
fun DevicesScreen(devices: DeviceSetup, actions: DeviceSetupActions, onClose: () -> Unit) {
    val t = MaterialTheme.typography
    PakkaScreen("TV and fan", onBack = onClose, main = PakkaAction("Done", onClick = onClose)) {
        DevicePicker("TV", SetupCopy.DEVICES_TV, TvEncoders.all.map { it.id }, devices.tv, devices.tvTested, TestDevice.TV, actions) {
            actions.pickTv(it)
        }
        DevicePicker("set-top box", SetupCopy.DEVICES_STB, StbEncoders.all.map { it.id }, devices.stb, devices.stbTested, TestDevice.STB, actions) {
            actions.pickStb(it)
        }
        if (devices.stb != null) FavouriteChannels(devices.favourites, actions::favourite)
        DevicePicker("fan", SetupCopy.DEVICES_FAN, FanEncoders.all.map { it.id }, devices.fan, devices.fanTested, TestDevice.FAN, actions) {
            actions.pickFan(it)
        }
        if (devices.fan != null && devices.fanTested) {
            Text("Does your fan beep when it gets a command from its remote?", t.bodyLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Yes, it beeps", devices.fanBeeps == true) { actions.fanBeeps(true) }
                Chip("No beep", devices.fanBeeps == false) { actions.fanBeeps(false) }
            }
        }
    }
}

/** The TV and fan screen's saved choices (A16). Device ids are the encoder ids ("LG_TV"); null is none. */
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
            tested -> Text("Tested: the $noun reacted.", t.titleMedium, SetupColors.ink)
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

@Composable
private fun Text(text: String, style: TextStyle = MaterialTheme.typography.bodyLarge, color: Color = SetupColors.ink) = PakkaText(text, style, color)

@Composable
private fun Chip(label: String, on: Boolean, onClick: () -> Unit) = PakkaChip(label, on, onClick = onClick)
