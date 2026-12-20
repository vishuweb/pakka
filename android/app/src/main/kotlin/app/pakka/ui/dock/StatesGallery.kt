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
import app.pakka.core.input.Pick
import app.pakka.core.model.AcMode
import app.pakka.core.model.AcState
import app.pakka.core.model.FanLevel
import app.pakka.core.model.Plan
import app.pakka.core.model.PlanSource
import app.pakka.core.model.Step
import app.pakka.core.privacy.Receipt
import app.pakka.ui.theme.Mukta
import java.time.LocalDate
import java.time.ZoneId

/** Every state the app produces, day and night, for checking on the phone (debug builds only). */
object GalleryStates {
    private val zone: ZoneId = ZoneId.of("Asia/Kolkata")
    private fun at(day: Int, h: Int, m: Int) = LocalDate.of(2026, 12, day).atTime(h, m).atZone(zone).toInstant().toEpochMilli()
    private val fourAm = at(20, 4, 0)

    /**
     * The fixed time the gallery and previews show: Saturday 19 Dec, 8:42 pm by day and 10:42 pm at night. By day it
     * is inside the evening offer's hours, so the bedtime plan with its 4 am off-time is one the runner can make.
     */
    fun nowMs(night: Boolean) = if (night) at(19, 22, 42) else at(19, 20, 42)
    val bedtime = Plan(
        listOf(
            Step.TvPower(false),
            Step.FanSpeed(2),
            Step.AcSet(AcState(true, AcMode.COOL, 26, FanLevel.AUTO, swing = false, sleep = true)),
            Step.AcOffAt(fourAm),
        ),
        PlanSource.ROUTINE,
    )
    /** D11: the idle dock with the bedtime tile. */
    val eveningTile = DockUiState.IdleDay(26, bedtime = true)

    /** D5: every device set up. */
    val pictures = DockUiState.Picking(listOf(Pick.AC, Pick.FAN, Pick.TV))

    /** D10: shown 10 s ago, the resend due in 20 s. */
    val powerBack = DockUiState.PowerBack(24, nowMs(false) - 10_000, nowMs(false) + 20_000)
    val receipt = receiptFor(DockUiState.Verified(26))

    /**
     * The receipt a state's action would leave: 4 s of mic, and one photo of the AC's display only for an AC state; the
     * camera never looks at the TV or the fan. Its words are the real receipt's.
     */
    fun receiptFor(s: DockUiState): ReceiptView {
        val device = when (s) {
            is DockUiState.Sending -> s.device
            is DockUiState.Acknowledged -> s.device
            is DockUiState.SentUnconfirmed -> s.device
            is DockUiState.Failed -> s.device
            else -> DeviceGlyph.AC
        }
        val r = Receipt().apply {
            micMs(4_000)
            frames(if (device == DeviceGlyph.TV || device == DeviceGlyph.FAN) 0 else 1)
        }
        return ReceiptView.of(r)
    }

    /** The virtual AC the demo list shows in its pill. */
    val demoAc = AcState(true, AcMode.COOL, 26, FanLevel.AUTO, swing = false, sleep = false)

