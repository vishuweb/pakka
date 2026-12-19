package app.pakka.dock

import app.pakka.core.alerts.AlertQueue
import app.pakka.core.alerts.Consent
import app.pakka.core.alerts.FaultType
import app.pakka.core.alerts.PendingAlert
import app.pakka.core.audio.BeepEvent
import app.pakka.core.audio.BeepKind
import app.pakka.core.audio.dsp.Synth
import app.pakka.core.audio.dsp.ToneOnsetDetector
import app.pakka.core.input.DockPhase
import app.pakka.core.input.TapAction
import app.pakka.core.ir.Encoders
import app.pakka.core.ir.FakeIrPort
import app.pakka.core.ir.fan.AtombergFan
import app.pakka.core.ir.tv.LgTv
import app.pakka.core.ir.tv.TvKey
import app.pakka.core.model.AcState
import app.pakka.core.model.DisplayRead
import app.pakka.core.night.NightPolicy
import app.pakka.core.nlu.Clip
import app.pakka.core.nlu.DayPart
import app.pakka.core.nlu.IntentGrammar
import app.pakka.core.nlu.Phrases
import app.pakka.core.nlu.ToolCall
import app.pakka.core.power.RestoreAction
import app.pakka.core.verify.OutcomeLevel
import app.pakka.demo.DemoIrPort
import app.pakka.demo.VirtualAc
import app.pakka.pairing.PairedAc
import app.pakka.pairing.PairedAcStore
import app.pakka.pairing.PairingDriver
import app.pakka.speech.ListenResult
import app.pakka.speech.Listener
import app.pakka.tts.Voice
import app.pakka.tts.VoiceLines
import app.pakka.ui.dock.DeviceGlyph
import app.pakka.ui.dock.DockUiState
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class ActionRunnerTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val lg = Encoders.byId("LG")

    /** Speaks each clip in 400 ms of virtual time. */
    private class FakeVoice(private val now: () -> Long) : Voice {
        val said = mutableListOf<List<Clip>>()
        override suspend fun say(clips: List<Clip>) {
            said += clips
            delay(400L * clips.size)
        }
    }

    /** Hears what it is given, one result per listen; a Throwable is thrown (the mic could not start). */
    private class FakeListener(vararg results: Any) : Listener {
        private val queue = ArrayDeque(results.toList())
        var ended = 0
        var listens = 0
        override suspend fun listen(windowMs: Long): ListenResult {
            listens++
            delay(1_500)
            return when (val r = queue.removeFirstOrNull() ?: ListenResult.Silence) {
                is Throwable -> throw r
                else -> r as ListenResult
            }
        }
        override fun endOfSpeech() { ended++ }
    }

    /**
     * A fake AC heard through the beep detector: for each window it renders Synth audio (room noise, and the AC's beep
     * [delayMs] after the frame if it answers) and runs plan 1 C8's detector over it.
     */
    private class SynthBeeps(val answers: Boolean, val kind: () -> BeepKind, val delayMs: Int = 300) : BeepSource {
        var calls = 0
        override suspend fun beeps(afterNs: Long, windowMs: Long): List<BeepEvent> {
            calls++
            delay(windowMs)
            val lead = 600
            val audio = Synth.noise(lead + windowMs.toInt(), -60.0)
            if (answers) {
                val t = VirtualAc.TEMPLATES.getValue(kind())
                repeat(t.count) { k ->
                    Synth.put(audio, Synth.sine(t.freqHz.toDouble(), t.durationMs, -20.0), lead + delayMs + k * (t.durationMs + 150))
                }
            }
            val d = ToneOnsetDetector()
            val out = Synth.frames(audio, t0Ns = afterNs - lead * 1_000_000L).flatMap { d.feed(it) } + d.flush()
            return out
        }
    }

    private class FakeDisplay(var value: DisplayRead?) : DisplaySource {
        var port: FakeIrPort? = null
        var preparedBeforeSend: Boolean? = null
        var use = FrameUse.NONE
        var finishes = 0
        override fun prepare() {
            if (preparedBeforeSend == null) preparedBeforeSend = port?.sent?.isEmpty() ?: true
        }
        override suspend fun read(notBeforeNs: Long): DisplayRead? = value
        override fun finish(): FrameUse {
            finishes++
            return use.also { use = FrameUse.NONE }
        }
    }

    private class FakeOffTimer : OffTimer {
        val scheduled = mutableListOf<Long>()
        var pending: Long? = null
        override fun schedule(atEpochMs: Long) { scheduled += atEpochMs; pending = atEpochMs }
        override fun cancel() { pending = null }
        override fun pendingAt() = pending
    }

    private inner class Rig(
        scope: TestScope,
        at: LocalTime,
        listener: FakeListener = FakeListener(ListenResult.Heard("सो रहा हूँ", ByteArray(0))),
        display: DisplaySource? = null,
        answers: Boolean = true,
        planner: Planner? = null,
        sendAlert: (suspend (PendingAlert) -> Boolean)? = null,
        consented: Set<FaultType> = setOf(FaultType.AC_NOT_RESPONDING),
        home: Home = Home(ac = lg),
        levels: List<Double?> = emptyList(),
        chup: () -> Boolean = { false },
    ) {
        /** TV sound levels (dBFS) for each mic window, in order; null once they run out (no mic). */
        val levels = ArrayDeque(levels)
        val windows = mutableListOf<Long>()
        val base = LocalDate.of(2026, 12, 18).atTime(at).atZone(zone).toInstant().toEpochMilli()
        val clock = { base + scope.testScheduler.currentTime }
        val port = FakeIrPort()

        /** The AC's beep for the last frame: off gives the long beep, the first frame (AC was off) beep-beep, then beep. */
        val beeps = SynthBeeps(answers, kind = {
            when {
                port.sent.last() == lg.discreteOff -> BeepKind.STOP
                port.sent.count { it != lg.discreteOff } == 1 && port.sent.size == 1 -> BeepKind.START
                else -> BeepKind.SET
            }
        })
        val voice = FakeVoice(clock)
        val trace = mutableListOf<String>()
        val offTimer = FakeOffTimer()
        val alerts = AlertQueue(
            consent = { Consent(consented, camera = true, network = true) },
            night = NightPolicy(), zone = zone, newKey = { "k1" },
        )
        val states = mutableListOf<DockUiState>()
        val runner = ActionRunner(
            scope = scope.backgroundScope, ir = port, voice = voice, listener = listener,
            grammar = IntentGrammar(Phrases.DEFAULT), planner = planner, beeps = beeps, display = display,
            alerts = alerts, trace = { trace += it }, night = NightPolicy(), clock = clock, zone = zone,
            home = { home }, templates = { VirtualAc.TEMPLATES }, offTimer = offTimer,
            io = StandardTestDispatcher(scope.testScheduler), sendAlert = sendAlert,
            soundLevel = { ms -> windows += ms; delay(ms); this.levels.removeFirstOrNull() },
            chup = chup,
        )
        val listen = listener

        init {
            scope.backgroundScope.launch(UnconfinedTestDispatcher(scope.testScheduler)) {
                runner.ui.collect { states += it }
            }
        }

        /** A yes tap [ms] after the read-back starts. */
        fun yesAfterReadBackStarts(scope: CoroutineScope, ms: Long) = scope.launch {
            runner.phase.first { it == DockPhase.READBACK }
            delay(ms)
            runner.taps.emit(TapAction.YES)
        }

        /** Waits until [n] requests have finished: each writes its trace line last. */
        suspend fun done(n: Int = 1) {
            while (trace.size < n) delay(50)
        }
    }

    private val four = Clip.Hour(4, DayPart.SUBAH)

    // ---- A16 step 8: device tests -------------------------------------------------------------------------------

    @Test
    fun theTvTestSendsOneVolumeUpWithNoReadBackOrSoundCheck() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), home = withTvAndFan)
        r.runner.submit(ActionRequest.DeviceTest(TestDevice.TV))
        r.done(1)
        assertEquals(listOf(LgTv.key(TvKey.VOL_UP)), r.port.sent)
        assertTrue(r.voice.said.isEmpty() && r.windows.isEmpty())
        assertTrue("\"path\":\"device_test\"" in r.trace[0], r.trace[0])
        assertEquals(DockPhase.IDLE, r.runner.phase.value)
    }

    @Test
    fun theFanTestSendsSpeed2AndNothingWithNoFan() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), home = withTvAndFan)
        r.runner.submit(ActionRequest.DeviceTest(TestDevice.FAN))
        r.done(1)
        assertEquals(listOf(AtombergFan.speed(2)), r.port.sent)

        val none = Rig(this, LocalTime.of(15, 0))
        none.runner.submit(ActionRequest.DeviceTest(TestDevice.FAN))
        none.runner.submit(ActionRequest.DeviceTest(TestDevice.TV))
        none.done(2)
        assertTrue(none.port.sent.isEmpty())
    }

    @Test
    fun theBoxTestSendsItsVolumeUp() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), home = Home(ac = lg, stb = LgTv))
        r.runner.submit(ActionRequest.DeviceTest(TestDevice.STB))
        r.done(1)
        assertEquals(listOf(LgTv.key(TvKey.VOL_UP)), r.port.sent)
    }

    @Test
    fun aFavouriteChannelSendsItsDigitsThroughTheBox() = runTest {
        val r = Rig(
            this, LocalTime.of(20, 0), listener = FakeListener(ListenResult.Heard("दूसरा चैनल लगाओ", ByteArray(0))),
            home = Home(ac = lg, stb = LgTv, favourites = mapOf(2 to "105")),
        )
        r.yesAfterReadBackStarts(this, 1_000)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(listOf(TvKey.DIGIT_1, TvKey.DIGIT_0, TvKey.DIGIT_5).map { LgTv.key(it) }, r.port.sent, "${r.voice.said} ${r.trace}")
        assertTrue(r.voice.said.last().containsAll(VoiceLines.channelSent(2)), "${r.voice.said.last()}")
    }

    @Test
    fun repeatedDeviceTestsStayInsideTheRateLimit() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), home = withTvAndFan)
        repeat(8) { r.runner.submit(ActionRequest.DeviceTest(TestDevice.TV)) }
        r.done(8)
        assertEquals(6, r.port.sent.size, "at most 6 commands a minute, tests included")
        assertTrue("\"rate_limited\":true" in r.trace.last(), r.trace.last())
    }

    // ---- A17: chup ------------------------------------------------------------------------------------------------

    @Test
    fun aPressInChupSkipsListeningAsksTheOfferAndCapsTheResultAtSent() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), chup = { true })
        r.yesAfterReadBackStarts(this, 1_000)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(0, r.listen.listens, "the mic is off: nothing to hear")
        assertEquals(VoiceLines.micOff(), r.voice.said.first())
        assertEquals(VoiceLines.v02d(26), r.voice.said[1])
        assertEquals(1, r.port.sent.size, "SENT: never a retry")
        assertEquals(0, r.beeps.calls, "no beep window in chup")
        assertTrue(DockUiState.SentUnconfirmed(DeviceGlyph.AC, 26) in r.states, "${r.states}")
        assertEquals(VoiceLines.sent(26, null) + VoiceLines.chupTail(), r.voice.said.last())
        assertTrue("\"path\":\"chup\"" in r.trace[0] && "\"verify\":\"SENT\"" in r.trace[0], r.trace[0])
    }

    @Test
    fun aPressInChupWithNoYesSendsNothing() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), chup = { true })
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertTrue(r.port.sent.isEmpty())
    }

    @Test
    fun turningThePhoneOverSaysV18EachWay() = runTest {
        val r = Rig(this, LocalTime.of(23, 30))
        r.runner.submit(ActionRequest.Chup(true))
        r.done(1)
        r.runner.submit(ActionRequest.Chup(false))
        r.done(2)
        assertEquals(listOf(VoiceLines.v18(true), VoiceLines.v18(false)), r.voice.said)
        assertEquals(DockPhase.IDLE, r.runner.phase.value)
        assertTrue(r.port.sent.isEmpty())
    }

    // ---- A14: TV and fan ------------------------------------------------------------------------------------------

    private val withTvAndFan = Home(ac = lg, tv = LgTv, fan = AtombergFan)

    @Test
    fun tvOffWithAYesSendsTheDiscreteOffAndTheSoundStoppingAcknowledgesIt() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), FakeListener(ListenResult.Heard("tv band karo", ByteArray(0))), home = withTvAndFan, levels = listOf(-40.0, -75.0))
        r.yesAfterReadBackStarts(this, 1_000)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(listOf(LgTv.power(false)), r.port.sent)
        assertTrue(Clip.Phrase("tv_band") in r.voice.said[1], "${r.voice.said}")
        assertTrue(DockUiState.Sending(DeviceGlyph.TV, null) in r.states, "${r.states}")
        assertTrue(DockUiState.Acknowledged(null, DeviceGlyph.TV) in r.states, "${r.states}")
        assertEquals(VoiceLines.v10(soundOn = false), r.voice.said.last())
        assertTrue("\"verify\":\"ACKNOWLEDGED\"" in r.trace[0], r.trace[0])
    }

    @Test
    fun withNoTvPairedTheTvIsLeftOutAndNothingIsSent() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), FakeListener(ListenResult.Heard("tv band karo", ByteArray(0))))
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertTrue(r.port.sent.isEmpty())
        assertEquals(listOf(Clip.Phrase("help_scope")), r.voice.said.last())
        assertTrue(r.windows.isEmpty(), "no TV: the mic never opens for it")
    }

    @Test
    fun aTvThatStaysQuietIsSentNotConfirmed() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), FakeListener(ListenResult.Heard("tv chalao", ByteArray(0))), home = withTvAndFan, levels = listOf(-75.0, -75.0))
        r.yesAfterReadBackStarts(this, 1_000)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(listOf(LgTv.power(true)), r.port.sent)
        assertTrue(DockUiState.SentUnconfirmed(DeviceGlyph.TV, null) in r.states, "${r.states}")
        assertEquals(VoiceLines.tvSent(), r.voice.said.last())
    }

    @Test
    fun aFanSpeedSendsAtombergsCodeAndSaysV09() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), FakeListener(ListenResult.Heard("pankha do pe", ByteArray(0))), home = withTvAndFan)
        r.yesAfterReadBackStarts(this, 1_000)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(listOf(AtombergFan.speed(2)), r.port.sent)
        assertTrue(DockUiState.SentUnconfirmed(DeviceGlyph.FAN, 2) in r.states, "${r.states}")
        assertEquals(VoiceLines.v09(2), r.voice.said.last())
        assertTrue(r.windows.isEmpty(), "a fan is checked by a learned beep only, never by TV sound")
    }

    @Test
    fun fanOnSendsTheLastSpeedAndFanOffThePowerKey() = runTest {
        val r = Rig(
            this, LocalTime.of(15, 0),
            FakeListener(*listOf("pankha char pe", "pankha band karo", "pankha chalao").map { ListenResult.Heard(it, ByteArray(0)) }.toTypedArray()),
            home = withTvAndFan,
        )
        repeat(3) { i ->
            r.yesAfterReadBackStarts(this, 1_000)
            r.runner.submit(ActionRequest.Tap)
            r.done(i + 1)
        }
        assertEquals(listOf(AtombergFan.speed(4), AtombergFan.power(), AtombergFan.speed(4)), r.port.sent)
        assertEquals(VoiceLines.fanOff(), r.voice.said[r.voice.said.size - 4])
    }

    @Test
    fun tvTheekKaroIsReadBackAndRunsTheRescueOnlyAfterTheYes() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), FakeListener(ListenResult.Heard("tv theek karo", ByteArray(0))), home = withTvAndFan, levels = listOf(-75.0, -45.0))
        r.yesAfterReadBackStarts(this, 1_000)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(Clip.Phrase("tv_theek"), r.voice.said[1].first())
        assertEquals(listOf(LgTv.power(true)), r.port.sent)
        assertEquals(VoiceLines.v10(soundOn = true), r.voice.said.last())

        val no = Rig(this, LocalTime.of(15, 0), FakeListener(ListenResult.Heard("tv theek karo", ByteArray(0))), home = withTvAndFan, levels = listOf(-75.0, -45.0))
        no.runner.submit(ActionRequest.Tap)
        no.done(1)
        assertTrue(no.port.sent.isEmpty() && no.windows.isEmpty(), "no yes: nothing sent, no sound check")
    }

    @Test
    fun aRescueThatHearsNothingSaysSo() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), FakeListener(ListenResult.Heard("tv theek karo", ByteArray(0))), home = withTvAndFan, levels = listOf(-75.0, -75.0, -75.0))
        r.yesAfterReadBackStarts(this, 1_000)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(VoiceLines.tvNoSound(), r.voice.said.last())
    }

    @Test
    fun theSleepRoutineSendsTvFanAndAcInOrderThenAnnouncesTheAc() = runTest {
        val r = Rig(this, LocalTime.of(21, 30), home = withTvAndFan, levels = listOf(-40.0, -75.0))
        r.yesAfterReadBackStarts(this, 3_000)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(listOf(LgTv.power(false), AtombergFan.speed(2), comfortFrame), r.port.sent)
        val readBack = r.voice.said[1]
        assertTrue(readBack.indexOf(Clip.Phrase("tv_band")) < readBack.indexOf(Clip.Phrase("pankha")), "$readBack")
        assertEquals(VoiceLines.v08(26, four), r.voice.said.last(), "the AC's line ends a mixed plan")
    }

    private companion object {
        const val ASK_SUBMIT_MS = 52_000L   // the wait for a yes starts 4.3 s after the tap
    }
    private val comfortFrame = lg.encode(AcState.COMFORT)

    @Test
    fun soRahaHoonWithAYesTapSendsTheFrameAndTheBeepGivesAcknowledged() = runTest {
        val r = Rig(this, LocalTime.of(21, 30))
        r.yesAfterReadBackStarts(this, 3_000)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(listOf(comfortFrame), r.port.sent)
        assertTrue(DockUiState.Acknowledged(26) in r.states, "${r.states}")
        assertEquals(VoiceLines.earcon(), r.voice.said.first())
        val readBack = r.voice.said[1]
        assertTrue(Clip.Phrase("haan_ho_to_button") == readBack.last() && Clip.Num(26) in readBack, "$readBack")
        assertTrue(Clip.Phrase("sleep_nahi") in readBack, "LG has no sleep field: the read-back says so")
        assertEquals(VoiceLines.v08(26, four), r.voice.said.last())
        val at4 = LocalDate.of(2026, 12, 19).atTime(4, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(listOf(at4), r.offTimer.scheduled, "the 4 am off-time is set as an alarm")
        assertEquals(1, r.trace.size)
        assertTrue("\"verify\":\"ACKNOWLEDGED\"" in r.trace[0], r.trace[0])
    }

    @Test
    fun theCameraIsPreparedAtTheTapBeforeAnythingIsSent() = runTest {
        val d = FakeDisplay(DisplayRead.Value(26, 0.8f))
        val r = Rig(this, LocalTime.of(21, 30), display = d)
        d.port = r.port
        assertEquals(null, d.preparedBeforeSend, "an idle runner starts no camera")
        r.yesAfterReadBackStarts(this, 3_000)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(true, d.preparedBeforeSend, "prepare() ran before the first frame went out")
        assertTrue(DockUiState.Verified(26) in r.states)
    }

    @Test
    fun theDisplayReadingTheTargetGivesVerified() = runTest {
        val r = Rig(this, LocalTime.of(21, 30), display = FakeDisplay(DisplayRead.Value(26, 0.8f)))
        r.yesAfterReadBackStarts(this, 3_000)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertTrue(DockUiState.Verified(26) in r.states)
        assertEquals(VoiceLines.v07(26, four), r.voice.said.last())
        assertTrue(r.voice.said.flatten().count { it == Clip.Phrase("hai_pakka") } == 1, "only V07 says pakka")
    }

    @Test
    fun noYesWithin6SecondsSendsNothing() = runTest {
        val r = Rig(this, LocalTime.of(21, 30))
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(emptyList(), r.port.sent)
        assertEquals(0, r.beeps.calls)
        assertEquals(VoiceLines.v04(), r.voice.said.last(), "by day: nothing changed")
        assertTrue("\"confirm\":false" in r.trace.single())
    }

    @Test
    fun aYesAfterTheWindowSendsNothing() = runTest {
        val r = Rig(this, LocalTime.of(21, 30))
        launch {
            r.runner.phase.first { it == DockPhase.ASKING }
            delay(6_200)
            r.runner.taps.emit(TapAction.YES)
        }
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(emptyList(), r.port.sent)
    }

    @Test
    fun aYesAfterTheReadBackEndsInsideTheWindowSends() = runTest {
        val r = Rig(this, LocalTime.of(21, 30))
        launch {
            r.runner.phase.first { it == DockPhase.ASKING }
            delay(5_500)
            r.runner.taps.emit(TapAction.YES)
        }
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(listOf(comfortFrame), r.port.sent)
    }

    @Test
    fun anOffTimeSubmittedMidCommandRunsAfterIt() = runTest {
        val r = Rig(this, LocalTime.of(21, 30))
        launch {
            r.runner.phase.first { it == DockPhase.READBACK }
            r.runner.submit(ActionRequest.OffTime)
            delay(1_000)
            r.runner.taps.emit(TapAction.YES)
        }
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        r.done(2)
        assertEquals(listOf(comfortFrame, requireNotNull(lg.discreteOff)), r.port.sent)
        assertEquals(2, r.trace.size, "one trace per request")
    }

    // ---- power-cut recovery (A10 Step 2) ------------------------------------------------------------------------

    private val at24 = AcState.COMFORT.copy(tempC = 24)
    private fun restore(a: RestoreAction) = ActionRequest.Restore(a)

    @Test
    fun aRestoreSubmittedMidCommandRunsAfterIt() = runTest {
        val r = Rig(this, LocalTime.of(21, 30))
        launch {
            r.runner.phase.first { it == DockPhase.READBACK }
            r.runner.submit(restore(RestoreAction.Resend(at24)))
            delay(1_000)
            r.runner.taps.emit(TapAction.YES)
        }
        r.runner.submit(ActionRequest.Tap)
        r.done(2)
        assertEquals(listOf(comfortFrame, lg.encode(at24)), r.port.sent)
        assertEquals(2, r.trace.size, "one trace per request")
        assertTrue("\"path\":\"restore:resend\"" in r.trace[1], r.trace[1])
    }

    @Test
    fun aRestoreAt23PlaysNoClip() = runTest {
        val r = Rig(this, LocalTime.of(23, 0), consented = setOf(FaultType.POWER_RESTORE_FAILED))
        listOf(
            RestoreAction.Announce, RestoreAction.Resend(at24), RestoreAction.Final(OutcomeLevel.FAILED),
            RestoreAction.LogOnly(RestoreAction.LogOnly.Why.RESTARTED_BY_ITSELF),
        ).forEach { r.runner.submit(restore(it)) }
        r.done(4)
        assertEquals(listOf(lg.encode(at24)), r.port.sent)
        assertEquals(emptyList(), r.voice.said)
        assertTrue(DockUiState.Failed(DeviceGlyph.AC) in r.states, "${r.states}")
        assertEquals(listOf(FaultType.POWER_RESTORE_FAILED), r.alerts.snapshot().map { it.type })
    }

    @Test
    fun byDayAnAcknowledgedResendIsConfirmedAndEachStepHasItsLine() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), consented = setOf(FaultType.POWER_RESTORE_FAILED))
        r.runner.submit(restore(RestoreAction.Resend(at24)))
        r.runner.submit(restore(RestoreAction.Final(OutcomeLevel.ACKNOWLEDGED)))
        r.done(2)
        assertEquals(at24, r.runner.confirmedAc())
        assertTrue(DockUiState.Acknowledged(24) in r.states, "${r.states}")
        r.runner.submit(restore(RestoreAction.Announce))
        r.runner.submit(restore(RestoreAction.LogOnly(RestoreAction.LogOnly.Why.RESTARTED_BY_ITSELF)))
        r.runner.submit(restore(RestoreAction.LogOnly(RestoreAction.LogOnly.Why.SHORT_CUT)))
        r.runner.submit(restore(RestoreAction.Resend(at24)))
        r.runner.submit(restore(RestoreAction.Final(OutcomeLevel.FAILED)))
        r.done(7)
        assertEquals(
            listOf(
                VoiceLines.v08(24, null), VoiceLines.restoreAnnounce(24), VoiceLines.v16(),
                VoiceLines.v12(24, VoiceLines.Alert.QUEUED),
            ),
            r.voice.said,
        )
        assertTrue("\"path\":\"restore:short_cut\"" in r.trace[4], r.trace[4])
        assertEquals(listOf(FaultType.POWER_RESTORE_FAILED), r.alerts.snapshot().map { it.type })
    }

    @Test
    fun aFailedRestoreLeavesNoAcSettingOnTheIdleDock() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), consented = setOf(FaultType.POWER_RESTORE_FAILED))
        r.runner.submit(restore(RestoreAction.Resend(at24)))
        r.runner.submit(restore(RestoreAction.Final(OutcomeLevel.ACKNOWLEDGED)))
        r.done(2)
        advanceTimeBy(30_001)
        assertEquals(DockUiState.IdleDay(24), r.runner.ui.value, "a confirmed restore shows its setting")
        r.runner.submit(restore(RestoreAction.Resend(at24)))
        r.runner.submit(restore(RestoreAction.Final(OutcomeLevel.FAILED)))
        r.done(4)
        advanceTimeBy(30_001)
        assertEquals(DockUiState.IdleDay(null), r.runner.ui.value, "no beep after a cut: the AC is not shown as on")
    }

    @Test
    fun theRestoreWindowsMicTimeIsOnTheReceipt() = runTest {
        val r = Rig(this, LocalTime.of(23, 30))
        r.runner.submit(ActionRequest.Restore(RestoreAction.LogOnly(RestoreAction.LogOnly.Why.RESTARTED_BY_ITSELF), micMs = 130_000))
        r.done(1)
        assertEquals(130L, r.runner.receipt.value?.micSeconds)
    }

    @Test
    fun rescheduleOffReArmsTheOffTimeOnlyWhileItIsStillAhead() = runTest {
        val r = Rig(this, LocalTime.of(21, 30))
        r.yesAfterReadBackStarts(this, 3_000)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(1, r.offTimer.scheduled.size)
        r.runner.submit(restore(RestoreAction.RescheduleOff))
        r.done(2)
        assertEquals(2, r.offTimer.scheduled.size)
        assertEquals(r.offTimer.scheduled[0], r.offTimer.scheduled[1])
        advanceTimeBy(8 * 3_600_000L)   // past 4 am, the alarm not yet handled
        r.runner.submit(restore(RestoreAction.RescheduleOff))
        r.done(3)
        assertEquals(2, r.offTimer.scheduled.size, "the off-time has passed: nothing to re-arm")
        r.runner.submit(ActionRequest.OffTime)
        r.runner.submit(restore(RestoreAction.RescheduleOff))
        r.done(5)
        assertEquals(2, r.offTimer.scheduled.size, "the off-time ran: nothing to re-arm")
    }

    @Test
    fun anOffTimeAt23PlaysNoClip() = runTest {
        val r = Rig(this, LocalTime.of(23, 0))
        r.runner.submit(ActionRequest.OffTime)
        r.done(1)
        assertEquals(listOf(requireNotNull(lg.discreteOff)), r.port.sent)
        assertEquals(emptyList(), r.voice.said)
        assertEquals(DockUiState.IdleNight(null, acOff = true), r.states.last())
    }

    @Test
    fun failedTwiceRetriesOnceThenSaysV12AndRaisesTheAlert() = runTest {
        val r = Rig(this, LocalTime.of(21, 30), answers = false)
        r.yesAfterReadBackStarts(this, 3_000)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(listOf(comfortFrame, comfortFrame), r.port.sent, "exactly one retry")
        assertEquals(VoiceLines.v12(26, VoiceLines.Alert.QUEUED), r.voice.said.last())
        assertEquals(listOf(FaultType.AC_NOT_RESPONDING), r.alerts.snapshot().map { it.type })
        assertEquals(DockUiState.Failed(DeviceGlyph.AC), r.states.last { it !is DockUiState.IdleDay })
        assertTrue("\"retries\":1" in r.trace.single(), r.trace.single())
    }

    @Test
    fun theAlertLineSaysToldOnlyWhenTheRelayTookItWithinFiveSeconds() = runTest {
        val sent = mutableListOf<PendingAlert>()
        val r = Rig(this, LocalTime.of(21, 30), answers = false, sendAlert = { sent += it; delay(1_200); true })
        r.yesAfterReadBackStarts(this, 3_000)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(VoiceLines.v12(26, VoiceLines.Alert.DELIVERED), r.voice.said.last())
        assertEquals(listOf(FaultType.AC_NOT_RESPONDING), sent.map { it.type })
    }

    @Test
    fun aRelayThatTakesLongerThanFiveSecondsOrRefusesGivesWillBeTold() = runTest {
        for (send in listOf<suspend (PendingAlert) -> Boolean>({ delay(6_000); true }, { false })) {
            val r = Rig(this, LocalTime.of(21, 30), answers = false, sendAlert = send)
            r.yesAfterReadBackStarts(this, 3_000)
            r.runner.submit(ActionRequest.Tap)
            r.done(1)
            assertEquals(VoiceLines.v12(26, VoiceLines.Alert.QUEUED), r.voice.said.last())
        }
    }

    @Test
    fun atNightTheAlertIsNotSentNowAndTheLineSaysMorning() = runTest {
        val sent = mutableListOf<PendingAlert>()
        val r = Rig(this, LocalTime.of(23, 30), answers = false, sendAlert = { sent += it; true })
        r.yesAfterReadBackStarts(this, 3_000)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertTrue(sent.isEmpty(), "a night alert waits for 06:00")
        assertEquals(VoiceLines.v13(true), r.voice.said.last())
    }

    @Test
    fun failedAtNightSaysV13() = runTest {
        val r = Rig(this, LocalTime.of(23, 30), answers = false)
        r.yesAfterReadBackStarts(this, 3_000)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(VoiceLines.v13(alertsOn = true), r.voice.said.last())
    }

    @Test
    fun silenceAt1959OffersTheAcAt26() = runTest {
        val r = Rig(this, LocalTime.of(19, 58, 58), listener = FakeListener(ListenResult.Silence))
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(VoiceLines.v02d(26), r.voice.said[1])
    }

    @Test
    fun silenceAt2000OffersTheBedtimeRoutine() = runTest {
        val r = Rig(this, LocalTime.of(19, 59, 59), listener = FakeListener(ListenResult.Silence))
        r.yesAfterReadBackStarts(this, 500)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        val q = r.voice.said[1]
        assertEquals(Clip.Phrase("sone_wala_ac_lagaun"), q.first())
        assertEquals(Clip.Phrase("haan_ho_to_button"), q.last())
        assertEquals(listOf(comfortFrame), r.port.sent, "a yes runs the routine")
    }

    @Test
    fun aListenerThatThrowsIsLikeSilenceAndTheNextTapWorks() = runTest {
        val r = Rig(
            this, LocalTime.of(21, 30),
            listener = FakeListener(IllegalStateException("mic busy"), ListenResult.Heard("सो रहा हूँ", ByteArray(0))),
        )
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(emptyList(), r.port.sent)
        r.yesAfterReadBackStarts(this, 1_000)
        r.runner.submit(ActionRequest.Tap)
        r.done(2)
        assertEquals(listOf(comfortFrame), r.port.sent)
        assertEquals(2, r.trace.size)
    }

    @Test
    fun aTapWhileListeningEndsTheSpeech() = runTest {
        val r = Rig(this, LocalTime.of(21, 30))
        launch {
            r.runner.phase.first { it == DockPhase.LISTENING }
            r.runner.taps.emit(TapAction.END_SPEECH)
        }
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(1, r.listen.ended)
    }

    @Test
    fun noMatchGoesToTheModelAndItsPlanIsReadBack() = runTest {
        val planner = object : Planner {
            override suspend fun planAudio(pcm: ByteArray, state: String) = listOf(ToolCall("set_ac", mapOf("temp" to 24)))
            override suspend fun planText(text: String, state: String): List<ToolCall>? = null
        }
        val r = Rig(this, LocalTime.of(15, 0), listener = FakeListener(ListenResult.Heard("कुछ और", ByteArray(0))), planner = planner)
        r.yesAfterReadBackStarts(this, 500)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(listOf(lg.encode(AcState.COMFORT.copy(tempC = 24))), r.port.sent)
        assertTrue("\"path\":\"model\"" in r.trace.single())
    }

    @Test
    fun theModelsNumbersGoIntoTheTrace() = runTest {
        val planner = object : Planner {
            override suspend fun planAudio(pcm: ByteArray, state: String) = listOf(ToolCall("set_ac", mapOf("temp" to 24)))
            override suspend fun planText(text: String, state: String): List<ToolCall>? = null
            override fun lastStats() = PlanStats("gpu+audio", audioMs = 2_000, llmMs = 1_500, outcome = "ok", thermalHeadroom = 0.4f)
        }
        val r = Rig(this, LocalTime.of(15, 0), listener = FakeListener(ListenResult.Heard("कुछ और", ByteArray(64_000))), planner = planner)
        r.yesAfterReadBackStarts(this, 500)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        val line = r.trace.single()
        for (k in listOf("\"backend\":\"gpu+audio\"", "\"audio_ms\":2000", "\"llm_ms\":1500", "\"thermal\":0.4")) assertTrue(k in line, "$k in $line")
    }

    @Test
    fun aTypedCommandGoesThroughTheModelAndTheSameReadBack() = runTest {
        var typed: String? = null
        val planner = object : Planner {
            override suspend fun planAudio(pcm: ByteArray, state: String): List<ToolCall>? = null
            override suspend fun planText(text: String, state: String): List<ToolCall>? {
                typed = text
                return listOf(ToolCall("set_ac", mapOf("temp" to 24)))
            }
            override fun lastStats() = PlanStats("cpu text-only", audioMs = null, llmMs = 1_234, outcome = "ok")
        }
        val listener = FakeListener()
        val r = Rig(this, LocalTime.of(15, 0), listener = listener, planner = planner)
        val seen = mutableListOf<Boolean>()
        val watch = launch { r.runner.typed.collect { seen += it } }
        r.yesAfterReadBackStarts(this, 500)
        r.runner.submit(ActionRequest.Typed("thoda thanda kar do"))
        r.done(1)
        watch.cancel()
        assertEquals("thoda thanda kar do", typed)
        assertEquals(0, listener.listens, "a typed command opens no mic")
        assertEquals(listOf(lg.encode(AcState.COMFORT.copy(tempC = 24))), r.port.sent, "sent only after the yes")
        val line = r.trace.single()
        assertTrue("\"path\":\"typed\"" in line && "\"backend\":\"cpu text-only\"" in line && "\"llm_ms\":1234" in line, line)
        assertTrue(true in seen, "the dock shows it was typed")
        assertFalse(r.runner.typed.value, "and stops once idle")
    }

    @Test
    fun aTypedCommandIsNeverSentWithoutTheYes() = runTest {
        val planner = object : Planner {
            override suspend fun planAudio(pcm: ByteArray, state: String): List<ToolCall>? = null
            override suspend fun planText(text: String, state: String) = listOf(ToolCall("set_ac", mapOf("temp" to 24)))
        }
        val r = Rig(this, LocalTime.of(15, 0), planner = planner)
        r.runner.submit(ActionRequest.Typed("thoda thanda kar do"))
        r.done(1)
        assertTrue(r.port.sent.isEmpty())
        assertTrue("\"confirm\":false" in r.trace.single(), r.trace.single())
    }

    @Test
    fun aTypedCommandWithoutAModelSaysV05AndSendsNothing() = runTest {
        val r = Rig(this, LocalTime.of(15, 0))
        r.runner.submit(ActionRequest.Typed("thoda thanda kar do"))
        r.done(1)
        assertTrue(r.port.sent.isEmpty())
        assertTrue(VoiceLines.v05() in r.voice.said, r.voice.said.toString())
        assertTrue("\"path\":\"typed\"" in r.trace.single(), r.trace.single())
    }

    @Test
    fun noMatchWithoutAModelSaysV05ThenOffers() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), listener = FakeListener(ListenResult.Heard("कुछ और", ByteArray(0))))
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(VoiceLines.v05(), r.voice.said[1])
        assertEquals(VoiceLines.v02d(26), r.voice.said[2])
        assertEquals(emptyList(), r.port.sent)
    }

    @Test
    fun aSendRefusedByTheRateLimitSaysNothingChangedAndRaisesNoAlert() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), listener = FakeListener(*Array(7) { ListenResult.Heard("सो रहा हूँ", ByteArray(0)) }))
        repeat(7) {
            r.yesAfterReadBackStarts(this, 500)
            r.runner.submit(ActionRequest.Tap)
            r.done(it + 1)
        }
        assertEquals(6, r.port.sent.size, "at most 6 commands a minute")
        assertEquals(VoiceLines.v04(), r.voice.said.last())
        assertEquals(emptyList(), r.alerts.snapshot())
        assertTrue("\"verify\":null" in r.trace.last() && "\"rate_limited\":true" in r.trace.last(), r.trace.last())
        assertTrue("\"rate_limited\":false" in r.trace.first(), r.trace.first())
    }

    @Test
    fun theIdleDockTurnsToNightAt2200WithoutATap() = runTest {
        val r = Rig(this, LocalTime.of(21, 59, 30))
        runCurrent()
        assertEquals(DockUiState.IdleDay(null), r.runner.ui.value)
        assertFalse(r.runner.nightNow.value)
        advanceTimeBy(60_001)   // to 22:00:30
        assertEquals(DockUiState.IdleNight(null, acOff = false), r.runner.ui.value)
        assertTrue(r.runner.nightNow.value)
        assertEquals(emptyList(), r.trace, "no request ran")
    }

    @Test
    fun theIdleDockTurnsToDayAt0600WithoutATap() = runTest {
        val r = Rig(this, LocalTime.of(5, 59, 30))
        runCurrent()
        assertEquals(DockUiState.IdleNight(null, acOff = false), r.runner.ui.value)
        assertTrue(r.runner.nightNow.value)
        advanceTimeBy(60_001)   // to 06:00:30
        assertEquals(DockUiState.IdleDay(null), r.runner.ui.value)
        assertFalse(r.runner.nightNow.value)
    }

    @Test
    fun theIdleTickNeverChangesAScreenThatIsNotIdle() = runTest {
        // 22:00 falls at 58 s and the minute tick at 60 s, both while the runner waits for a yes.
        val r = Rig(this, LocalTime.of(21, 59, 2))
        launch {
            delay(ASK_SUBMIT_MS)
            r.runner.submit(ActionRequest.Tap)
        }
        r.runner.phase.first { it == DockPhase.ASKING }
        val askedAt = testScheduler.currentTime
        assertTrue(askedAt in 54_500..57_999, "the wait for a yes must span 22:00 and the tick: asked at $askedAt")
        delay(60_500 - askedAt)
        assertEquals(DockPhase.ASKING, r.runner.phase.value)
        assertTrue(r.runner.ui.value is DockUiState.WaitingYes, "${r.runner.ui.value}")
        r.done(1)
        val after = r.states.dropWhile { it !is DockUiState.WaitingYes }
        assertTrue(after.first() is DockUiState.WaitingYes, "$after")
        assertEquals(listOf(DockUiState.IdleNight(null, acOff = false)), after.drop(1), "the screen stays until the action ends")
        assertEquals(emptyList(), r.port.sent)
    }

    @Test
    fun theVirtualAcRunsTheHeroPathTenTimesOutOfTen() = runTest {
        val clockNs = { testScheduler.currentTime * 1_000_000L }
        val ac = VirtualAc(lg, backgroundScope, clock = clockNs)
        val port = app.pakka.demo.DemoIrPort(ac, clock = clockNs, pause = {})
        val base = LocalDate.of(2026, 12, 18).atTime(14, 0).atZone(zone).toInstant().toEpochMilli()
        val voice = FakeVoice { 0 }
        val trace = mutableListOf<String>()
        val listener = FakeListener(*Array(10) { ListenResult.Heard("सो रहा हूँ", ByteArray(0)) })
        val runner = ActionRunner(
            scope = backgroundScope, ir = port, voice = voice, listener = listener, grammar = IntentGrammar(Phrases.DEFAULT),
            planner = null, beeps = port, display = null,
            alerts = AlertQueue({ Consent.TALKING_REMOTE_ONLY }, NightPolicy(), zone, { "k" }), trace = { trace += it },
            night = NightPolicy(), clock = { base + testScheduler.currentTime }, zone = zone,
            home = { Home(ac = lg) }, templates = { VirtualAc.TEMPLATES }, offTimer = FakeOffTimer(), simulated = true,
            io = StandardTestDispatcher(testScheduler),
        )
        repeat(10) {
            launch { runner.phase.first { it == DockPhase.READBACK }; delay(1_000); runner.taps.emit(TapAction.YES) }
            runner.submit(ActionRequest.Tap)
            while (trace.size < it + 1) delay(50)
            delay(5_000)   // a person's pace: 10 commands stay under 6 a minute (FR-SAFE-4)
        }
        assertEquals(10, trace.size)
        assertEquals(10, trace.count { "\"verify\":\"ACKNOWLEDGED\"" in it && "\"simulated\":true" in it }, trace.joinToString("\n"))
        assertEquals(AcState.COMFORT, ac.state.value)
    }

    // ---- pairing (A13) -------------------------------------------------------------------------------------------

    private class MemoryStore(var p: PairedAc? = null) : PairedAcStore {
        override fun load() = p
        override fun save(p: PairedAc) { this.p = p }
        override fun clear() { p = null }
    }

    private class PairRig(val runner: ActionRunner, val ac: VirtualAc, val store: MemoryStore, val trace: MutableList<String>, val port: DemoIrPort)

    private fun TestScope.pairRig(hidden: VirtualAc.Hidden, store: MemoryStore = MemoryStore(), seed: Int = 1): PairRig {
        val clockNs = { testScheduler.currentTime * 1_000_000L }
        val ac = VirtualAc(lg, backgroundScope, clock = clockNs, rng = kotlin.random.Random(seed))
        ac.hide(hidden)
        val port = DemoIrPort(ac, clock = clockNs, pause = {})
        val base = LocalDate.of(2026, 12, 18).atTime(14, 0).atZone(zone).toInstant().toEpochMilli()
        val trace = mutableListOf<String>()
        val io = StandardTestDispatcher(testScheduler)
        val runner = ActionRunner(
            scope = backgroundScope, ir = port, voice = FakeVoice { 0 }, listener = FakeListener(ListenResult.Heard("सो रहा हूँ", ByteArray(0))),
            grammar = IntentGrammar(Phrases.DEFAULT), planner = null, beeps = port, display = null,
            alerts = AlertQueue({ Consent.TALKING_REMOTE_ONLY }, NightPolicy(), zone, { "k" }), trace = { trace += it },
            night = NightPolicy(), clock = { base + testScheduler.currentTime }, zone = zone,
            home = { store.p?.let { Home(Encoders.byId(it.id), acCopies = it.copies, forced = it.forced) } ?: Home(null) },
            templates = { VirtualAc.TEMPLATES }, offTimer = FakeOffTimer(), simulated = true, io = io,
            pairing = PairingDriver(ir = port, beeps = port, io = io, now = clockNs), paired = store, nowNs = clockNs,
        )
        return PairRig(runner, ac, store, trace, port)
    }

    @Test
    fun aPairingRequestPairsTheHiddenFamilyAndSavesIt() = runTest {
        val r = pairRig(VirtualAc.Hidden.Random)
        r.runner.submit(ActionRequest.Pairing(brandHint = null))
        while (r.trace.isEmpty()) delay(100)
        val saved = assertNotNull(r.store.p)
        assertEquals(r.ac.answering!!.id, saved.id)
        assertFalse(saved.forced)
        assertEquals(VirtualAc.TEMPLATES, saved.templates)
        assertEquals(1, saved.copies)
        val line = r.trace.single()
        assertTrue("\"path\":\"pairing\"" in line && "\"pairing\":\"paired ${saved.id} " in line && "\"forced_family\":false" in line, line)
        assertEquals(DockPhase.IDLE, r.runner.phase.value)
    }

    @Test
    fun anUnsupportedAcSavesNothing() = runTest {
        val r = pairRig(VirtualAc.Hidden.None)
        r.runner.submit(ActionRequest.Pairing(brandHint = null))
        while (r.trace.isEmpty()) delay(100)
        assertNull(r.store.p)
        assertTrue("\"pairing\":\"unsupported " in r.trace.single(), r.trace.single())
    }

    @Test
    fun aForcedFamilyIsSavedAsForcedAndEveryTraceLineSaysSo() = runTest {
        val r = pairRig(VirtualAc.Hidden.Protocol("GREE"))
        r.runner.submit(ActionRequest.ForceFamily("GREE"))
        while (r.trace.isEmpty()) delay(100)
        assertEquals(PairedAc("GREE", forced = true, templates = emptyMap()), r.store.p)
        assertTrue("\"path\":\"forced_family\"" in r.trace[0] && "\"forced_family\":true" in r.trace[0], r.trace[0])
        launch { r.runner.phase.first { it == DockPhase.READBACK }; delay(1_000); r.runner.taps.emit(TapAction.YES) }
        r.runner.submit(ActionRequest.Tap)
        while (r.trace.size < 2) delay(100)
        assertTrue("\"verify\":\"ACKNOWLEDGED\"" in r.trace[1] && "\"forced_family\":true" in r.trace[1], r.trace[1])
        r.runner.submit(ActionRequest.ForceFamily(null))
        while (r.trace.size < 3) delay(100)
        assertNull(r.store.p)
    }

    @Test
    fun twoCopiesSendEachFrameTwiceAtLeastHundredMsApart() = runTest {
        val r = pairRig(VirtualAc.Hidden.Protocol("LG"), MemoryStore(PairedAc("LG", forced = false, templates = VirtualAc.TEMPLATES, copies = 2)))
        launch { r.runner.phase.first { it == DockPhase.READBACK }; delay(1_000); r.runner.taps.emit(TapAction.YES) }
        r.runner.submit(ActionRequest.Tap)
        while (r.trace.isEmpty()) delay(100)
        val starts = Regex("\"tx_start_ms\":\\[(\\d+),(\\d+)]").find(r.trace.single())!!.groupValues
        val ends = Regex("\"tx_end_ms\":\\[(\\d+),(\\d+)]").find(r.trace.single())!!.groupValues
        assertTrue(starts[2].toLong() - ends[1].toLong() >= 100, r.trace.single())
        assertTrue("\"verify\":\"ACKNOWLEDGED\"" in r.trace.single(), r.trace.single())
    }

    @Test
    fun theReceiptCountsTheCameraFramesAndTheCameraStopsWithTheAction() = runTest {
        val d = FakeDisplay(DisplayRead.Value(26, 0.8f)).apply { use = FrameUse(30, saved = 2) }
        val r = Rig(this, LocalTime.of(21, 30), display = d)
        r.yesAfterReadBackStarts(this, 3_000)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertTrue(DockUiState.Verified(26) in r.states)
        val receipt = assertNotNull(r.runner.receipt.value)
        assertEquals(28, receipt.frames)
        assertTrue("28 frames deleted, 2 saved" in receipt.label, receipt.label)
        assertTrue(d.finishes >= 1)
    }

    @Test
    fun theCameraStopsEvenWhenNothingIsSent() = runTest {
        val d = FakeDisplay(DisplayRead.Value(26, 0.8f))
        val r = Rig(this, LocalTime.of(21, 30), display = d)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(emptyList(), r.port.sent)
        assertEquals(1, d.finishes)
    }
}
