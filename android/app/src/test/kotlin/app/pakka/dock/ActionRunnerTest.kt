package app.pakka.dock

import app.pakka.core.alerts.AlertQueue
import app.pakka.core.alerts.Consent
import app.pakka.core.alerts.FaultType
import app.pakka.core.alerts.PendingAlert
import app.pakka.core.audio.BeepEvent
import app.pakka.core.audio.BeepKind
import app.pakka.core.audio.dsp.BeepTemplate
import app.pakka.core.audio.dsp.Synth
import app.pakka.core.audio.dsp.ToneOnsetDetector
import app.pakka.core.input.DockPhase
import app.pakka.core.input.Pick
import app.pakka.core.input.TapAction
import app.pakka.core.input.TapMeaning
import app.pakka.core.ir.Encoders
import app.pakka.core.ir.FakeIrPort
import app.pakka.core.ir.fan.AtombergFan
import app.pakka.core.ir.tv.LgTv
import app.pakka.core.ir.tv.TataPlayBox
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
import kotlin.test.assertNotEquals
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

    /**
     * Hears what it is given, one result per listen; a Throwable is thrown (the mic could not start). [words] are the
     * recogniser's words so far (D3), passed on 300 ms apart while it listens.
     */
    private class FakeListener(vararg results: Any, val words: List<String> = emptyList()) : Listener {
        private val queue = ArrayDeque(results.toList())
        var ended = 0
        var listens = 0
        override suspend fun listen(windowMs: Long, onWords: (String) -> Unit): ListenResult {
            listens++
            var left = 1_500L
            for (w in words) {
                delay(300)
                left -= 300
                onWords(w)
            }
            delay(left)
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
        var onPrepare: () -> Unit = {}
        override fun prepare() {
            if (preparedBeforeSend == null) preparedBeforeSend = port?.sent?.isEmpty() ?: true
            onPrepare()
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
        /** The devices set up; a test may change it, as pairing or device setup does. */
        var home: Home = Home(ac = lg),
        levels: List<Double?> = emptyList(),
        chup: () -> Boolean = { false },
        /** D11: the bedtime tile switched on in Settings; a test may change it. */
        var bedtimeTile: Boolean = false,
        /** The AC's learned beeps; none means no beep can confirm a send (SENT at best). */
        templates: Map<BeepKind, BeepTemplate> = VirtualAc.TEMPLATES,
        /** When the AC's beep starts, after the transmit call returns. */
        beepAfterSendMs: Int = 300,
    ) {
        /** TV sound levels (dBFS) for each mic window, in order; null once they run out (no mic). */
        val levels = ArrayDeque(levels)
        val windows = mutableListOf<Long>()
        val base = LocalDate.of(2026, 12, 18).atTime(at).atZone(zone).toInstant().toEpochMilli()

        /** A step in the wall clock, as network time can make; the monotonic clock never steps. */
        var skewMs = 0L
        val clock = { base + scope.testScheduler.currentTime + skewMs }
        val port = FakeIrPort()

        /** The AC's beep for the last frame: off gives the long beep, the first frame (AC was off) beep-beep, then beep. */
        val beeps = SynthBeeps(answers, delayMs = 50 + beepAfterSendMs, kind = {   // the window opens 50 ms (ActionRunner.EARLY_MS) before the call returns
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
            home = { this.home }, templates = { templates }, offTimer = offTimer,
            io = StandardTestDispatcher(scope.testScheduler), sendAlert = sendAlert,
            elapsedMs = { scope.testScheduler.currentTime },
            soundLevel = { ms -> windows += ms; delay(ms); this.levels.removeFirstOrNull() },
            chup = chup,
            bedtimeTile = { this.bedtimeTile },
        )
        val listen = listener

        init {
            scope.backgroundScope.launch(UnconfinedTestDispatcher(scope.testScheduler)) {
                runner.ui.collect { states += it }
            }
        }

        /** A yes tap [ms] after the read-back has ended and the dock asks (D2: a press during the read-back is no yes). */
        fun yesAfterAsking(scope: CoroutineScope, ms: Long = 500L) = scope.launch {
            runner.phase.first { it == DockPhase.ASKING }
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
        r.yesAfterAsking(this)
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
        r.yesAfterAsking(this)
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
        r.yesAfterAsking(this)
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
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(listOf(LgTv.power(true)), r.port.sent)
        assertTrue(DockUiState.SentUnconfirmed(DeviceGlyph.TV, null) in r.states, "${r.states}")
        assertEquals(VoiceLines.tvSent(), r.voice.said.last())
    }

    @Test
    fun aFanSpeedSendsAtombergsCodeAndSaysV09() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), FakeListener(ListenResult.Heard("pankha do pe", ByteArray(0))), home = withTvAndFan)
        r.yesAfterAsking(this)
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
            r.yesAfterAsking(this)
            r.runner.submit(ActionRequest.Tap)
            r.done(i + 1)
        }
        assertEquals(listOf(AtombergFan.speed(4), AtombergFan.power(), AtombergFan.speed(4)), r.port.sent)
        assertEquals(VoiceLines.fanOff(), r.voice.said[r.voice.said.size - 4])
    }

    @Test
    fun tvTheekKaroIsReadBackAndRunsTheRescueOnlyAfterTheYes() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), FakeListener(ListenResult.Heard("tv theek karo", ByteArray(0))), home = withTvAndFan, levels = listOf(-75.0, -45.0))
        r.yesAfterAsking(this)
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
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(VoiceLines.tvNoSound(), r.voice.said.last())
    }

    @Test
    fun theSleepRoutineSendsTvFanAndAcInOrderThenAnnouncesTheAc() = runTest {
        val r = Rig(this, LocalTime.of(21, 30), home = withTvAndFan, levels = listOf(-40.0, -75.0))
        r.yesAfterAsking(this)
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
        r.yesAfterAsking(this)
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
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(true, d.preparedBeforeSend, "prepare() ran before the first frame went out")
        assertTrue(DockUiState.Verified(26) in r.states)
    }

    /** The camera stops 15 s after its last prepare(); a yes late in the 10 s window must still find it running. */
    @Test
    fun theCameraIsKeptReadyWhenTheDockStartsAsking() = runTest {
        val d = FakeDisplay(DisplayRead.Value(26, 0.8f))
        val r = Rig(this, LocalTime.of(21, 30), display = d)
        d.port = r.port
        val phases = mutableListOf<DockPhase>()
        d.onPrepare = { phases += r.runner.phase.value }
        r.yesAfterAsking(this, ms = 9_500)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertTrue(DockPhase.ASKING in phases, "prepared again when asking: $phases")
        assertTrue(DockUiState.Verified(26) in r.states)
    }

    @Test
    fun theDisplayReadingTheTargetGivesVerified() = runTest {
        val r = Rig(this, LocalTime.of(21, 30), display = FakeDisplay(DisplayRead.Value(26, 0.8f)))
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertTrue(DockUiState.Verified(26) in r.states)
        assertEquals(VoiceLines.v07(26, four), r.voice.said.last())
        assertTrue(r.voice.said.flatten().count { it == Clip.Phrase("hai_pakka") } == 1, "only V07 says pakka")
    }

    @Test
    fun noYesWithin10SecondsSendsNothing() = runTest {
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
            delay(10_200)
            r.runner.taps.emit(TapAction.YES)
        }
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(emptyList(), r.port.sent)
    }

    /**
     * Once the window has closed the dock no longer asks, so a press while "nahi kiya" plays is not read as a yes
     * (the phone log showed one logged as YES and then dropped, 19 Dec).
     */
    @Test
    fun aPressAfterTheWindowWhileNothingChangedIsSaidIsNotAYes() = runTest {
        val r = Rig(this, LocalTime.of(21, 30))
        var phaseThen: DockPhase? = null
        launch {
            r.runner.phase.first { it == DockPhase.ASKING }
            delay(10_100)
            phaseThen = r.runner.phase.value
        }
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(VoiceLines.v04(), r.voice.said.last())
        assertNotEquals(DockPhase.ASKING, phaseThen, "still asking after the window closed")
        assertTrue(r.states.any { it is DockUiState.ReadBack } && r.states.last { it is DockUiState.ReadBack || it is DockUiState.WaitingYes } is DockUiState.ReadBack,
            "the yes pill leaves when the window closes: ${r.states}")
        assertEquals(TapAction.IGNORE, TapMeaning.of(phaseThen!!))
    }

    @Test
    fun aYesAfterTheReadBackEndsInsideTheWindowSends() = runTest {
        val r = Rig(this, LocalTime.of(21, 30))
        launch {
            r.runner.phase.first { it == DockPhase.ASKING }
            delay(9_500)
            r.runner.taps.emit(TapAction.YES)
        }
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(listOf(comfortFrame), r.port.sent)
    }

    /** D2: a press while Pakka is still reading back is not a yes, so nothing is sent. */
    @Test
    fun aTapDuringTheReadBackIsNotAYes() = runTest {
        val r = Rig(this, LocalTime.of(21, 30))
        launch {
            r.runner.phase.first { it == DockPhase.READBACK }
            delay(100)
            r.runner.taps.emit(TapAction.YES)
        }
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(emptyList(), r.port.sent)
        assertTrue("\"confirm\":false" in r.trace.single(), r.trace.single())
        assertEquals(VoiceLines.v04(), r.voice.said.last())
    }

    @Test
    fun aTapDuringTheReadBackDoesNotBlockALaterYes() = runTest {
        val r = Rig(this, LocalTime.of(21, 30))
        launch {
            r.runner.phase.first { it == DockPhase.READBACK }
            delay(100)
            r.runner.taps.emit(TapAction.YES)
        }
        r.yesAfterAsking(this)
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
            r.runner.phase.first { it == DockPhase.ASKING }
            delay(500)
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
            r.runner.phase.first { it == DockPhase.ASKING }
            delay(500)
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
            RestoreAction.Announce(r.clock() + 30_000), RestoreAction.Resend(at24), RestoreAction.Final(OutcomeLevel.FAILED),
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
        r.runner.submit(restore(RestoreAction.Announce(r.clock() + 30_000)))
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

    // ---- D10: the power-back state, with a press to stop ----------------------------------------------------------

    /** The AC confirmed 24 before the cut, so the restore has something to resend. */
    private suspend fun confirmed24(r: Rig) {
        r.runner.submit(restore(RestoreAction.Resend(at24)))
        r.runner.submit(restore(RestoreAction.Final(OutcomeLevel.ACKNOWLEDGED)))
        r.done(2)
    }

    @Test
    fun theAnnounceShowsPowerBackUntilTheResend() = runTest {
        val r = Rig(this, LocalTime.of(15, 0))
        confirmed24(r)
        val resendAt = r.clock() + 30_000
        r.runner.submit(restore(RestoreAction.Announce(resendAt)))
        r.done(3)
        val shown = r.states.filterIsInstance<DockUiState.PowerBack>().single()
        assertEquals(24, shown.setpoint)
        assertEquals(resendAt, shown.resendAtMs)
        assertTrue(shown.shownAtMs <= r.clock() && shown.shownAtMs < resendAt, "$shown")
        assertEquals(DockPhase.RESTORE, r.runner.phase.value)
        assertEquals(VoiceLines.restoreAnnounce(24), r.voice.said.last())
        advanceTimeBy(resendAt - r.clock())
        r.runner.submit(restore(RestoreAction.Resend(at24)))
        r.done(4)
        assertTrue(DockUiState.Sending(DeviceGlyph.AC, 24) in r.states.dropWhile { it !is DockUiState.PowerBack }, "${r.states}")
        assertEquals(DockPhase.IDLE, r.runner.phase.value)
        assertEquals(DockUiState.IdleDay(null), r.runner.ui.value, "a resend: the AC is not shown as on until it confirms")
    }

    @Test
    fun aPressThatStopsTheRestoreSaysNothingChangedAndClearsTheAcChip() = runTest {
        val r = Rig(this, LocalTime.of(15, 0))
        confirmed24(r)
        val sent = r.port.sent.size
        r.runner.submit(restore(RestoreAction.Announce(r.clock() + 30_000)))
        r.done(3)
        r.runner.submit(restore(RestoreAction.LogOnly(RestoreAction.LogOnly.Why.CANCELLED)))
        r.done(4)
        assertEquals(VoiceLines.v04(), r.voice.said.last())
        assertEquals(DockUiState.IdleDay(null), r.runner.ui.value)
        assertEquals(DockPhase.IDLE, r.runner.phase.value)
        assertEquals(sent, r.port.sent.size, "nothing more was sent")
    }

    @Test
    fun powerBackEndsByItselfIfNoResendComes() = runTest {
        val r = Rig(this, LocalTime.of(15, 0))
        confirmed24(r)
        r.runner.submit(restore(RestoreAction.Announce(r.clock() + 30_000)))
        r.done(3)
        assertEquals(DockPhase.RESTORE, r.runner.phase.value)
        advanceTimeBy(35_001)
        assertEquals(DockUiState.IdleDay(24), r.runner.ui.value)
        assertEquals(DockPhase.IDLE, r.runner.phase.value)
    }

    @Test
    fun theAcRestartingByItselfEndsPowerBack() = runTest {
        val r = Rig(this, LocalTime.of(15, 0))
        confirmed24(r)
        r.runner.submit(restore(RestoreAction.Announce(r.clock() + 30_000)))
        r.runner.submit(restore(RestoreAction.LogOnly(RestoreAction.LogOnly.Why.RESTARTED_BY_ITSELF)))
        r.done(4)
        assertEquals(VoiceLines.v16(), r.voice.said.last())
        assertEquals(DockPhase.IDLE, r.runner.phase.value)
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
        r.yesAfterAsking(this)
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
        r.yesAfterAsking(this)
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
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(VoiceLines.v12(26, VoiceLines.Alert.DELIVERED), r.voice.said.last())
        assertEquals(listOf(FaultType.AC_NOT_RESPONDING), sent.map { it.type })
    }

    @Test
    fun aRelayThatTakesLongerThanFiveSecondsOrRefusesGivesWillBeTold() = runTest {
        for (send in listOf<suspend (PendingAlert) -> Boolean>({ delay(6_000); true }, { false })) {
            val r = Rig(this, LocalTime.of(21, 30), answers = false, sendAlert = send)
            r.yesAfterAsking(this)
            r.runner.submit(ActionRequest.Tap)
            r.done(1)
            assertEquals(VoiceLines.v12(26, VoiceLines.Alert.QUEUED), r.voice.said.last())
        }
    }

    @Test
    fun atNightTheAlertIsNotSentNowAndTheLineSaysMorning() = runTest {
        val sent = mutableListOf<PendingAlert>()
        val r = Rig(this, LocalTime.of(23, 30), answers = false, sendAlert = { sent += it; true })
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertTrue(sent.isEmpty(), "a night alert waits for 06:00")
        assertEquals(VoiceLines.v13(true), r.voice.said.last())
    }

    @Test
    fun failedAtNightSaysV13() = runTest {
        val r = Rig(this, LocalTime.of(23, 30), answers = false)
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(VoiceLines.v13(alertsOn = true), r.voice.said.last())
    }

    // ---- D6: 'Phir se' on the Failed screen ---------------------------------------------------------------------

    @Test
    fun phirSeReadsTheFailedAcStepBackAndSendsOnlyAfterTheYes() = runTest {
        val r = Rig(this, LocalTime.of(21, 30), answers = false)
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(listOf(comfortFrame, comfortFrame), r.port.sent)
        assertEquals(DockUiState.Failed(DeviceGlyph.AC), r.runner.ui.value)
        val said = r.voice.said.size
        val shown = r.states.size
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Retry)
        r.done(2)
        val readBack = r.voice.said[said]
        assertTrue(Clip.Num(26) in readBack, "$readBack")
        assertEquals(Clip.Phrase("haan_ho_to_button"), readBack.last())
        assertEquals(List(4) { comfortFrame }, r.port.sent, "the failed AC step again, with its one retry")
        assertTrue("\"path\":\"retry\"" in r.trace[1], r.trace[1])
        assertTrue("\"confirm\":true" in r.trace[1], r.trace[1])
        assertTrue(DockUiState.Failed(DeviceGlyph.AC) in r.states.drop(shown), "${r.states}")
    }

    @Test
    fun acChangedAfterAFailureSendsNothingAndShowsTheParentsWordNotABeep() = runTest {
        val r = Rig(this, LocalTime.of(21, 30), answers = false)
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(DockUiState.Failed(DeviceGlyph.AC), r.runner.ui.value)
        r.runner.submit(ActionRequest.Seen)
        r.done(2)
        assertEquals(2, r.port.sent.size, "nothing more is sent")
        assertEquals(DockUiState.SentUnconfirmed(DeviceGlyph.AC, 26, seen = true), r.runner.ui.value)
        assertEquals(VoiceLines.seen(), r.voice.said.last())
        assertTrue("\"path\":\"seen\"" in r.trace[1], r.trace[1])
        assertTrue("\"verify\":null" in r.trace[1], r.trace[1])
    }

    /** The LG (20 Dec, raw audio): its beep starts 0-50 ms after the transmit call returns. */
    @Test
    fun aBeepThatStartsRightAfterTheSendCounts() = runTest {
        for (ms in listOf(2, 15, 45)) {
            val r = Rig(this, LocalTime.of(21, 30), beepAfterSendMs = ms)
            r.yesAfterAsking(this)
            r.runner.submit(ActionRequest.Tap)
            r.done(1)
            assertTrue("\"verify\":\"ACKNOWLEDGED\"" in r.trace[0], "$ms ms: ${r.trace[0]}")
            assertEquals(1, r.port.sent.size, "$ms ms: no retry")
        }
    }

    @Test
    fun aSecondAcChangedTapLeavesTheParentsWordOnScreen() = runTest {
        val r = Rig(this, LocalTime.of(21, 30), answers = false)
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        r.runner.submit(ActionRequest.Seen)
        r.done(2)
        r.runner.submit(ActionRequest.Seen)
        r.done(3)
        assertEquals(DockUiState.SentUnconfirmed(DeviceGlyph.AC, 26, seen = true), r.runner.ui.value)
        assertEquals(1, r.voice.said.count { it == VoiceLines.seen() })
    }

    @Test
    fun acChangedWithTheFailureGoneDoesNothing() = runTest {
        val r = Rig(this, LocalTime.of(21, 30))
        r.runner.submit(ActionRequest.Seen)
        r.done(1)
        assertTrue(r.port.sent.isEmpty())
        assertTrue(r.voice.said.isEmpty(), "${r.voice.said}")
    }

    @Test
    fun phirSeWithNoYesSendsNothingMore() = runTest {
        val r = Rig(this, LocalTime.of(21, 30), answers = false)
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        r.runner.submit(ActionRequest.Retry)
        r.done(2)
        assertEquals(2, r.port.sent.size)
        assertEquals(VoiceLines.v04(), r.voice.said.last())
        assertTrue("\"confirm\":false" in r.trace[1], r.trace[1])
    }

    @Test
    fun phirSeWhenNothingFailedListens() = runTest {
        val r = Rig(this, LocalTime.of(21, 30))
        r.runner.submit(ActionRequest.Retry)
        r.done(1)
        assertEquals(1, r.listen.listens)
        assertTrue("\"path\":\"grammar\"" in r.trace[0], r.trace[0])
        assertTrue(r.port.sent.isEmpty())
    }

    @Test
    fun phirSeAfterTheResultHoldListensInstead() = runTest {
        val r = Rig(this, LocalTime.of(21, 30), answers = false)
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        advanceTimeBy(31_000)
        assertEquals(DockPhase.IDLE, r.runner.phase.value)
        val said = r.voice.said.size
        r.runner.submit(ActionRequest.Retry)
        r.done(2)
        assertEquals(2, r.listen.listens)
        assertFalse("\"path\":\"retry\"" in r.trace[1], r.trace[1])
        // A retry reads the old plan back at once; this one listened first (the earcon), then made the evening offer.
        assertEquals(VoiceLines.earcon(), r.voice.said[said], "${r.voice.said}")
        assertEquals(2, r.port.sent.size)
    }

    @Test
    fun phirSeAfterAFailedOffTimeReadsBackAcBand() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), answers = false)
        r.runner.submit(ActionRequest.OffTime)
        r.done(1)
        assertEquals(DockUiState.Failed(DeviceGlyph.AC_OFF), r.runner.ui.value)
        val said = r.voice.said.size
        r.runner.submit(ActionRequest.Retry)
        r.done(2)
        assertEquals(listOf(Clip.Phrase("ac_band"), Clip.Phrase("haan_ho_to_button")), r.voice.said[said])
        assertEquals(0, r.listen.listens, "no mic for 'Phir se'")
        assertEquals(2, r.port.sent.size, "nothing more without the yes")
    }

    // ---- D5: the second miss in a row shows the devices as pictures ---------------------------------------------

    private fun heardOther() = ListenResult.Heard("कुछ और", ByteArray(0))

    @Test
    fun theSecondMissInARowShowsThePairedDevicesAsPictures() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), listener = FakeListener(heardOther(), heardOther()), home = withTvAndFan)
        r.runner.submit(ActionRequest.Tap)
        r.runner.submit(ActionRequest.Tap)
        r.done(2)
        val earcon = VoiceLines.earcon()
        assertEquals(
            listOf(earcon, VoiceLines.v05(), VoiceLines.v02d(26), VoiceLines.v04(), earcon, VoiceLines.v05() + VoiceLines.pick(), VoiceLines.v04()),
            r.voice.said,
            "the first miss is as before; the second shows the pictures, then V04 when none is picked",
        )
        assertTrue(DockUiState.Picking(listOf(Pick.AC, Pick.FAN, Pick.TV)) in r.states, "${r.states}")
        assertTrue(r.port.sent.isEmpty())
        assertTrue("\"path\":\"pick\"" in r.trace[1], r.trace[1])
        assertEquals(DockPhase.IDLE, r.runner.phase.value)
    }

    /** Two misses, then the pictures are up: [then] runs as they appear. */
    private fun TestScope.whenPicturesShow(r: Rig, then: suspend CoroutineScope.() -> Unit) = launch {
        r.runner.phase.first { it == DockPhase.PICKING }
        then()
    }

    @Test
    fun aPictureIsReadBackAndSentOnlyAfterTheYes() = runTest {
        for (yes in listOf(true, false)) {
            val r = Rig(this, LocalTime.of(15, 0), listener = FakeListener(heardOther(), heardOther()), home = withTvAndFan)
            whenPicturesShow(r) {
                r.runner.pick(Pick.FAN)
                if (yes) r.yesAfterAsking(this)
            }
            r.runner.submit(ActionRequest.Tap)
            r.runner.submit(ActionRequest.Tap)
            r.done(2)
            assertTrue(listOf(Clip.Phrase("pankha_chalu"), Clip.Phrase("haan_ho_to_button")) in r.voice.said, "${r.voice.said}")
            assertTrue("\"path\":\"pick_fan\"" in r.trace[1], r.trace[1])
            if (yes) assertEquals(listOf(AtombergFan.speed(3)), r.port.sent) else assertTrue(r.port.sent.isEmpty(), "no yes, nothing sent")
        }
    }

    @Test
    fun aPressWhileThePicturesAreUpListensAgain() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), listener = FakeListener(heardOther(), heardOther()), home = withTvAndFan)
        whenPicturesShow(r) { r.runner.submit(ActionRequest.Tap) }
        r.runner.submit(ActionRequest.Tap)
        r.runner.submit(ActionRequest.Tap)
        r.done(3)
        assertEquals(3, r.listen.listens)
        val shown = r.voice.said.indexOf(VoiceLines.v05() + VoiceLines.pick())
        assertEquals(VoiceLines.earcon(), r.voice.said[shown + 1], "no V04: the press closed the pictures and listens again")
        assertTrue(r.port.sent.isEmpty())
    }

    @Test
    fun withOnlyTheAcTheSecondMissGoesStraightToTheAcQuestion() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), listener = FakeListener(heardOther(), heardOther()))
        r.runner.submit(ActionRequest.Tap)
        r.runner.submit(ActionRequest.Tap)
        r.done(2)
        assertTrue(r.states.none { it is DockUiState.Picking }, "${r.states}")
        val second = r.voice.said.drop(4)
        assertEquals(listOf(VoiceLines.earcon(), VoiceLines.v05(), VoiceLines.v02d(26), VoiceLines.v04()), second)
        assertTrue(r.port.sent.isEmpty())
    }

    @Test
    fun anUnderstoodCommandBetweenMissesStartsTheCountAgain() = runTest {
        val r = Rig(
            this, LocalTime.of(15, 0),
            listener = FakeListener(heardOther(), ListenResult.Heard("सो रहा हूँ", ByteArray(0)), heardOther()),
            home = withTvAndFan,
        )
        repeat(3) { r.runner.submit(ActionRequest.Tap) }
        r.done(3)
        assertTrue(r.states.none { it is DockUiState.Picking }, "${r.states}")
        assertEquals(listOf(VoiceLines.v05(), VoiceLines.v02d(26), VoiceLines.v04()), r.voice.said.takeLast(3))
        assertTrue(r.port.sent.isEmpty())
    }

    @Test
    fun aModelClarifyCountsAsAMiss() = runTest {
        val planner = object : Planner {
            override suspend fun planAudio(pcm: ByteArray, state: String) = listOf(ToolCall("ask_clarify", mapOf("reason" to "DEVICE")))
            override suspend fun planText(text: String, state: String): List<ToolCall>? = null
        }
        val r = Rig(this, LocalTime.of(15, 0), listener = FakeListener(heardOther(), heardOther()), planner = planner, home = withTvAndFan)
        r.runner.submit(ActionRequest.Tap)
        r.runner.submit(ActionRequest.Tap)
        r.done(2)
        assertTrue(listOf(Clip.Phrase("kaunsa")) in r.voice.said, "the first: V28, as before: ${r.voice.said}")
        assertTrue(DockUiState.Picking(listOf(Pick.AC, Pick.FAN, Pick.TV)) in r.states, "the second: the pictures")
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
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        val q = r.voice.said[1]
        // S7-3: the plan has the 4 am off-time too, so the parent hears the plan's own read-back, not V02 alone.
        assertEquals(Clip.Phrase("ac"), q.first(), "$q")
        assertTrue(four in q, "the off-time is read back: $q")
        assertFalse(Clip.Phrase("sone_wala_ac_lagaun") in q)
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
        r.yesAfterAsking(this)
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
        r.yesAfterAsking(this)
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
        r.yesAfterAsking(this)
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
        r.yesAfterAsking(this)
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
            r.yesAfterAsking(this)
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
        assertTrue(after[1] is DockUiState.ReadBack, "the yes pill leaves when the window closes: $after")
        assertEquals(listOf(DockUiState.IdleNight(null, acOff = false)), after.drop(2), "the screen stays until the action ends")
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
            launch { runner.phase.first { it == DockPhase.ASKING }; delay(500); runner.taps.emit(TapAction.YES) }
            runner.submit(ActionRequest.Tap)
            while (trace.size < it + 1) delay(50)
            delay(5_000)   // a person's pace: 10 commands stay under 6 a minute (FR-SAFE-4)
        }
        assertEquals(10, trace.size)
        assertEquals(10, trace.count { "\"verify\":\"ACKNOWLEDGED\"" in it && "\"simulated\":true" in it }, trace.joinToString("\n"))
        assertEquals(AcState.COMFORT, ac.state.value)
    }

    @Test
    fun anUnpluggedVirtualAcEndsFailedAndRaisesTheAlertOnce() = runTest {
        val clockNs = { testScheduler.currentTime * 1_000_000L }
        val ac = VirtualAc(lg, backgroundScope, clock = clockNs)
        ac.unplug(true)
        val port = DemoIrPort(ac, clock = clockNs, pause = {})
        val base = LocalDate.of(2026, 12, 18).atTime(21, 30).atZone(zone).toInstant().toEpochMilli()
        val voice = FakeVoice { 0 }
        val trace = mutableListOf<String>()
        val alerts = AlertQueue({ Consent(setOf(FaultType.AC_NOT_RESPONDING), camera = true, network = true) }, NightPolicy(), zone, { "k" })
        val runner = ActionRunner(
            scope = backgroundScope, ir = port, voice = voice, listener = FakeListener(ListenResult.Heard("सो रहा हूँ", ByteArray(0))),
            grammar = IntentGrammar(Phrases.DEFAULT), planner = null, beeps = port, display = null,
            alerts = alerts, trace = { trace += it },
            night = NightPolicy(), clock = { base + testScheduler.currentTime }, zone = zone,
            home = { Home(ac = lg) }, templates = { VirtualAc.TEMPLATES }, offTimer = FakeOffTimer(), simulated = true,
            io = StandardTestDispatcher(testScheduler),
        )
        val states = mutableListOf<DockUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { runner.ui.collect { states += it } }
        launch { runner.phase.first { it == DockPhase.ASKING }; delay(500); runner.taps.emit(TapAction.YES) }
        runner.submit(ActionRequest.Tap)
        while (trace.isEmpty()) delay(50)
        assertEquals(DockUiState.Failed(DeviceGlyph.AC), states.last { it !is DockUiState.IdleDay })
        assertTrue(states.none { it is DockUiState.Verified || it is DockUiState.Acknowledged }, "$states")
        assertEquals(listOf(FaultType.AC_NOT_RESPONDING), alerts.snapshot().map { it.type })
        assertEquals(VirtualAc.INITIAL, ac.state.value, "the unplugged AC changed nothing")
        val line = trace.single()
        assertTrue("\"retries\":1" in line && "\"simulated\":true" in line, line)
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
        launch { r.runner.phase.first { it == DockPhase.ASKING }; delay(500); r.runner.taps.emit(TapAction.YES) }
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
        launch { r.runner.phase.first { it == DockPhase.ASKING }; delay(500); r.runner.taps.emit(TapAction.YES) }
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
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertTrue(DockUiState.Verified(26) in r.states)
        val receipt = assertNotNull(r.runner.receipt.value)
        assertEquals(28, receipt.frames)
        assertTrue("28 photos deleted, 2 saved" in receipt.label, receipt.label)
        assertTrue(d.finishes >= 1)
    }

    // ---- D3: the parent's words while listening ------------------------------------------------------------------

    @Test
    fun theDockShowsTheWordsWhileListeningAndKeepsThemUntilTheReadBack() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), FakeListener(ListenResult.Heard("एसी चौबीस पे", ByteArray(0)), words = listOf("एसी", "एसी चौबीस")))
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        val live = listOf(
            DockUiState.Listening(4, "AC"), DockUiState.Listening(4, "AC 24"), DockUiState.Listening(0, "AC 24 pe"),
        )
        val at = live.map { r.states.indexOf(it) }
        assertTrue(at.all { it >= 0 } && at == at.sorted(), "${r.states}")
        assertTrue(r.states.indexOfFirst { it is DockUiState.ReadBack } > at.last(), "the words stay until the read-back: ${r.states}")
        assertEquals(DockUiState.Listening(4), r.states[at.first() - 1], "\"Boliye\" until the first word")
    }

    @Test
    fun aSilentPressShowsNoWords() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), FakeListener(ListenResult.Silence))
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertTrue(r.states.filterIsInstance<DockUiState.Listening>().all { it.words == null }, "${r.states}")
        assertTrue(DockUiState.Listening(0) in r.states)
    }

    @Test
    fun wordsOutsideTheTableAreNotShown() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), FakeListener(ListenResult.Heard("कल", ByteArray(0)), words = listOf("कल")))
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertTrue(r.states.filterIsInstance<DockUiState.Listening>().all { it.words == null }, "nothing in Devanagari: ${r.states}")
    }

    // ---- D9: setup needed when nothing is set up -----------------------------------------------------------------

    @Test
    fun withNothingSetUpTheIdleDockShowsSetupNeededByDayAndTheClockAtNight() = runTest {
        val day = Rig(this, LocalTime.of(15, 0), home = Home(null))
        runCurrent()
        assertEquals(DockUiState.SetupNeeded(), day.runner.ui.value)
        assertEquals(DockPhase.IDLE, day.runner.phase.value, "a press still means a new request")
        val night = Rig(this, LocalTime.of(23, 0), home = Home(null))
        runCurrent()
        assertEquals(DockUiState.IdleNight(null, acOff = false), night.runner.ui.value, "no words at night idle (D-31)")
    }

    @Test
    fun aPressWithNothingSetUpSaysV22AndOpensNoMic() = runTest {
        val d = FakeDisplay(DisplayRead.Value(26, 0.8f))
        val r = Rig(this, LocalTime.of(15, 0), display = d, home = Home(null))
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(listOf(VoiceLines.v22()), r.voice.said, "no earcon, only V22")
        assertEquals(0, r.listen.listens, "no mic opens")
        assertNull(d.preparedBeforeSend, "and no camera")
        assertTrue(r.port.sent.isEmpty())
        assertTrue(r.states.all { it == DockUiState.SetupNeeded() }, "${r.states}")
        assertTrue("\"path\":\"setup_needed\"" in r.trace.single(), r.trace.single())

        val n = Rig(this, LocalTime.of(23, 0), home = Home(null))
        n.runner.submit(ActionRequest.Tap)
        n.done(1)
        assertEquals(listOf(VoiceLines.v22()), n.voice.said, "a press asked for it, so it is said at night too")
        assertEquals(DockUiState.SetupNeeded(), n.runner.ui.value)
        advanceTimeBy(30_001)
        assertEquals(DockUiState.IdleNight(null, acOff = false), n.runner.ui.value)
    }

    @Test
    fun anAcRequestWithOnlyAFanSaysSetupIsNeeded() = runTest {
        val r = Rig(
            this, LocalTime.of(15, 0),
            FakeListener(ListenResult.Heard("ac chalao", ByteArray(0)), ListenResult.Heard("ac chaubis pe", ByteArray(0))),
            home = Home(ac = null, fan = AtombergFan),
        )
        assertTrue(r.runner.ui.value is DockUiState.IdleDay, "a fan is set up: the dock is ready")
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(VoiceLines.v22(), r.voice.said.last())
        r.runner.submit(ActionRequest.Tap)
        r.done(2)
        assertEquals(VoiceLines.v22(), r.voice.said.last(), "a temperature for an AC that isn't set up")
        assertTrue(r.port.sent.isEmpty())
        assertTrue(DockUiState.SetupNeeded() in r.states, "${r.states}")
        assertTrue(r.trace.all { "\"path\":\"setup_needed\"" in it && "\"valid\":false" in it }, "${r.trace}")
    }

    @Test
    fun theEveningOfferWithoutAnAcReadsBackOnlyWhatIsSent() = runTest {
        val r = Rig(this, LocalTime.of(21, 30), FakeListener(ListenResult.Silence), home = Home(ac = null, fan = AtombergFan))
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        val readBack = r.voice.said[1]
        assertEquals(listOf(Clip.Phrase("pankha"), Clip.Num(2), Clip.Phrase("haan_ho_to_button")), readBack, "Pankha 2. Haan ho to button phir dabaiye.")
        assertFalse(Clip.Phrase("sone_wala_ac_lagaun") in readBack)
        assertEquals(listOf(AtombergFan.speed(2)), r.port.sent)
    }

    /** The AC's notes (V26, V27) go with its steps: no "off-time left out" for an AC that isn't there. */
    @Test
    fun theOfferWithoutAnAcDropsTheAcsNotes() = runTest {
        val r = Rig(this, LocalTime.of(3, 45), FakeListener(ListenResult.Silence), home = Home(ac = null, fan = AtombergFan))
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(listOf(Clip.Phrase("pankha"), Clip.Num(2), Clip.Phrase("haan_ho_to_button")), r.voice.said[1])
        assertTrue(r.port.sent.isEmpty(), "no yes")
    }

    // ---- D11: the bedtime tile -----------------------------------------------------------------------------------

    @Test
    fun theBedtimeTileReadsBackThePlanAndSendsOnlyAfterYes() = runTest {
        val r = Rig(this, LocalTime.of(20, 30), bedtimeTile = true)
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Bedtime)
        r.done(1)
        assertEquals(0, r.listen.listens, "no mic opens for the tile")
        val readBack = r.voice.said[0]
        assertTrue(Clip.Phrase("haan_ho_to_button") == readBack.last() && Clip.Num(26) in readBack, "the plan's own read-back: $readBack")
        assertEquals(listOf(comfortFrame), r.port.sent)
        assertTrue("\"path\":\"bedtime_tile\"" in r.trace[0], r.trace[0])
        assertTrue("\"confirm\":true" in r.trace[0], r.trace[0])
    }

    @Test
    fun withoutAYesTheBedtimeTileSendsNothing() = runTest {
        val r = Rig(this, LocalTime.of(20, 30), bedtimeTile = true)
        r.runner.submit(ActionRequest.Bedtime)
        r.done(1)
        assertTrue(r.port.sent.isEmpty())
        assertEquals(VoiceLines.v04(), r.voice.said.last())
        assertEquals(0, r.listen.listens)
    }

    @Test
    fun theIdleDockShowsTheTileFrom8pmWhenSwitchedOn() = runTest {
        val r = Rig(this, LocalTime.of(19, 59), bedtimeTile = true)
        assertEquals(DockUiState.IdleDay(null), r.runner.ui.value, "19:59: not yet")
        advanceTimeBy(60_001)
        runCurrent()
        assertEquals(DockUiState.IdleDay(null, bedtime = true), r.runner.ui.value, "20:00, on the minute tick")
        r.bedtimeTile = false
        r.runner.refreshIdle()
        assertEquals(DockUiState.IdleDay(null), r.runner.ui.value, "switched off")

        val night = Rig(this, LocalTime.of(22, 30), bedtimeTile = true)
        assertEquals(DockUiState.IdleNight(null, acOff = false), night.runner.ui.value, "no tile at night (D-31)")

        val none = Rig(this, LocalTime.of(20, 30), home = Home(null), bedtimeTile = true)
        assertEquals(DockUiState.SetupNeeded(), none.runner.ui.value, "nothing set up: the setup screen, no tile")
    }

    @Test
    fun refreshIdleShowsANewlySetUpAcAtOnce() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), home = Home(null))
        assertEquals(DockUiState.SetupNeeded(), r.runner.ui.value)
        r.home = Home(ac = lg)
        r.runner.refreshIdle()
        assertEquals(DockUiState.IdleDay(null), r.runner.ui.value, "no wait for the minute tick")
    }

    /** A refresh past 22:00 shows the night clock in the night palette, as the minute tick would. */
    @Test
    fun refreshIdleFollowsTheNightToo() = runTest {
        val r = Rig(this, LocalTime.of(21, 59, 50))
        runCurrent()
        assertFalse(r.runner.nightNow.value)
        advanceTimeBy(20_000)
        r.runner.refreshIdle()
        assertEquals(DockUiState.IdleNight(null, acOff = false), r.runner.ui.value)
        assertTrue(r.runner.nightNow.value, "the night clock in the night palette and brightness")
    }

    /**
     * D9: only the parent's own AC request gets V22. Pakka's own offer for an AC that isn't set up (after silence, or
     * words it didn't understand) says what the dock can do instead, as before, and the dock stays ready.
     */
    @Test
    fun theOfferForAnAcThatIsNotSetUpIsNotSentToSetup() = runTest {
        val r = Rig(
            this, LocalTime.of(15, 0),
            FakeListener(ListenResult.Silence, ListenResult.Heard("कल", ByteArray(0))),
            home = Home(ac = null, fan = AtombergFan),
        )
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(listOf(Clip.Phrase("help_scope")), r.voice.said.last(), "${r.voice.said}")
        r.runner.submit(ActionRequest.Tap)
        r.done(2)
        assertEquals(listOf(VoiceLines.v05(), listOf(Clip.Phrase("help_scope"))), r.voice.said.takeLast(2))
        assertFalse(DockUiState.SetupNeeded() in r.states, "${r.states}")
        assertTrue(r.port.sent.isEmpty())
        assertTrue(r.trace.none { "\"path\":\"setup_needed\"" in it }, "${r.trace}")
    }

    /**
     * When the offer had to leave a device out and still sends more than the AC, the read-back names what is really
     * sent, not V02's "Sone wala AC lagaun?". With nothing left out, V02 stays.
     */
    @Test
    fun theEveningOfferWithAnAcAndAFanReadsBackTheFanToo() = runTest {
        val r = Rig(this, LocalTime.of(21, 30), FakeListener(ListenResult.Silence), home = Home(ac = lg, fan = AtombergFan))
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        val readBack = r.voice.said[1]
        assertFalse(Clip.Phrase("sone_wala_ac_lagaun") in readBack, "$readBack")
        assertTrue(readBack.containsAll(listOf(Clip.Phrase("pankha"), Clip.Num(2))), "$readBack")
        assertEquals(Clip.Phrase("haan_ho_to_button"), readBack.last())
        assertEquals(listOf(AtombergFan.speed(2), comfortFrame), r.port.sent.take(2))

        val full = Rig(this, LocalTime.of(21, 30), FakeListener(ListenResult.Silence), home = withTvAndFan)
        full.runner.submit(ActionRequest.Tap)
        full.done(1)
        val all = full.voice.said[1]
        assertFalse(Clip.Phrase("sone_wala_ac_lagaun") in all, "S7-3: the TV and fan steps are read back too: $all")
        assertTrue(Clip.Phrase("tv_band") in all && Clip.Phrase("pankha") in all, "$all")
    }

    // ---- Batch 7: S7-1 an AC off ends on a result, S7-3 every step read back, S7-8 TV and fan both reported -------

    @Test
    fun anAcOffThatBeepsShowsItsResultAndReceipt() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), FakeListener(ListenResult.Heard("ac band karo", ByteArray(0))))
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(listOf(lg.discreteOff), r.port.sent)
        assertTrue(DockUiState.Acknowledged(null, DeviceGlyph.AC_OFF) in r.states, "${r.states}")
        assertEquals(DockPhase.RESULT, r.runner.phase.value)
        assertEquals(true, r.runner.receipt.value?.shown, "the receipt shows with the result")
        assertEquals(VoiceLines.offAcknowledged(), r.voice.said.last())
    }

    @Test
    fun anAcOffOnlySentShowsSentAndSaysSo() = runTest {
        val r = Rig(this, LocalTime.of(15, 0), FakeListener(ListenResult.Heard("ac band karo", ByteArray(0))), templates = emptyMap())
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertTrue(DockUiState.SentUnconfirmed(DeviceGlyph.AC_OFF, null) in r.states, "${r.states}")
        assertEquals(DockPhase.RESULT, r.runner.phase.value)
        assertEquals(VoiceLines.offSent(), r.voice.said.last())
    }

    @Test
    fun aBeepedOffCancelsThePendingOffTime() = runTest {
        for (beeps in listOf(true, false)) {
            val r = Rig(
                this, LocalTime.of(21, 30),
                FakeListener(ListenResult.Heard("सो रहा हूँ", ByteArray(0)), ListenResult.Heard("ac band karo", ByteArray(0))),
                templates = if (beeps) VirtualAc.TEMPLATES else emptyMap(),
            )
            r.yesAfterAsking(this)
            r.runner.submit(ActionRequest.Tap)
            r.done(1)
            assertNotNull(r.offTimer.pending, "the bedtime plan set the 4 am off-time")
            r.yesAfterAsking(this)
            r.runner.submit(ActionRequest.Tap)
            r.done(2)
            if (beeps) {
                assertNull(r.offTimer.pending, "the AC beeped off: nothing is left to switch off at 4 am")
            } else {
                assertNotNull(r.offTimer.pending, "only sent: the off-time stays as a backup")
            }
        }
    }

    @Test
    fun theEveningOfferInAFullySetUpHomeReadsBackEveryStep() = runTest {
        val r = Rig(this, LocalTime.of(21, 30), FakeListener(ListenResult.Silence), home = withTvAndFan)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        val q = r.voice.said[1]
        for (c in listOf(Clip.Phrase("tv_band"), Clip.Phrase("pankha"), Clip.Num(2), Clip.Phrase("ac"), Clip.Num(26), four, Clip.Phrase("band"))) {
            assertTrue(c in q, "$c in $q")
        }
        assertTrue(Clip.Phrase("sleep_nahi") in q, "LG has no sleep field, and the read-back says so: $q")
        assertEquals(Clip.Phrase("haan_ho_to_button"), q.last())
        assertFalse(Clip.Phrase("sone_wala_ac_lagaun") in q)
        assertTrue(r.port.sent.isEmpty(), "no yes, nothing sent")
    }

    @Test
    fun aTvAndFanPlanWithoutAnAcAnnouncesBoth() = runTest {
        val r = Rig(this, LocalTime.of(21, 30), FakeListener(ListenResult.Silence), home = Home(ac = null, tv = LgTv, fan = AtombergFan), levels = listOf(-40.0, -75.0))
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(listOf(LgTv.power(false), AtombergFan.speed(2)), r.port.sent)
        val tvLine = r.voice.said.indexOf(VoiceLines.v10(soundOn = false))
        val fanLine = r.voice.said.indexOf(VoiceLines.v09(2))
        assertTrue(tvLine in 0 until fanLine, "the TV, then the fan: ${r.voice.said}")
        val tv = r.states.indexOf(DockUiState.Acknowledged(null, DeviceGlyph.TV))
        val fan = r.states.indexOf(DockUiState.SentUnconfirmed(DeviceGlyph.FAN, 2))
        assertTrue(tv in 0 until fan, "${r.states}")
        assertEquals(DockPhase.RESULT, r.runner.phase.value)
    }

    @Test
    fun aPlanWhereOneStepWentOutNeverSaysV04() = runTest {
        // A TV whose power is a toggle, with no sound reading: Pakka doesn't send (FR-TV-2). The fan's step goes out.
        val r = Rig(this, LocalTime.of(21, 30), FakeListener(ListenResult.Silence), home = Home(ac = null, tv = TataPlayBox, fan = AtombergFan))
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(listOf(AtombergFan.speed(2)), r.port.sent)
        assertFalse(VoiceLines.v04() in r.voice.said, "the fan changed, so 'kuch nahi badla' would be false: ${r.voice.said}")
        assertEquals(VoiceLines.v09(2), r.voice.said.last())
    }

    // ---- D12: the receipt line shows for 10 s after a result ----------------------------------------------------

    /** Each change of the receipt line: when it came, and whether the line is shown. */
    private fun TestScope.receiptLog(r: Rig): List<Pair<Long, Boolean>> {
        val seen = mutableListOf<Pair<Long, Boolean>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            r.runner.receipt.collect { v -> if (v != null) seen += testScheduler.currentTime to v.shown }
        }
        return seen
    }

    @Test
    fun theReceiptShowsForTenSecondsThenGoesWhileTheResultStays() = runTest {
        val r = Rig(this, LocalTime.of(21, 30))
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertTrue(r.runner.receipt.value!!.shown, "shown with the result")
        advanceTimeBy(10_000)
        assertFalse(r.runner.receipt.value!!.shown, "gone 10 s after the result")
        assertEquals(DockUiState.Acknowledged(26), r.runner.ui.value, "the result itself stays")
        assertEquals(DockPhase.RESULT, r.runner.phase.value)
        advanceTimeBy(20_000)
        assertEquals(DockPhase.IDLE, r.runner.phase.value)
        assertTrue(r.runner.ui.value is DockUiState.IdleDay, "${r.runner.ui.value}")
    }

    @Test
    fun aNewResultShowsItsReceiptAgain() = runTest {
        val r = Rig(this, LocalTime.of(21, 30), listener = FakeListener(*Array(2) { ListenResult.Heard("सो रहा हूँ", ByteArray(0)) }))
        val seen = receiptLog(r)
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        advanceTimeBy(10_000)
        assertFalse(r.runner.receipt.value!!.shown)
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.done(2)
        assertTrue(r.runner.receipt.value!!.shown, "the second result shows its own receipt")
        advanceTimeBy(10_000)
        assertEquals(listOf(true, false, true, false), seen.map { it.second }, "$seen")
        assertEquals(10_000L, seen[1].first - seen[0].first)
        assertEquals(10_000L, seen[3].first - seen[2].first, "hidden 10 s after the second result")
    }

    @Test
    fun aNewReceiptIsNotHiddenByAnOldFade() = runTest {
        val r = Rig(this, LocalTime.of(21, 30))
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.runner.phase.first { it == DockPhase.RESULT }
        val a = testScheduler.currentTime
        r.done(1)
        delay(a + 5_000 - testScheduler.currentTime)
        r.runner.submit(ActionRequest.Restore(RestoreAction.LogOnly(RestoreAction.LogOnly.Why.RESTARTED_BY_ITSELF), micMs = 130_000))
        r.done(2)
        delay(a + 12_000 - testScheduler.currentTime)
        val receipt = assertNotNull(r.runner.receipt.value)
        assertEquals(130L, receipt.micSeconds, "the restore window's receipt")
        assertTrue(receipt.shown, "the first result's fade must not hide the restore's receipt")
    }

    /**
     * A restore step that changes nothing on screen leaves the result's hold alone: the dock still goes idle 30 s after
     * the result, and the receipt line goes with it (idle draws no receipt).
     */
    @Test
    fun aRestoreDuringAResultLetsTheResultEndOnTime() = runTest {
        val r = Rig(this, LocalTime.of(21, 30))
        r.yesAfterAsking(this)
        r.runner.submit(ActionRequest.Tap)
        r.runner.phase.first { it == DockPhase.RESULT }
        val a = testScheduler.currentTime
        r.done(1)
        delay(a + 5_000 - testScheduler.currentTime)
        r.runner.submit(ActionRequest.Restore(RestoreAction.LogOnly(RestoreAction.LogOnly.Why.RESTARTED_BY_ITSELF), micMs = 130_000))
        r.done(2)
        delay(a + 30_001 - testScheduler.currentTime)
        assertEquals(DockPhase.IDLE, r.runner.phase.value)
        assertTrue(r.runner.ui.value is DockUiState.IdleDay, "${r.runner.ui.value}")
    }

    /** D2's yes window runs on the monotonic clock: a wall-clock step back while the dock asks can't refuse a yes. */
    @Test
    fun aWallClockStepBackDoesNotRefuseTheYes() = runTest {
        val r = Rig(this, LocalTime.of(21, 30))
        launch {
            r.runner.phase.first { it == DockPhase.ASKING }
            r.skewMs = -2_000
            delay(500)
            r.runner.taps.emit(TapAction.YES)
        }
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(listOf(comfortFrame), r.port.sent, "${r.voice.said}")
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

    // ---- Back on the dock and 'Phir boliye' (owner, 20 Dec) -------------------------------------------------------

    @Test
    fun backWhileAskingSendsNothingAndListensAgainAtOnce() = runTest {
        val heard = FakeListener(ListenResult.Heard("सो रहा हूँ", ByteArray(0)), ListenResult.Heard("सो रहा हूँ", ByteArray(0)))
        val r = Rig(this, LocalTime.of(21, 30), listener = heard)
        launch {
            r.runner.phase.first { it == DockPhase.ASKING }
            delay(500)
            assertTrue(r.runner.back())
        }
        r.runner.submit(ActionRequest.Tap)
        r.done(2)
        assertEquals(emptyList(), r.port.sent)
        assertEquals(2, heard.listens, "it listened again")
        assertTrue("\"path\":\"back\"" in r.trace.first(), r.trace.first())
        assertTrue("\"confirm\":false" in r.trace.first())
        assertEquals(1, r.voice.said.count { it == VoiceLines.v04() }, "'nothing changed' only after the second, unanswered ask")
        assertEquals(2, r.voice.said.count { it == VoiceLines.earcon() }, "the earcon says the mic is open again")
    }

    @Test
    fun backDuringTheReadBackListensAgainOnceItEnds() = runTest {
        val heard = FakeListener(ListenResult.Heard("सो रहा हूँ", ByteArray(0)))
        val r = Rig(this, LocalTime.of(21, 30), listener = heard)
        launch {
            r.runner.phase.first { it == DockPhase.READBACK }
            assertTrue(r.runner.back())
        }
        r.runner.submit(ActionRequest.Tap)
        r.done(2)
        assertEquals(emptyList(), r.port.sent)
        assertEquals(2, heard.listens)
        assertTrue("\"path\":\"back\"" in r.trace.first(), r.trace.first())
    }

    @Test
    fun backWhileListeningDropsTheWordsSaysNothingAndShowsTheClock() = runTest {
        val heard = FakeListener(ListenResult.Heard("सो रहा हूँ", ByteArray(0)))
        val r = Rig(this, LocalTime.of(21, 30), listener = heard)
        launch {
            r.runner.phase.first { it == DockPhase.LISTENING }
            delay(300)
            assertTrue(r.runner.back())
        }
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(emptyList(), r.port.sent)
        assertTrue("\"path\":\"back\"" in r.trace.single(), r.trace.single())
        assertEquals(listOf(VoiceLines.earcon()), r.voice.said, "nothing after the earcon: no read-back, no 'nothing changed'")
        assertEquals(DockPhase.IDLE, r.runner.phase.value)
        assertFalse(r.states.any { it is DockUiState.ReadBack })
    }

    @Test
    fun backWhileSendingDoesNothing() = runTest {
        val r = Rig(this, LocalTime.of(21, 30))
        var during: Boolean? = null
        launch {
            r.runner.phase.first { it == DockPhase.ASKING }
            r.runner.taps.emit(TapAction.YES)
            r.runner.phase.first { it == DockPhase.SENDING }
            during = r.runner.back()
        }
        r.runner.submit(ActionRequest.Tap)
        r.done(1)
        assertEquals(false, during)
        assertEquals(listOf(comfortFrame), r.port.sent, "a command on its way is never cut in half")
    }
}
