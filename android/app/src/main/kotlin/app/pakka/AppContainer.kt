package app.pakka

import android.content.Context
import android.hardware.ConsumerIrManager
import android.os.SystemClock
import android.util.Log
import app.pakka.audio.AndroidRecorder
import app.pakka.audio.AudioHub
import app.pakka.audio.MicBeepSource
import app.pakka.audio.MicPurpose
import app.pakka.core.alerts.AlertQueue
import app.pakka.core.alerts.Consent
import app.pakka.core.audio.dsp.BeepTemplate
import app.pakka.core.ir.Encoders
import app.pakka.core.ir.IrPattern
import app.pakka.core.ir.IrPort
import app.pakka.core.ir.TxTiming
import app.pakka.core.night.NightPolicy
import app.pakka.core.nlu.IntentGrammar
import app.pakka.core.nlu.Phrases
import app.pakka.core.trace.TraceWriter
import app.pakka.demo.DemoIrPort
import app.pakka.demo.DemoMode
import app.pakka.demo.ToneBeeper
import app.pakka.demo.VirtualAc
import app.pakka.dock.ActionRunner
import app.pakka.dock.BeepSource
import app.pakka.dock.Home
import app.pakka.dock.ActionRequest
import app.pakka.pairing.PairedAcStore
import app.pakka.pairing.PairingDriver
import app.pakka.pairing.PrefsPairedAcStore
import app.pakka.schedule.AndroidAlarms
import app.pakka.schedule.OffTimeScheduler
import app.pakka.schedule.PrefsOffTimeStore
import app.pakka.speech.ListenResult
import app.pakka.trace.FileTraceWriter
import app.pakka.speech.Listener
import app.pakka.speech.ModelFiles
import app.pakka.speech.SileroDetector
import app.pakka.speech.Vad
import app.pakka.speech.VoskDecoder
import app.pakka.speech.VoskListener
import app.pakka.tts.ClipRegistry
import app.pakka.tts.Speaker
import app.pakka.tts.VoiceLines
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import java.io.File
import java.time.ZoneId
import java.util.UUID

/**
 * Hand-written dependency container. Until the IR port (A4) and the alert consent (A16) exist, only demo mode can
 * send; on an IR phone without demo mode a plan has no paired AC and the dock says what it can do (V23). The paired
 * AC (A13: its family, learned beeps and copies) is kept in prefs; in demo mode the virtual AC answers that family.
 */