    /** (name, state, night) */
    val all: List<Triple<String, DockUiState, Boolean>> = listOf(
        Triple("Idle, day", DockUiState.IdleDay(26, offAtMs = fourAm), false),
        Triple("Idle, day, nothing confirmed yet", DockUiState.IdleDay(null), false),
        Triple("Idle, night", DockUiState.IdleNight(26, acOff = false, offAtMs = fourAm), true),
        Triple("Idle, night, AC confirmed off", DockUiState.IdleNight(null, acOff = true), true),
        Triple("Listening", DockUiState.Listening(4), false),
        Triple("Thinking (mic closed)", DockUiState.Listening(0), false),
        Triple("Read-back", DockUiState.ReadBack(bedtime), false),
        Triple("Waiting for yes", DockUiState.WaitingYes(bedtime), false),
        Triple("Waiting for yes, TV quieter", DockUiState.WaitingYes(Plan(listOf(Step.TvVolume(up = false)), PlanSource.GRAMMAR)), false),
        Triple("Waiting for yes, off-time only", DockUiState.WaitingYes(Plan(listOf(Step.AcOffAt(at(20, 0, 37))), PlanSource.GRAMMAR)), false),
        Triple("Sending", DockUiState.Sending(DeviceGlyph.AC, 26), false),
        Triple("Acknowledged", DockUiState.Acknowledged(26), false),
        Triple("TV heard by its sound", DockUiState.Acknowledged(null, DeviceGlyph.TV), false),
        Triple("Verified, night", DockUiState.Verified(26), true),
        Triple("Sent, not confirmed (fan)", DockUiState.SentUnconfirmed(DeviceGlyph.FAN, 2), false),
        Triple("Sending AC off", DockUiState.Sending(DeviceGlyph.AC_OFF, null), false),
        Triple("Chup (face down)", DockUiState.Chup, false),
        // D6: every failure offers 'Phir se' and the remote line.
        Triple("Failed after retry, with Phir se", DockUiState.Failed(DeviceGlyph.AC), false),
        Triple("Failed, night, with Phir se", DockUiState.Failed(DeviceGlyph.AC), true),
        Triple("Setup needed", DockUiState.SetupNeeded(), false),
        // D-32: night results in orange-red, next to the dim-red read-back and "Haan" pill.
        Triple("Acknowledged, night", DockUiState.Acknowledged(26), true),
        Triple("Sent, not confirmed (fan), night", DockUiState.SentUnconfirmed(DeviceGlyph.FAN, 2), true),
        Triple("Waiting for yes, night", DockUiState.WaitingYes(bedtime), true),
        // D9: by night the idle dock stays the clock; the setup screen shows after a press.
        Triple("Setup needed, night (after a press)", DockUiState.SetupNeeded(), true),
        // D3: the parent's own words, in place of "Boliye", until the read-back.
        Triple("Listening, words heard", DockUiState.Listening(4, "AC 24 kar do"), false),
        Triple("Thinking, words heard", DockUiState.Listening(0, "AC 24 kar do"), false),
        // D10: power-cut recovery's announce, by day only: 20 s of the 30 s left to stop the resend.
        Triple("Power back, AC returning (press to stop)", powerBack, false),
        // D5: the second miss in a row, with the AC, fan and TV set up; and with two of them.
        Triple("Pictures (second miss)", pictures, false),
        Triple("Pictures (second miss), night", pictures, true),
        Triple("Pictures, 2 tiles", DockUiState.Picking(listOf(Pick.AC, Pick.FAN)), false),
        // D11: switched on in Settings, 8 pm to 10 pm.
        Triple("Idle, evening, bedtime tile", eveningTile, false),
        // S7-13: the results the runner shows that were missing, S7-1's AC-off results among them.
        Triple("Verified", DockUiState.Verified(26), false),
        Triple("Sent, not confirmed (AC)", DockUiState.SentUnconfirmed(DeviceGlyph.AC, 26), false),
        Triple("Sending TV off", DockUiState.Sending(DeviceGlyph.TV, null), false),
        Triple("Sending fan", DockUiState.Sending(DeviceGlyph.FAN, null), false),
        Triple("Sent, not confirmed (TV)", DockUiState.SentUnconfirmed(DeviceGlyph.TV, null), false),
        Triple("Fan off sent", DockUiState.SentUnconfirmed(DeviceGlyph.FAN, null), false),
        Triple("Idle, day, AC confirmed off", DockUiState.IdleDay(null, acOff = true), false),
        Triple("Off-time alarm failed, night", DockUiState.Failed(DeviceGlyph.AC_OFF), true),
        Triple("AC off, beep", DockUiState.Acknowledged(null, DeviceGlyph.AC_OFF), false),
        Triple("AC off, sent", DockUiState.SentUnconfirmed(DeviceGlyph.AC_OFF, null), false),
        Triple("AC off, beep, night", DockUiState.Acknowledged(null, DeviceGlyph.AC_OFF), true),
    )

    /** The demo (D-19): the pill with the virtual AC, and "Simulated result" with each result. Shown after [all]. */
    val demo: List<Triple<String, DockUiState, Boolean>> = listOf(
        Triple("Demo: read-back", DockUiState.ReadBack(bedtime), false),
        Triple("Demo: sending", DockUiState.Sending(DeviceGlyph.AC, 26), false),
        Triple("Demo: acknowledged", DockUiState.Acknowledged(26), false),
        Triple("Demo: failed", DockUiState.Failed(DeviceGlyph.AC), false),
    )
}

/**
 * Tap to step through the states, then the demo's; the name is shown small at the bottom (chup draws nothing but the
 * name). Each state gets the receipt its action would leave.
 */
@Composable
fun StatesGallery() {
    var i by remember { mutableIntStateOf(0) }
    val count = GalleryStates.all.size + GalleryStates.demo.size
    val inDemo = i >= GalleryStates.all.size
    val (name, state, night) = if (inDemo) GalleryStates.demo[i - GalleryStates.all.size] else GalleryStates.all[i]
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        DockScreen(
            state, night, GalleryStates.receiptFor(state), onTalkAreaTap = { i = (i + 1) % count }, nowMs = GalleryStates.nowMs(night),
            demoAc = GalleryStates.demoAc.takeIf { inDemo },
        )
        BasicText(
            "${i + 1}/$count $name",
            Modifier.align(Alignment.BottomCenter).padding(4.dp),
            style = TextStyle(fontFamily = Mukta, color = Color(0xFF606060), fontSize = 12.sp),
        )
    }
}

private const val W = 800
private const val H = 380

