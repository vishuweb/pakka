package app.pakka.ui.dock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pakka.core.model.AcMode
import app.pakka.core.model.AcState
import app.pakka.core.model.FanLevel
import app.pakka.core.model.Plan
import app.pakka.core.model.PlanSource
import app.pakka.core.model.Step
import app.pakka.ui.theme.Mukta
import java.time.LocalDate
import java.time.ZoneId

/** Every built state, day and night, for checking on the phone (debug builds only). */
object GalleryStates {
    private val zone: ZoneId = ZoneId.of("Asia/Kolkata")
    private val fourAm = LocalDate.of(2026, 12, 19).atTime(4, 0).atZone(zone).toInstant().toEpochMilli()
    val bedtime = Plan(
        listOf(
            Step.TvPower(false),
            Step.FanSpeed(2),
            Step.AcSet(AcState(true, AcMode.COOL, 26, FanLevel.AUTO, swing = false, sleep = true)),
            Step.AcOffAt(fourAm),
        ),
        PlanSource.ROUTINE,
    )
    val receipt = ReceiptView(micSeconds = 4, frames = 1, networkSends = 0, label = "mic 4 s · 1 frame deleted · nothing sent")

    /** (name, state, night) */
    val all: List<Triple<String, DockUiState, Boolean>> = listOf(
        Triple("Idle, day", DockUiState.IdleDay(26), false),
        Triple("Idle, night", DockUiState.IdleNight(26, acOff = false), true),
        Triple("Idle, night, after off-time", DockUiState.IdleNight(26, acOff = true), true),
        Triple("Listening", DockUiState.Listening(3), false),
        Triple("Read-back", DockUiState.ReadBack(bedtime), false),
        Triple("Waiting for yes", DockUiState.WaitingYes(bedtime), false),
        Triple("Sending", DockUiState.Sending(DeviceGlyph.AC, 26), false),
        Triple("Acknowledged", DockUiState.Acknowledged(26), false),
        Triple("TV heard by its sound", DockUiState.Acknowledged(null, DeviceGlyph.TV), false),
        Triple("Verified, night", DockUiState.Verified(26), true),
        Triple("Sent, not confirmed (fan)", DockUiState.SentUnconfirmed(DeviceGlyph.FAN, 2), false),
        Triple("Failed after retry", DockUiState.Failed(DeviceGlyph.AC), false),
        Triple("Failed, night", DockUiState.Failed(DeviceGlyph.AC), true),
        Triple("Setup needed", DockUiState.SetupNeeded("https://pakka.invalid/setup"), false),
    )
}

/** Tap to step through the states; the name is shown small at the bottom. */
@Composable
fun StatesGallery() {
    var i by remember { mutableIntStateOf(0) }
    val (name, state, night) = GalleryStates.all[i]
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        DockScreen(state, night, GalleryStates.receipt, onTalkAreaTap = { i = (i + 1) % GalleryStates.all.size })
        BasicText(
            "${i + 1}/${GalleryStates.all.size} $name",
            Modifier.align(Alignment.BottomCenter).padding(4.dp),
            style = TextStyle(fontFamily = Mukta, color = Color(0xFF606060), fontSize = 12.sp),
        )
    }
}

private const val W = 800
private const val H = 380

@Preview(widthDp = W, heightDp = H) @Composable private fun PIdleDay() = DockScreen(DockUiState.IdleDay(26), false, null, {})
@Preview(widthDp = W, heightDp = H) @Composable private fun PIdleNight() = DockScreen(DockUiState.IdleNight(26, false), true, null, {})
@Preview(widthDp = W, heightDp = H) @Composable private fun PListening() = DockScreen(DockUiState.Listening(3), false, null, {})
@Preview(widthDp = W, heightDp = H) @Composable private fun PReadBack() = DockScreen(DockUiState.ReadBack(GalleryStates.bedtime), false, null, {})
@Preview(widthDp = W, heightDp = H) @Composable private fun PReadBackNight() = DockScreen(DockUiState.ReadBack(GalleryStates.bedtime), true, null, {})
@Preview(widthDp = W, heightDp = H) @Composable private fun PWaitingYes() = DockScreen(DockUiState.WaitingYes(GalleryStates.bedtime), false, null, {})
@Preview(widthDp = W, heightDp = H) @Composable private fun PSending() = DockScreen(DockUiState.Sending(DeviceGlyph.AC, 26), false, null, {})
@Preview(widthDp = W, heightDp = H) @Composable private fun PAcknowledged() = DockScreen(DockUiState.Acknowledged(26), false, GalleryStates.receipt, {})
@Preview(widthDp = W, heightDp = H) @Composable private fun PVerified() = DockScreen(DockUiState.Verified(26), false, GalleryStates.receipt, {})
@Preview(widthDp = W, heightDp = H) @Composable private fun PVerifiedNight() = DockScreen(DockUiState.Verified(26), true, GalleryStates.receipt, {})
@Preview(widthDp = W, heightDp = H) @Composable private fun PSent() = DockScreen(DockUiState.SentUnconfirmed(DeviceGlyph.FAN, 2), false, GalleryStates.receipt, {})
@Preview(widthDp = W, heightDp = H) @Composable private fun PFailed() = DockScreen(DockUiState.Failed(DeviceGlyph.AC), false, GalleryStates.receipt, {})
@Preview(widthDp = W, heightDp = H) @Composable private fun PFailedNight() = DockScreen(DockUiState.Failed(DeviceGlyph.AC), true, GalleryStates.receipt, {})
@Preview(widthDp = W, heightDp = H) @Composable private fun PSetup() = DockScreen(DockUiState.SetupNeeded("https://pakka.invalid/setup"), false, null, {})