class AppContainer(val context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val prefs = context.getSharedPreferences("pakka", Context.MODE_PRIVATE)

    val hasIrEmitter: Boolean by lazy {
        context.getSystemService(ConsumerIrManager::class.java)?.hasIrEmitter() == true
    }

    /** Demo mode switched on by hand on an IR phone (debug overlay, A9); read at start. */
    var demoSwitchedOn: Boolean
        get() = prefs.getBoolean(KEY_DEMO, false)
        set(v) = prefs.edit().putBoolean(KEY_DEMO, v).apply()

    val demoMode: Boolean by lazy { DemoMode.on(hasIrEmitter, demoSwitchedOn) }

    val pairedStore: PairedAcStore by lazy { PrefsPairedAcStore(context) }

    val virtualAc: VirtualAc by lazy {
        VirtualAc(Encoders.byId(VirtualAc.DEFAULT_FAMILY), appScope, clock = System::nanoTime, play = ToneBeeper::play).also { ac ->
            pairedStore.load()?.let { ac.hide(VirtualAc.Hidden.Protocol(it.id)) }
        }
    }

    val demoPort: DemoIrPort by lazy { DemoIrPort(virtualAc) }

    /** Can this phone send to an AC now: demo mode, or (after A4) the IR port. */
    val canSend: Boolean get() = demoMode

    val zone: ZoneId = ZoneId.systemDefault()
    val night = NightPolicy()
    val grammar = IntentGrammar(Phrases.DEFAULT)

    val hub: AudioHub by lazy {
        AudioHub(appScope, Dispatchers.IO, { AndroidRecorder() }, receipt = { runner.currentReceipt }, now = SystemClock::elapsedRealtime)
    }

    /** The model unpacks on first use (about 2 s the first time); a listen waits for it. */
    private val vosk by lazy {
        appScope.async(Dispatchers.IO, start = CoroutineStart.LAZY) {
            VoskListener(hub, VoskDecoder(ModelFiles.vosk(context), grammar), Vad(SileroDetector(context.assets)), SystemClock::elapsedRealtime)
        }
    }

    private val listener = object : Listener {
        override suspend fun listen(windowMs: Long): ListenResult = vosk.await().listen(windowMs)

        @OptIn(ExperimentalCoroutinesApi::class)
        override fun endOfSpeech() {
            if (vosk.isCompleted) vosk.getCompleted().endOfSpeech()
        }
    }

    /** FR-TRACE-1: JSON lines in the app's external files, `trace/` (shared only through the overlay's export). */
    val traceFile: FileTraceWriter by lazy {
        FileTraceWriter(context.getExternalFilesDir("trace") ?: File(context.filesDir, "trace"))
    }

    /** The off-time alarm (A10 Step 4); when it fires the runner sends the AC's off frame. */
    val offTime: OffTimeScheduler by lazy {
        OffTimeScheduler(
            PrefsOffTimeStore(context),
            AndroidAlarms(context) { offTime.fired() },
            now = System::currentTimeMillis,
            fire = { runner.submit(ActionRequest.OffTime) },
        )
    }

    private val speaker: Speaker by lazy { Speaker(context, ClipRegistry(), night = { runner.nightNow.value }) }

    private val irPort: IrPort by lazy { if (demoMode) demoPort else NoIrPort }

    private val beepSource: BeepSource by lazy { if (demoMode) demoPort else MicBeepSource(hub, appScope) }

    /**
     * A13: each probe is announced with the earcon (no spoken clip for it is recorded yet). Its own mic source: a sweep
     * of every family is one window of several seconds, longer than a command's.
     */
    val pairing: PairingDriver by lazy {
        val beeps = if (demoMode) demoPort else MicBeepSource(hub, appScope, maxMs = 20_000, purpose = MicPurpose.PAIRING)
        PairingDriver(ir = irPort, beeps = beeps, announce = { speaker.say(VoiceLines.earcon()) })
    }

    /** Pairing runs on the runner's queue; in demo mode the virtual AC first hides a random family to find. */
    fun startPairing(brandHint: String?, acWasOn: Boolean, setTemplate: BeepTemplate?) {
        if (demoMode) virtualAc.hide(VirtualAc.Hidden.Random)
        runner.submit(ActionRequest.Pairing(brandHint, acWasOn, setTemplate))
    }

    /** Debug overlay: send to [id] without pairing (null forgets the AC). In demo mode the virtual AC answers it. */
    fun forceFamily(id: String?) {
        if (demoMode) virtualAc.hide(VirtualAc.Hidden.Protocol(id ?: VirtualAc.DEFAULT_FAMILY))
        runner.submit(ActionRequest.ForceFamily(id))
    }

    /** The AC the runner sends to: the paired (or forced) family; in demo mode with none, the virtual AC's default. */
    private fun home(): Home {
        val p = pairedStore.load()
        val id = p?.id ?: if (demoMode) VirtualAc.DEFAULT_FAMILY else null
        return Home(ac = id?.let { runCatching { Encoders.byId(it) }.getOrNull() }, acCopies = p?.copies ?: 1, forced = p?.forced == true)
    }

    val runner: ActionRunner by lazy {
        val demo = demoMode
        ActionRunner(
            scope = appScope,
            ir = irPort,
            voice = speaker,
            listener = listener,
            grammar = grammar,
            planner = null,   // A12
            beeps = beepSource,
            display = null,   // A11
            alerts = AlertQueue({ Consent.TALKING_REMOTE_ONLY }, night, zone, { UUID.randomUUID().toString() }),   // A16 sets consent
            trace = TraceWriter { traceFile.write(it); Log.i("Trace", it) },
            night = night,
            clock = System::currentTimeMillis,
            zone = zone,
            home = ::home,
            templates = { if (demo) VirtualAc.TEMPLATES else pairedStore.load()?.templates.orEmpty() },
            offTimer = offTime,
            simulated = demo,
            pairing = pairing,
            paired = pairedStore,
        )
    }

    /** Until A4: an IR phone outside demo mode can't send yet. */
    private object NoIrPort : IrPort {
        override fun carrierRanges(): List<IntRange> = emptyList()
        override fun transmit(p: IrPattern): TxTiming = TxTiming(0, 0, ok = false, error = "no IR port yet")
    }

    private companion object {
        const val KEY_DEMO = "demo_on"
    }
}