@Preview(widthDp = 380, heightDp = 800) @Composable private fun PPortraitIdle() = DockScreen(DockUiState.IdleDay(26, GalleryStates.bedtime.steps.filterIsInstance<Step.AcOffAt>().first().atEpochMs), false, null, {}, nowMs = GalleryStates.nowMs(false))
@Preview(widthDp = 380, heightDp = 800) @Composable private fun PPortraitYes() = DockScreen(DockUiState.WaitingYes(GalleryStates.bedtime), false, null, {}, nowMs = GalleryStates.nowMs(false))
@Preview(widthDp = 380, heightDp = 800) @Composable private fun PPortraitVerified() = DockScreen(DockUiState.Verified(26), false, GalleryStates.receipt, {}, nowMs = GalleryStates.nowMs(false))
@Preview(widthDp = W, heightDp = H) @Composable private fun PIdleDay() = DockScreen(DockUiState.IdleDay(26), false, null, {}, nowMs = GalleryStates.nowMs(false))
@Preview(widthDp = W, heightDp = H) @Composable private fun PIdleNight() = DockScreen(DockUiState.IdleNight(26, false), true, null, {}, nowMs = GalleryStates.nowMs(true))
@Preview(widthDp = W, heightDp = H) @Composable private fun PListening() = DockScreen(DockUiState.Listening(4), false, null, {}, nowMs = GalleryStates.nowMs(false))
@Preview(widthDp = W, heightDp = H) @Composable private fun PReadBack() = DockScreen(DockUiState.ReadBack(GalleryStates.bedtime), false, null, {}, nowMs = GalleryStates.nowMs(false))
@Preview(widthDp = W, heightDp = H) @Composable private fun PReadBackNight() = DockScreen(DockUiState.ReadBack(GalleryStates.bedtime), true, null, {}, nowMs = GalleryStates.nowMs(true))
@Preview(widthDp = W, heightDp = H) @Composable private fun PWaitingYes() = DockScreen(DockUiState.WaitingYes(GalleryStates.bedtime), false, null, {}, nowMs = GalleryStates.nowMs(false))
@Preview(widthDp = W, heightDp = H) @Composable private fun PSending() = DockScreen(DockUiState.Sending(DeviceGlyph.AC, 26), false, null, {}, nowMs = GalleryStates.nowMs(false))
@Preview(widthDp = W, heightDp = H) @Composable private fun PAcknowledged() = DockScreen(DockUiState.Acknowledged(26), false, GalleryStates.receipt, {}, nowMs = GalleryStates.nowMs(false))
@Preview(widthDp = W, heightDp = H) @Composable private fun PAcknowledgedNight() = DockScreen(DockUiState.Acknowledged(26), true, GalleryStates.receipt, {}, nowMs = GalleryStates.nowMs(true))
@Preview(widthDp = W, heightDp = H) @Composable private fun PVerified() = DockScreen(DockUiState.Verified(26), false, GalleryStates.receipt, {}, nowMs = GalleryStates.nowMs(false))
@Preview(widthDp = W, heightDp = H) @Composable private fun PVerifiedNight() = DockScreen(DockUiState.Verified(26), true, GalleryStates.receipt, {}, nowMs = GalleryStates.nowMs(true))
@Preview(widthDp = W, heightDp = H) @Composable private fun PSent() = DockScreen(DockUiState.SentUnconfirmed(DeviceGlyph.FAN, 2), false, GalleryStates.receipt, {}, nowMs = GalleryStates.nowMs(false))
@Preview(widthDp = W, heightDp = H) @Composable private fun PFailed() = DockScreen(DockUiState.Failed(DeviceGlyph.AC), false, GalleryStates.receipt, {}, nowMs = GalleryStates.nowMs(false))
@Preview(widthDp = W, heightDp = H) @Composable private fun PFailedNight() = DockScreen(DockUiState.Failed(DeviceGlyph.AC), true, GalleryStates.receipt, {}, nowMs = GalleryStates.nowMs(true))
@Preview(widthDp = 380, heightDp = 800) @Composable private fun PPortraitPowerBack() = DockScreen(GalleryStates.powerBack, false, null, {}, nowMs = GalleryStates.nowMs(false))
@Preview(widthDp = W, heightDp = H) @Composable private fun PPowerBack() = DockScreen(GalleryStates.powerBack, false, null, {}, nowMs = GalleryStates.nowMs(false))
@Preview(widthDp = 380, heightDp = 800) @Composable private fun PPortraitPictures() = DockScreen(GalleryStates.pictures, false, null, {}, nowMs = GalleryStates.nowMs(false))
@Preview(widthDp = W, heightDp = H) @Composable private fun PPictures() = DockScreen(GalleryStates.pictures, false, null, {}, nowMs = GalleryStates.nowMs(false))
@Preview(widthDp = W, heightDp = H) @Composable private fun PPicturesNight() = DockScreen(GalleryStates.pictures, true, null, {}, nowMs = GalleryStates.nowMs(true))
@Preview(widthDp = 380, heightDp = 800) @Composable private fun PPortraitBedtimeTile() = DockScreen(GalleryStates.eveningTile, false, null, {}, nowMs = GalleryStates.nowMs(false))
@Preview(widthDp = W, heightDp = H) @Composable private fun PBedtimeTile() = DockScreen(GalleryStates.eveningTile, false, null, {}, nowMs = GalleryStates.nowMs(false))
@Preview(widthDp = W, heightDp = H) @Composable private fun PSetup() = DockScreen(DockUiState.SetupNeeded(), false, null, {}, nowMs = GalleryStates.nowMs(false))
