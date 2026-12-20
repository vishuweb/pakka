package app.pakka

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import app.pakka.alerts.AlertsCopy
import app.pakka.alerts.AlertSender
import app.pakka.alerts.AlertSettings
import app.pakka.alerts.HomeLabel
import app.pakka.alerts.QueueStore
import app.pakka.alerts.RelayAccount
import app.pakka.alerts.RelayClient
import app.pakka.alerts.RelaySetup
import app.pakka.alerts.RelayUrl
import app.pakka.audio.AndroidRecorder
import app.pakka.audio.AudioHub
import app.pakka.audio.MicBeepSource
import app.pakka.audio.MicPurpose
import app.pakka.camera.DisplayReader
import app.pakka.camera.HotGatedDisplay
import app.pakka.camera.PrefsCropStore
import app.pakka.core.alerts.AlertQueue
import app.pakka.core.alerts.FaultType
import app.pakka.core.audio.dsp.BeepTemplate
import app.pakka.core.audio.dsp.LevelMeter
import app.pakka.core.audio.dsp.ToneOnsetDetector
import app.pakka.core.ir.Encoders
import app.pakka.core.ir.IrPort
import app.pakka.core.ir.fan.FanEncoders
import app.pakka.core.ir.tv.StbEncoders
import app.pakka.core.ir.tv.TvEncoders
import app.pakka.core.night.NightPolicy
import app.pakka.core.nlu.IntentGrammar
import app.pakka.core.nlu.Phrases
import app.pakka.core.trace.TraceWriter
import app.pakka.demo.DemoIrPort
import app.pakka.demo.DemoMode
import app.pakka.demo.ToneBeeper
import app.pakka.demo.VirtualAc
import app.pakka.dock.ActionRequest
import app.pakka.dock.ActionRunner
import app.pakka.dock.BeepSource
import app.pakka.dock.DockPrefs
import app.pakka.dock.Home
import app.pakka.dock.PrefsDockPrefs
import app.pakka.eval.EvalTools
import app.pakka.ir.AndroidIrPort
import app.pakka.ir.ConsumerIrHal
import app.pakka.ir.IrCap
import app.pakka.ir.IrHal
import app.pakka.llm.LiteRtRuntime
import app.pakka.llm.LlmEngine
import app.pakka.llm.ModelDownloader
import app.pakka.llm.ModelLocator
import app.pakka.llm.ModelPin
import app.pakka.llm.PrefsCheckedStore
import app.pakka.llm.ThermalGate
import app.pakka.pairing.PairedAcStore
import app.pakka.pairing.PairingDriver
import app.pakka.pairing.PrefsPairedAcStore
import app.pakka.power.DrillStore
import app.pakka.power.PowerRestore
import app.pakka.power.PowerWatcher
import app.pakka.power.PrefsDrillStore
import app.pakka.privacy.ChupSensor
import app.pakka.schedule.AndroidAlarms
import app.pakka.schedule.OffTimeScheduler
import app.pakka.schedule.PrefsOffTimeStore
import app.pakka.settings.DevOptionsStore
import app.pakka.settings.PrefsDevOptions
import app.pakka.setup.PrefsSetupStore
import app.pakka.setup.FinishLater
import app.pakka.setup.SetupChecklist
import app.pakka.setup.SetupStore
import app.pakka.speech.ListenResult
import app.pakka.speech.Listener
import app.pakka.speech.ModelFiles
import app.pakka.speech.SileroDetector
import app.pakka.speech.Vad
import app.pakka.speech.VoskDecoder
import app.pakka.speech.VoskListener
import app.pakka.testset.EvalBuild
import app.pakka.testset.TestSet
import app.pakka.trace.FileTraceWriter
import app.pakka.tts.ClipRegistry
import app.pakka.tts.Speaker
import app.pakka.tts.VoiceLines
import app.pakka.tv.DevicesStore
import app.pakka.tv.PrefsDevicesStore
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Hand-written dependency container. On an IR phone outside demo mode frames go to the emitter through
 * [AndroidIrPort] (A4); until an AC is paired, a plan has no AC and the dock says what it can do (V23). The paired
 * AC (A13: its family, learned beeps and copies) is kept in prefs; in demo mode the virtual AC answers that family.
 * Alerts (A15): off (talking remote only) until the home is registered on the relay and the parent approves a type;
 * the queue is kept on disk and drained every 30 s.
 */
