package app.pakka.ui.dock

import app.pakka.core.input.Pick
import app.pakka.core.model.AcMode
import app.pakka.core.model.AcState
import app.pakka.core.model.FanLevel
import app.pakka.core.model.Plan
import app.pakka.core.model.PlanSource
import app.pakka.core.model.Step
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** UI-UX §4.2, one test per row the Round 2 shots use. */
class DockRenderTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val fourAm = LocalDateTime.of(2026, 12, 19, 4, 0).atZone(zone).toInstant().toEpochMilli()
    private val sleep26 = AcState(true, AcMode.COOL, 26, FanLevel.AUTO, swing = false, sleep = true)
    private val bedtime = Plan(
        listOf(Step.TvPower(false), Step.FanSpeed(2), Step.AcSet(sleep26), Step.AcOffAt(fourAm)),
        PlanSource.ROUTINE,
    )

    private fun r(s: DockUiState, night: Boolean = false) = render(s, night, zone)

    /** D10: the power-back countdown is not a result: no receipt, no glyph, the setpoint in the idle tone. */
    @Test
    fun powerBackShowsNoReceipt() {
        val v = r(DockUiState.PowerBack(24, 1_000L, 31_000L))
        assertFalse(v.receipt)
        assertNull(v.state)
        assertEquals(Centre.Digits(24, idle = true), v.centre)
        assertNull(v.voice)
    }

    /** D5: the pictures are a question, not a result: no receipt, and V36 is the line they play. */
    @Test
    fun picturesHaveNoReceipt() {
        val v = r(DockUiState.Picking(listOf(Pick.AC, Pick.FAN, Pick.TV)))
        assertFalse(v.receipt)
        assertEquals(listOf(DeviceGlyph.AC, DeviceGlyph.FAN, DeviceGlyph.TV), v.rail.map { it.device })
        assertEquals(Centre.Empty, v.centre)
        assertEquals("V36", v.voice)
    }

    @Test
    fun idleDayShowsTheLastSetpoint() {
        val v = r(DockUiState.IdleDay(setpoint = 26))
        assertEquals(listOf(RailItem(DeviceGlyph.AC)), v.rail)
        assertEquals(Centre.Digits(26, idle = false), v.centre)
        assertFalse(v.receipt)
        assertNull(v.voice)
    }

    @Test
    fun idleNightUsesTheIdleToneAndAMoon() {
        assertEquals(Centre.Digits(26, idle = true), r(DockUiState.IdleNight(26, acOff = false), night = true).centre)
        assertEquals(listOf(RailItem(DeviceGlyph.AC, moon = true)), r(DockUiState.IdleNight(26, false), true).rail)
        val off = r(DockUiState.IdleNight(26, acOff = true), night = true)
        assertEquals(listOf(RailItem(DeviceGlyph.AC_OFF, moon = true)), off.rail)
        assertEquals(Centre.Empty, off.centre, "after the off-time there is no number")
    }

    @Test
    fun listeningShowsTheMicAndTheBar() {
        val v = r(DockUiState.Listening(segments = 3))
        assertEquals(StateGlyph.MIC, v.state)
        assertEquals(Centre.ListenBar(3), v.centre)
    }

    @Test
    fun readBackDrawsEveryDeviceOfThePlan() {
        val v = r(DockUiState.ReadBack(bedtime))
        assertEquals(
            listOf(
                RailItem(DeviceGlyph.TV, off = true),
                RailItem(DeviceGlyph.FAN, pips = 2),
                RailItem(DeviceGlyph.AC, moon = true, clockHour = 4),
            ),
            v.rail,
        )
        assertEquals(Centre.Digits(26, idle = false), v.centre)
        assertNull(v.state)
    }

    @Test
    fun waitingForYesAddsTheRing() {
        val v = r(DockUiState.WaitingYes(bedtime))
        assertEquals(StateGlyph.BUTTON_RING, v.state)
        assertEquals(3, v.rail.size)
        assertEquals(Centre.Digits(26, idle = false), v.centre)
    }

    @Test
    fun sendingKeepsTheTargetInTheIdleTone() {
        val v = r(DockUiState.Sending(DeviceGlyph.AC, target = 26))
        assertEquals(StateGlyph.IR_ARCS, v.state)
        assertEquals(Centre.Digits(26, idle = true), v.centre)
        assertNull(v.voice, "silent: the AC beeps")
    }

    @Test
    fun chupDrawsNothing() {
        val v = r(DockUiState.Chup)
        assertEquals(emptyList(), v.rail)
        assertEquals(null, v.state)
        assertEquals(Centre.Empty, v.centre)
        assertFalse(v.receipt)
    }

    @Test
    fun aTvHeardByItsSoundShowsTheTvAndNoDigit() {
        val v = r(DockUiState.Acknowledged(null, DeviceGlyph.TV))
        assertEquals(listOf(RailItem(DeviceGlyph.TV)), v.rail)
        assertEquals(StateGlyph.SOUND_WAVE, v.state)
        assertEquals(Centre.Empty, v.centre)
        assertEquals("V10", v.voice)
    }

    @Test
    fun resultLevels() {
        val ack = r(DockUiState.Acknowledged(26))
        assertEquals(StateGlyph.SOUND_WAVE, ack.state)
        assertEquals(Centre.Digits(26, idle = false), ack.centre)
        assertTrue(ack.receipt)
        assertEquals("V08", ack.voice)

        val ver = r(DockUiState.Verified(26))
        assertEquals(StateGlyph.DISPLAY_TICK, ver.state)
        assertEquals("V07", ver.voice)

        val sent = r(DockUiState.SentUnconfirmed(DeviceGlyph.FAN, level = 2))
        assertEquals(listOf(RailItem(DeviceGlyph.FAN)), sent.rail)
        assertEquals(StateGlyph.OUTLINED_ARROW, sent.state)
        assertEquals(Centre.Pips(2), sent.centre)
        assertEquals("V09", sent.voice)

        val sentAc = r(DockUiState.SentUnconfirmed(DeviceGlyph.AC, level = 26))
        assertEquals(Centre.Digits(26, idle = true), sentAc.centre, "not confirmed: idle tone")
    }

    @Test
    fun failedShowsNoNumber() {
        val day = r(DockUiState.Failed(DeviceGlyph.AC))
        assertEquals(StateGlyph.CROSS, day.state)
        assertEquals(Centre.Cross, day.centre)
        assertTrue(day.receipt)
        assertEquals("V12", day.voice)
        assertEquals("V13", r(DockUiState.Failed(DeviceGlyph.AC), night = true).voice)
    }

    @Test
    fun onlyVerifiedMaySayPakka() {
        val states = listOf(
            DockUiState.Acknowledged(26), DockUiState.SentUnconfirmed(DeviceGlyph.AC, 26),
            DockUiState.Failed(DeviceGlyph.AC), DockUiState.Sending(DeviceGlyph.AC, 26),
        )
        for (s in states) assertTrue(r(s).voice != "V07", "$s")
    }

    @Test
    fun setupNeededShowsTheQr() {
        val v = r(DockUiState.SetupNeeded("https://example.invalid/setup"))
        assertEquals(listOf(RailItem(DeviceGlyph.PHONE_WRENCH)), v.rail)
        assertEquals(Centre.Qr("https://example.invalid/setup"), v.centre)
        assertEquals("V22", v.voice)
    }

    /** D9: no setup link exists yet, so the setup-needed screen has no code to show. */
    @Test
    fun setupNeededWithoutACodeHasAnEmptyCentre() {
        val v = r(DockUiState.SetupNeeded())
        assertEquals(listOf(RailItem(DeviceGlyph.PHONE_WRENCH)), v.rail)
        assertEquals(Centre.Empty, v.centre)
        assertEquals("V22", v.voice)
        assertEquals(false, v.receipt)
    }

    @Test
    fun acOffPlanShowsTheOffGlyphAndNoNumber() {
        val off = Plan(listOf(Step.AcSet(sleep26.copy(power = false))), PlanSource.GRAMMAR)
        val v = r(DockUiState.ReadBack(off))
        assertEquals(listOf(RailItem(DeviceGlyph.AC_OFF)), v.rail)
        assertEquals(Centre.Empty, v.centre)
    }

    /** S7-6: the receipt counts sends (0 included) rather than crossing a mark out; the bin only after a photo. */
    @Test
    fun theReceiptCountsSendsAndShowsTheBinOnlyAfterAPhoto() {
        fun kinds(v: ReceiptView) = receiptItems(v).map { it.kind }
        val none = ReceiptView(4, 0, 0, "label")
        assertEquals(listOf(ReceiptItem.Kind.MIC, ReceiptItem.Kind.CAMERA, ReceiptItem.Kind.CLOUD), kinds(none))
        assertEquals(listOf("4 s", "0", "0"), receiptItems(none).map { it.text })
        val photo = ReceiptView(4, 3, 1, "label")
        assertEquals(listOf(ReceiptItem.Kind.MIC, ReceiptItem.Kind.CAMERA, ReceiptItem.Kind.BIN, ReceiptItem.Kind.CLOUD), kinds(photo))
        assertEquals("1", receiptItems(photo).last().text)
        val dock = java.io.File("src/main/kotlin/app/pakka/ui/dock").walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue(dock.isNotEmpty())
        for (f in dock) assertFalse("crossed" in f.readText(), "${f.name}: no crossed-out mark on the dock")
    }
}