class AppContainer(val context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val prefs = context.getSharedPreferences("pakka", Context.MODE_PRIVATE)

    val irHal: IrHal by lazy { ConsumerIrHal(context) }

    val hasIrEmitter: Boolean by lazy { irHal.hasEmitter() }

    /** The kernel version, for the inferred longest frame (TEST_PLAN D3). */
    val kernel: String = System.getProperty("os.version").orEmpty()

    /** The longest frame the port sends, and whether it was inferred: set by hand on the bench, else from the kernel. Read at start. */
    private val capAtStart: Pair<Long, Boolean> by lazy {
        val set = prefs.getLong(KEY_IR_CAP, 0)
        if (set > 0) set to false else IrCap.inferUs(kernel) to true
    }

    val irCapUs: Long get() = capAtStart.first

    val irCapInferredAtStart: Boolean get() = capAtStart.second

    /** As saved now (the bench), for the next start. */
    val irCapInferred: Boolean get() = prefs.getLong(KEY_IR_CAP, 0) <= 0

    /** The longest frame as saved now, which the port uses from the next start. */
    val nextIrCapUs: Long get() = prefs.getLong(KEY_IR_CAP, 0).takeIf { it > 0 } ?: IrCap.inferUs(kernel)

    /** The median return lag the bench measured; null until then. */
    val irReturnLagNs: Long? get() = prefs.getLong(KEY_IR_LAG, -1).takeIf { it >= 0 }

    val androidIrPort: AndroidIrPort by lazy { AndroidIrPort(irHal, irCapUs, irReturnLagNs ?: 0) }

    /** Bench: keep a measured lag; the port uses it at once. */
    fun keepIrLag(ns: Long) {
        prefs.edit { putLong(KEY_IR_LAG, ns) }
        androidIrPort.returnLagNs = ns
    }

    /** Bench: the longest frame by hand, or null for the inferred one; applies after a restart. */
    fun setIrCap(us: Long?) = prefs.edit { if (us == null) remove(KEY_IR_CAP) else putLong(KEY_IR_CAP, us) }

    /** Demo mode switched on by hand on an IR phone (debug overlay, A9); read at start. */
    var demoSwitchedOn: Boolean
        get() = prefs.getBoolean(KEY_DEMO, false)
        set(v) = prefs.edit().putBoolean(KEY_DEMO, v).apply()

    val demoMode: Boolean by lazy { DemoMode.on(hasIrEmitter, demoSwitchedOn) }

    val pairedStore: PairedAcStore by lazy { PrefsPairedAcStore(context) }

    /** The TV and fan (A14); picked in the debug overlay until the setup wizard's step 8. */
    val devices: DevicesStore by lazy { PrefsDevicesStore(context) }

    /** A17 (FR-PRIV-4): face down turns the mic and camera off; V18 is said each way. Started by the dock activity. */
    val chup: ChupSensor by lazy {
        ChupSensor(context) { on ->
            if (on) hub.cut()
            runner.submit(ActionRequest.Chup(on))
        }
    }

    val virtualAc: VirtualAc by lazy {
        VirtualAc(Encoders.byId(VirtualAc.DEFAULT_FAMILY), appScope, clock = System::nanoTime, play = ToneBeeper::play).also { ac ->
            pairedStore.load()?.let { ac.hide(VirtualAc.Hidden.Protocol(it.id)) }
        }
    }

    val demoPort: DemoIrPort by lazy { DemoIrPort(virtualAc) }

    /** Can this phone send to an AC now: to the virtual AC in demo mode, or through its IR emitter. */
    val canSend: Boolean get() = demoMode || hasIrEmitter

    val zone: ZoneId = ZoneId.systemDefault()
    val night = NightPolicy()
    val grammar = IntentGrammar(Phrases.DEFAULT)

    val hub: AudioHub by lazy {
        AudioHub(
            appScope, Dispatchers.IO, { AndroidRecorder() }, receipt = { runner.currentReceipt }, now = SystemClock::elapsedRealtime,
            muted = { chup.on.value },
        )
    }

    /** The model unpacks on first use (about 2 s the first time); a listen waits for it. */
    private val vosk by lazy {
        appScope.async(Dispatchers.IO, start = CoroutineStart.LAZY) {
            VoskListener(hub, VoskDecoder(ModelFiles.vosk(context), grammar), Vad(SileroDetector(context.assets)), SystemClock::elapsedRealtime)
        }
    }

    private val listener = object : Listener {
        override suspend fun listen(windowMs: Long, onWords: (String) -> Unit): ListenResult = vosk.await().listen(windowMs, onWords)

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

    private val irPort: IrPort by lazy { if (demoMode) demoPort else androidIrPort }

    private val beepSource: BeepSource by lazy { if (demoMode) demoPort else MicBeepSource(hub, appScope, capture = testSet) }

    /** A18 Step 3: the consented test set; only the eval build has one (null in the release and debug builds). */
    val testSet: TestSet? by lazy { EvalBuild.testSet(context) }

    /** A18: the eval build's runners for the overlay (null in the release and debug builds). */
    val evalTools: EvalTools? by lazy { EvalBuild.tools(this) }

    /**
     * A13: each probe is announced with the earcon (no spoken clip for it is recorded yet). Its own mic source: a sweep
     * of every family is one window of several seconds, longer than a command's.
     */
    val pairing: PairingDriver by lazy {
        val beeps = if (demoMode) demoPort else MicBeepSource(hub, appScope, maxMs = 20_000, purpose = MicPurpose.PAIRING)
        // The sweep skips families longer than the port sends (TEST_PLAN D3); today all nine fit in 500 ms.
        val families = Encoders.sweepable(if (demoMode) Long.MAX_VALUE else irCapUs)
        PairingDriver(ir = irPort, beeps = beeps, announce = { speaker.say(VoiceLines.earcon()) }, encoders = families)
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

    /** Wizard step 12 (A16): what is set up, off, or still to do. */
    fun setupChecklist(micGranted: Boolean): List<SetupChecklist.Item> = SetupChecklist.items(
        mic = micGranted,
        ac = pairedStore.load()?.id,
        demo = demoMode,
        crop = !demoMode && displayReader.isSetUp(),
        tv = devices.tv(), tvTested = devices.tvTested(),
        fan = devices.fan(), fanTested = devices.fanTested(),
        drill = powerDrill.passed(),
        alerts = alertSettings.account() != null,
        stb = devices.stb(), stbTested = devices.stbTested(), favourites = devices.favourites().size,
        approvedAlerts = alertSettings.allowed.size,
    )

    /** S3: there is an AC to run: a paired one, or the virtual AC in demo mode. */
    fun acReady() = pairedStore.load() != null || demoMode

    /** S3: what the 'Finish setting up' card and the finish page's tiles count. Stored state only. */
    fun laterFacts(): FinishLater.Facts {
        val picked = listOf(devices.tv() to devices.tvTested(), devices.stb() to devices.stbTested(), devices.fan() to devices.fanTested())
            .filter { it.first != null }
        return FinishLater.Facts(
            acReady = acReady(),
            devicesPicked = picked.size,
            devicesUntested = picked.count { !it.second },
            displayAvailable = !demoMode,
            displaySetUp = displayReader.isSetUp(),
            alertsOn = alertSettings.account() != null,
            drill = powerDrill.passed(),
            skipped = setup.skipped(),
        )
    }

    /** The AC the runner sends to: the paired (or forced) family; in demo mode with none, the virtual AC's default. */
    private fun home(): Home {
        val p = pairedStore.load()
        val id = p?.id ?: if (demoMode) VirtualAc.DEFAULT_FAMILY else null
        return Home(
            ac = id?.let { runCatching { Encoders.byId(it) }.getOrNull() },
            // Two copies of every AC frame, whatever the placement check said: on the first real AC (an LG from a
            // Mi 10i, 20 Dec) one frame was sometimes missed and a change took 2-3 tries. A repeated absolute frame
            // only sets the same thing again.
            acCopies = if (demoMode && p == null) 1 else maxOf(2, p?.copies ?: 1),
            forced = p?.forced == true,
            tv = devices.tv()?.let { runCatching { TvEncoders.byId(it) }.getOrNull() },
            fan = devices.fan()?.let { runCatching { FanEncoders.byId(it) }.getOrNull() },
            stb = devices.stb()?.let { runCatching { StbEncoders.byId(it) }.getOrNull() },
            favourites = devices.favourites(),
        )
    }

    /**
     * FR-TV-2 and -3: the room's level over [ms] in dBFS. Null in demo mode (the virtual AC has no TV) or when the mic
     * gave nothing, so no toggle is sent blind.
     */
    private suspend fun tvSound(ms: Long): Double? {
        if (demoMode) return null
        return try {
            hub.window(ms, MicPurpose.TV_SOUND) { frames ->
                val m = LevelMeter()
                var any = false
                frames.collect { m.feed(it); any = true }
                if (any) m.dbfs() else null
            }.also { Log.i("Tv", "sound over $ms ms: ${it?.let { db -> "%.1f dBFS".format(Locale.ROOT, db) } ?: "no frames"}") }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Tv", "no sound check", e)
            null
        }
    }

    /** The AC display (A11): read only once a crop is set up; the dock activity attaches the camera. */
    val displayReader: DisplayReader by lazy {
        DisplayReader(PrefsCropStore(context), appScope, System::nanoTime, log = { Log.i("Display", it) }, capture = testSet)
    }

    /** A1: the alert server's address and bot come built in from the Gradle properties; Developer can override them. */
    val alertSettings: AlertSettings by lazy { AlertSettings(context, BuildConfig.RELAY_URL, BuildConfig.RELAY_BOT) }

    val relay: RelayClient by lazy { RelayClient({ alertSettings.relayUrl }, { alertSettings.account()?.registration?.deviceToken }) }

    private val queueStore: QueueStore by lazy { QueueStore(File(context.filesDir, "alerts.jsonl")) }

    val alertQueue: AlertQueue by lazy {
        AlertQueue({ alertSettings.consent() }, night, zone, { UUID.randomUUID().toString() }).also { it.restore(queueStore.load()) }
    }

    val alertSender: AlertSender by lazy {
        AlertSender(alertQueue, relay, queueStore, consent = { alertSettings.consent() }, clock = System::currentTimeMillis, log = { Log.i("Alerts", it) })
            .also { it.start(appScope, Dispatchers.IO) }
    }

    /**
     * Alerts screen: registers this home on the relay (the label only) at the address in effect (built in, or set under
     * Developer). The account is saved with that address and bot, so the home stays on the host it registered at even
     * if a later APK has another address built in, or none. Returns what to show.
     */
    suspend fun registerHome(label: HomeLabel): String = withContext(Dispatchers.IO) {
        val url = alertSettings.relayUrl ?: return@withContext RelaySetup.MISSING
        val bot = alertSettings.botName
        // The device token goes over https, or plain http only to the laptop's LAN address in hall mode.
        if (!RelayUrl.allowed(url)) return@withContext RelaySetup.NOT_ALLOWED
        val reg = relay.register(label) ?: return@withContext RelaySetup.NOT_REGISTERED
        if (!alertSettings.save(RelayAccount(label, reg), url, bot)) return@withContext RelaySetup.NOT_SEALED
        RelaySetup.REGISTERED
    }

    /**
     * Developer: saves the relay address and bot (blank: the built-in ones). Refused while the home is registered, so
     * the device token never goes to a host it wasn't registered with. No network.
     */
    fun setRelay(url: String, bot: String): String {
        RelaySetup.problem(url, bot, alertSettings.account() != null)?.let { return it }
        alertSettings.relayUrl = url
        alertSettings.botName = bot
        return RelaySetup.SAVED
    }

    /** Alerts screen: the parent's tap. The relay is told first; the phone changes only if the relay took it. */
    suspend fun setAllowed(types: Set<FaultType>): String = withContext(Dispatchers.IO) {
        val homeId = alertSettings.account()?.registration?.homeId ?: return@withContext AlertsCopy.REGISTER_FIRST
        if (!relay.putConsent(homeId, types)) return@withContext AlertsCopy.NOT_TAKEN
        alertSettings.allowed = types
        alertSender.drain()
        AlertsCopy.SAVED
    }

    /** Alerts off: the relay deletes the home (best effort), the phone forgets it, and what waits is dropped. */
    suspend fun alertsOff(): String = withContext(Dispatchers.IO) {
        val deleted = alertSettings.account()?.registration?.homeId?.let { relay.deleteHome(it) } ?: true
        alertSettings.clear()
        alertSender.drain()
        if (deleted) AlertsCopy.OFF else AlertsCopy.OFF_NOT_DELETED
    }

    /** A10 Steps 2–3: power-cut recovery, on only after the setup drill passed (FR-PWR-6). */
    val powerDrill: DrillStore by lazy { PrefsDrillStore(context) }

    val powerRestore: PowerRestore by lazy {
        PowerRestore(
            appScope, System::currentTimeMillis, powerDrill,
            lastConfirmed = { runner.confirmedAc() },
            night = { ms -> NightPolicy().isNight(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalTime()) },
            listen = { onBeep -> restoreListen(onBeep) },
            submit = { runner.submit(it) },
            log = { Log.i("Power", it) },
        )
    }

    val powerWatcher: PowerWatcher by lazy { PowerWatcher(context, appScope) { powerRestore.plug(it) } }

    /**
     * The restore window (FR-PWR-2): the shared mic as a POWER_RESTORE window, reporting every beep onset; recovery
     * closes it by 6:03 at most. On the virtual AC (demo mode) it listens to the virtual AC instead.
     */
    private suspend fun restoreListen(onBeep: (Long) -> Unit) {
        if (demoMode) {
            var from = System.nanoTime()
            while (true) {
                val got = demoPort.beeps(from, 1_000)
                if (got.isNotEmpty()) onBeep(System.currentTimeMillis())
                from = maxOf(from + 1_000_000_000L, (got.maxOfOrNull { it.onsetNs } ?: 0L) + 1)
            }
        }
        hub.window(RESTORE_WINDOW_MS, MicPurpose.POWER_RESTORE) { frames ->
            val d = ToneOnsetDetector()
            frames.collect { f -> if (d.feed(f).isNotEmpty()) onBeep(System.currentTimeMillis()) }
        }
    }

    /** A16: first-run setup done, and who Pakka is for. */
    val setup: SetupStore by lazy { PrefsSetupStore(context) }

    /** O1: whether the Developer screen was unlocked on this phone (7 taps on Settings › Version in a release build). */
    val devOptions: DevOptionsStore by lazy { PrefsDevOptions(context) }

    /** D11: the dock's own choices (the bedtime tile), set in Settings. */
    val dockPrefs: DockPrefs by lazy { PrefsDockPrefs(context) }

    /** NFR-7: thermal headroom, read at most every 10 s. */
    val thermal: ThermalGate by lazy {
        ThermalGate({ context.getSystemService(PowerManager::class.java)?.getThermalHeadroom(10) }, SystemClock::elapsedRealtime)
    }

    /** A12 Step 2: the app's own `files/models/` (download, picked file), then `/data/local/tmp/llm/` (adb push). */
    val modelLocator: ModelLocator by lazy {
        val own = context.getExternalFilesDir("models") ?: File(context.filesDir, "models")
        ModelLocator(listOf(own, File("/data/local/tmp/llm")), checked = PrefsCheckedStore(context))
    }

    val modelDownloader: ModelDownloader by lazy { ModelDownloader(context, modelLocator) }

    /** Gemma (A12): loaded once at dock start on an 8 GB phone with a pinned model file; else fixed phrases only. */
    val llm: LlmEngine by lazy {
        val ram = context.getSystemService(ActivityManager::class.java)?.let { am ->
            ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.totalMem
        } ?: 0L
        LlmEngine(
            LiteRtRuntime(context.cacheDir.path), ram, thermal::hot, SystemClock::elapsedRealtime,
            headroom = thermal::headroom, log = { Log.i("Model", it) },
        )
    }

    /** The model's file copy or download, for the overlay. */
    @Volatile var modelNote: String? = null
        private set
    private var modelJob: Job? = null
    private val watchingDownload = AtomicBoolean(false)

    /** At dock start: find and check the model file (hashed once per file), then load it. */
    fun startModel() {
        if (!llm.allowed || modelJob?.isActive == true) return
        modelJob = appScope.launch(Dispatchers.IO) {
            llm.note("checking the model file (SHA-256; the first time takes a while)")
            when (val r = modelLocator.find()) {
                is ModelLocator.Result.Found -> llm.open(r.file.path)
                is ModelLocator.Result.Missing -> llm.note("no model file: adb push it to ${r.looked.last().parent}, pick it, or download it")
                is ModelLocator.Result.Rejected -> llm.note("model file not used: ${r.why}")
            }
            watchDownload()
        }
    }

    /** Copies a model file the child picked (never the APK's), checks it against the pins, and loads it. */
    fun importModel(uri: Uri) {
        appScope.launch(Dispatchers.IO) {
            val input = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
            if (input == null) {
                modelNote = "couldn't open the picked file"
                return@launch
            }
            val r = modelLocator.import(input) { n -> modelNote = "copying and checking: ${n / 1_000_000} MB" }
            modelNote = when (r) {
                is ModelLocator.Result.Found -> "copied and checked: revision ${r.pin.revision.take(7)}"
                is ModelLocator.Result.Rejected -> "picked file not used: ${r.why}"
                is ModelLocator.Result.Missing -> null
            }
            if (r is ModelLocator.Result.Found) llm.open(r.file.path)
        }
    }

    fun downloadModel(pin: ModelPin) {
        modelNote = modelDownloader.start(pin)
        appScope.launch(Dispatchers.IO) { watchDownload() }
    }

    private suspend fun watchDownload() {
        if (!watchingDownload.compareAndSet(false, true)) return
        try {
            while (true) {
                when (val s = modelDownloader.poll()) {
                    ModelDownloader.State.None -> return
                    is ModelDownloader.State.Running -> modelNote = "download: ${s.text}"
                    is ModelDownloader.State.Failed -> {
                        modelNote = s.text
                        return
                    }
                    is ModelDownloader.State.Done -> {
                        val r = s.result
                        modelNote = when (r) {
                            is ModelLocator.Result.Found -> "downloaded and checked: revision ${r.pin.revision.take(7)}"
                            is ModelLocator.Result.Rejected -> "download not used: ${r.why}"
                            is ModelLocator.Result.Missing -> null
                        }
                        if (r is ModelLocator.Result.Found) llm.open(r.file.path)
                        return
                    }
                }
                delay(5_000)
            }
        } finally {
            watchingDownload.set(false)
        }
    }

    /** At app start: loads the saved queue and starts the drain off the main thread (alerts saved before a restart go out). */
    fun startAlerts() {
        appScope.launch(Dispatchers.IO) { alertSender }
    }

    /**
     * Re-arms a stored off-time when the process starts. Without the exact-alarm grant the alarm lives only as long as
     * the process, and a force stop clears it in either mode, while the stored time (which the dock shows) survives.
     */
    fun rearmOffTime() {
        appScope.launch(Dispatchers.IO) { offTime.rearm() }
    }

    val runner: ActionRunner by lazy {
        val demo = demoMode
        ActionRunner(
            scope = appScope,
            ir = irPort,
            voice = speaker,
            listener = listener,
            grammar = grammar,
            planner = llm,   // ready only once a pinned model file has loaded (A12)
            beeps = beepSource,
            // The virtual AC has no display to film; a hot phone or chup (face down) leaves the camera off.
            display = if (demo) null else HotGatedDisplay(displayReader) { thermal.hot() || chup.on.value },
            alerts = alertQueue,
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
            sendAlert = { alertSender.trySend(it) },
            soundLevel = ::tvSound,
            chup = { chup.on.value },
            bedtimeTile = { dockPrefs.bedtimeTile() },
        )
    }

    private companion object {
        /** The restore window's upper bound: recovery closes it by 6:03 (C12), this only guards against a stuck window. */
        const val RESTORE_WINDOW_MS = 370_000L
        const val KEY_DEMO = "demo_on"
        const val KEY_IR_LAG = "ir_return_lag_ns"
        const val KEY_IR_CAP = "ir_cap_us"
    }
}
