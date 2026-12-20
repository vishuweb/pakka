package app.pakka.dock

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import app.pakka.BuildConfig
import app.pakka.PakkaApp
import app.pakka.alerts.HomeLabel
import app.pakka.camera.CropSetup
import app.pakka.camera.DisplayCamera
import app.pakka.camera.settings
import app.pakka.core.input.DockPhase
import app.pakka.core.input.TapGate
import app.pakka.core.ir.Encoders
import app.pakka.core.ir.fan.FanEncoders
import app.pakka.core.ir.tv.TvEncoders
import app.pakka.demo.VirtualAc
import app.pakka.eval.IrBench
import app.pakka.eval.IrBenchScreen
import app.pakka.eval.IrInfo
import app.pakka.input.KeyRouter
import app.pakka.llm.ModelPins
import app.pakka.pairing.BeepCalibration
import app.pakka.settings.DevOptions
import app.pakka.settings.SettingsCopy
import app.pakka.settings.SettingsStatus
import app.pakka.setup.FinishLater
import app.pakka.setup.LaterItem
import app.pakka.setup.SetupBar
import app.pakka.setup.SetupCopy
import app.pakka.setup.SetupFlow
import app.pakka.setup.SetupStep
import app.pakka.setup.TryOutcome
import app.pakka.ui.debug.DebugInfo
import app.pakka.ui.debug.DebugOverlay
import app.pakka.ui.debug.acAlertLine
import app.pakka.ui.dock.DockScreen
import app.pakka.ui.dock.StatesGallery
import app.pakka.ui.settings.SettingsScreen
import app.pakka.ui.settings.SettingsView
import app.pakka.ui.setup.AboutScreen
import app.pakka.ui.setup.AlertsView
import app.pakka.ui.setup.ConsentScreen
import app.pakka.ui.setup.CropScreen
import app.pakka.ui.setup.DeviceSetup
import app.pakka.ui.setup.DeviceSetupActions
import app.pakka.ui.setup.DevicesScreen
import app.pakka.ui.setup.DrillScreen
import app.pakka.ui.setup.LocalMicOpen
import app.pakka.ui.setup.MicDisclosure
import app.pakka.ui.setup.PairingScreen
import app.pakka.ui.setup.SetupWizard
import app.pakka.ui.setup.whoSaysHaan
import app.pakka.ui.theme.DayDock
import app.pakka.ui.theme.NightDock
import app.pakka.ui.theme.PakkaTheme
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The dock window: follows the phone's rotation (portrait or landscape, D-30), kept on, immersive, true black. The action runner drives the state. Holding
 * a top corner of the dock for 3 s opens Settings (O1, O2), the family's list; from there Developer (FR-UI-3: traces and test tools) opens in debug and eval
 * builds, and in a release build after 7 taps on Version. Debug builds open the states gallery with
 * `adb shell am start -n app.pakka/.dock.DockActivity --ez gallery true`.
 */
class DockActivity : ComponentActivity() {
    private val container get() = (application as PakkaApp).container

    private val vm: DockViewModel by lazy {
        ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    DockViewModel(container.runner, onPress = { container.powerRestore.tap() }, chup = container.chup.on) as T
            },
        )[DockViewModel::class.java]
    }

    /** True while the dock itself is on screen: Back is consumed there and passed to every other screen (G6). */
    @Volatile private var dockShown = false

    /** The runner supplies the phase (what a tap means) and takes the actions. */
    private val router = KeyRouter(
        gate = TapGate(),
        phase = { vm.phase },
        onAction = { Log.i(TAG, "tap: $it"); vm.onTapAction(it) },
        now = { SystemClock.elapsedRealtime() },
        passBack = { !dockShown },
        onPick = { Log.i(TAG, "pick: $it"); vm.onPick(it) },
        onBedtime = { Log.i(TAG, "tap: bedtime tile"); vm.onBedtime() },
        onBack = { Log.i(TAG, "back: ${vm.back()}") },
        onSeen = { vm.seen() },
    )

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        Log.i(TAG, "microphone permission: $granted")
        micGranted.value = granted
        micAnswers.intValue++
    }
    private val micGranted = mutableStateOf(false)
    private val micAnswers = mutableIntStateOf(0)

    /** The back camera for the AC display (A11); the reader starts it at a tap once a crop is set up. */
    private val displayCamera by lazy { DisplayCamera(this, this) }

    // configChanges keeps the activity on rotation; the display camera has to be told (the crop screen's picture).
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        display?.rotation?.let(displayCamera::setRotation)
    }

    private val cameraGranted = mutableStateOf(false)

    /** A12 Step 2: a model file the child downloaded from the README link (the picker path of NFR-11). */
    private val pickModel = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { container.importModel(it) }
    }

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        Log.i(TAG, "camera permission: $granted")
        cameraGranted.value = granted
    }

    override fun onDestroy() {
        container.displayReader.detach(displayCamera)
        displayCamera.close()
        super.onDestroy()
    }

    // Overriding the platform Activity.dispatchKeyEvent is public API; lint flags the androidx.core override.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        router.onKey(event.keyCode, event.action, event.repeatCount) || super.dispatchKeyEvent(event)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The fallback for Back where there is nowhere to go back to (the dock, the opening setup page, the start-up mic
        // page, the states gallery): it does nothing, so Back never leaves the app. Targeting 36, predictive back may
        // never reach dispatchKeyEvent, so the dock relies on this too. A screen with a back arrow answers Back through
        // its own BackHandler (PakkaScreen), which is registered later and so takes precedence over this one.
        // On the dock itself Back (the gesture, which skips dispatchKeyEvent) does what the Back key does there.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (dockShown) Log.i(TAG, "back: ${vm.back()}")
            }
        })
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply {
            screenBrightness = DayDock.brightness
            preferredRefreshRate = 60f
        }
        val debuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val gallery = debuggable && intent.getBooleanExtra("gallery", false)
        // A16: the microphone is asked for only from its disclosure (FR-PRIV-5), in the setup wizard or alone after it.
        micGranted.value = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        // A10: the dock service and the power watcher (started here too, in case the service is refused).
        runCatching { startService(Intent(this, DockService::class.java)) }.onFailure { Log.w(TAG, "dock service not started", it) }
        container.powerWatcher.start()
        container.chup.start()   // A17: face down turns the mic and camera off (FR-PRIV-4)
        val demo = container.demoMode
        cameraGranted.value = displayCamera.hasPermission()
        container.startModel()
        container.displayReader.calibration?.let { displayCamera.configure(it.settings()) }
        container.displayReader.attach(displayCamera)
        setContent {
            PakkaTheme {
                // P1-15: setup screens buzz only while no mic window is open.
                CompositionLocalProvider(LocalMicOpen provides { container.hub.openWindows > 0 }) {
                    // Settings stays open under its sub-screens, so closing one returns to it; Developer sits above it.
                    var settingsOpen by remember { mutableStateOf(false) }
                    var developerOpen by remember { mutableStateOf(false) }
                    var settings by remember { mutableStateOf(settingsView()) }
                    var pairingOpen by remember { mutableStateOf(false) }
                    var benchOpen by remember { mutableStateOf(false) }
                    var alertsOpen by remember { mutableStateOf(false) }
                    var cropOpen by remember { mutableStateOf(false) }
                    var drillOpen by remember { mutableStateOf(false) }
                    var testSetOn by remember { mutableStateOf(container.testSet?.on() == true) }
                    var start by remember { mutableStateOf(SetupFlow.start(container.setup.done(), micGranted.value)) }
                    var setupStep by rememberSaveable { mutableStateOf(SetupStep.ABOUT) }
                    var devices by remember { mutableStateOf(deviceSetup()) }
                    var devicesOpen by remember { mutableStateOf(false) }
                    var aboutOpen by remember { mutableStateOf(false) }
                    // S3: what is left of the setup, for Settings' card and the finish page's tiles.
                    var later by remember { mutableStateOf(FinishLater.left(container.laterFacts())) }
                    // S8: what the try on the wizard's TRY page showed; cleared by 'Set up again'.
                    var tried by remember { mutableStateOf<TryOutcome?>(null) }
                    var alertsView by remember { mutableStateOf<AlertsView?>(null) }
                    var irInfo by remember { mutableStateOf(irInfo()) }
                    var galleryOpen by remember { mutableStateOf(gallery) }
                    var traces by remember { mutableStateOf(emptyList<String>()) }
                    var info by remember { mutableStateOf(debugInfo()) }
                    // D9: the idle dock shows pairing or device changes as soon as a screen closes.
                    val refresh = {
                        traces = container.traceFile.recent()
                        info = debugInfo()
                        settings = settingsView()
                        later = FinishLater.left(container.laterFacts())
                        container.runner.refreshIdle()
                    }
                    val deviceActions = remember {
                        object : DeviceSetupActions {
                            val store = container.devices
                            override fun pickTv(id: String?) { store.setTv(id); devices = deviceSetup() }
                            override fun pickStb(id: String?) { store.setStb(id); devices = deviceSetup() }
                            override fun pickFan(id: String?) { store.setFan(id); devices = deviceSetup() }
                            override fun favourite(slot: Int, digits: String?) { store.setFavourite(slot, digits); devices = deviceSetup() }
                            override fun test(device: TestDevice) = container.runner.submit(ActionRequest.DeviceTest(device))
                            override fun tested(device: TestDevice, ok: Boolean) {
                                when (device) {
                                    TestDevice.TV -> store.setTvTested(ok)
                                    TestDevice.STB -> store.setStbTested(ok)
                                    TestDevice.FAN -> store.setFanTested(ok)
                                }
                                devices = deviceSetup()
                            }
                            override fun fanBeeps(beeps: Boolean) { store.setFanBeeps(beeps); devices = deviceSetup() }
                        }
                    }
                    // S3: each later item opens the screen that sets it up; closing it refreshes what is left.
                    val openLater: (LaterItem) -> Unit = { item ->
                        when (item) {
                            LaterItem.AC -> pairingOpen = true
                            LaterItem.DEVICES -> devicesOpen = true
                            LaterItem.DISPLAY -> cropOpen = true
                            LaterItem.ALERTS -> { alertsView = alertsView(); alertsOpen = true }
                            LaterItem.POWER_CUT -> drillOpen = true
                        }
                    }
                    when {
                        galleryOpen -> Box {
                            StatesGallery()
                            if (!gallery) {
                                BasicText(
                                    "Close", Modifier.align(Alignment.TopEnd).background(Color.White).clickable { galleryOpen = false }.padding(12.dp),
                                )
                            }
                        }
                        benchOpen -> IrBenchScreen(
                            irInfo,
                            run = { f, n ->
                                val r = withContext(Dispatchers.IO) { IrBench(container.irHal).run(f.label, f.pattern, n) }
                                container.traceFile.write(r.traceLine(System.currentTimeMillis()))
                                r
                            },
                            onKeepLag = { container.keepIrLag(it); irInfo = irInfo() },
                            onCap = { container.setIrCap(it); irInfo = irInfo() },
                            onClose = { benchOpen = false; refresh() },
                        )
                        drillOpen -> {
                            val state by container.powerRestore.drillState.collectAsState()
                            val scope = rememberCoroutineScope()
                            DrillScreen(
                                passed = state.let { container.powerDrill.passed() }, state = state,
                                onStart = { scope.launch { runCatching { container.powerRestore.drill() } } },
                                onClose = { container.powerRestore.stopDrill(); drillOpen = false; refresh() },
                            )
                        }
                        cropOpen -> {
                            val setup = remember { CropSetup(displayCamera, container.displayReader) }
                            var status by remember { mutableStateOf(container.displayReader.displayCheck()) }
                            CropScreen(
                                hasPermission = cameraGranted.value, status = status,
                                setUp = container.displayReader.calibration != null,
                                onAskPermission = { askCamera.launch(Manifest.permission.CAMERA) },
                                picture = { z -> setup.picture(z) },
                                check = { snap, quad, shown -> setup.check(snap, quad, shown) },
                                onSave = { setup.save(it); status = container.displayReader.displayCheck() },
                                onForget = { container.displayReader.forget(); status = container.displayReader.displayCheck() },
                                onClose = { setup.close(); cropOpen = false; refresh() },
                            )
                        }
                        alertsOpen -> alertsView?.let { v ->
                            val reload: suspend () -> Unit = { alertsView = withContext(Dispatchers.IO) { alertsView() } }
                            ConsentScreen(
                                v,
                                onRegister = { label -> container.registerHome(label).also { reload() } },
                                onAllowed = { types -> container.setAllowed(types).also { reload() } },
                                onOff = { container.alertsOff().also { reload() } },
                                onClose = { alertsOpen = false; refresh() },
                                defaultLabel = container.setup.profile()?.label ?: HomeLabel.MAA,
                            )
                        }
                        aboutOpen -> AboutScreen(onClose = { aboutOpen = false })
                        devicesOpen -> DevicesScreen(devices, deviceActions) { devicesOpen = false; refresh() }
                        pairingOpen -> {
                            val progress by container.pairing.progress.collectAsState()
                            PairingScreen(
                                progress, demo = demo, canSend = container.canSend,
                                onCalibrate = { BeepCalibration.record(container.hub) },
                                onStart = { brand, on, set -> container.startPairing(brand, on, set) },
                                onCheckAgain = { on -> container.runner.submit(ActionRequest.CheckPlacement(on)) },
                                onStop = { container.pairing.stop() },
                                onClose = { pairingOpen = false; refresh() },
                                // P1: from Settings the result's button closes back to it; in the wizard it moves on.
                                doneLabel = if (settingsOpen) "Done" else "Next",
                                // S2: in the first run, pairing is part 4 of 4.
                                stepBar = if (!settingsOpen && start == SetupFlow.Start.WIZARD) SetupBar.of(SetupStep.AC) else null,
                            )
                        }
                        developerOpen -> DebugOverlay(
                            traces, info,
                            onDemo = { container.demoSwitchedOn = it; refresh() },
                            onGallery = { galleryOpen = true },
                            onExport = ::exportTrace,
                            onBench = { irInfo = irInfo(); benchOpen = true },
                            onForce = { container.forceFamily(it); window.decorView.postDelayed({ refresh() }, 300) },
                            onTestSet = { on ->
                                container.testSet?.let { if (on) it.switchOn() else it.switchOff() }
                                testSetOn = container.testSet?.on() == true
                                refresh()
                            },
                            evalActions = container.evalTools?.actions.orEmpty(),
                            onEval = { i -> container.evalTools?.run(i); window.decorView.postDelayed({ refresh() }, 300) },
                            onTyped = { text ->
                                if (text.isNotBlank()) {
                                    container.runner.submit(ActionRequest.Typed(text))
                                    developerOpen = false
                                    settingsOpen = false
                                }
                            },
                            onPickModel = { pickModel.launch(arrayOf("*/*")) },
                            revisions = ModelPins.ALL.map { it.revision.take(7) },
                            onDownload = { i -> container.downloadModel(ModelPins.ALL[i]); refresh() },
                            families = FORCEABLE,
                            tvs = TvEncoders.all.map { it.id },
                            fans = FanEncoders.all.map { it.id },
                            onTv = { container.devices.setTv(it); devices = deviceSetup(); refresh() },
                            onFan = { container.devices.setFan(it); devices = deviceSetup(); refresh() },
                            onUnplug = { container.virtualAc.unplug(it); refresh() },
                            onRefresh = refresh,
                            onRelay = { u, b -> container.setRelay(u, b).also { refresh() } },
                            onHide = if (BuildConfig.BUILD_TYPE == "release") {
                                { container.devOptions.unlocked = false; developerOpen = false; refresh() }
                            } else null,
                            onClose = { developerOpen = false; refresh() },
                        )
                        settingsOpen -> SettingsScreen(
                            settings,
                            onAc = { pairingOpen = true },
                            onAlerts = { alertsView = alertsView(); alertsOpen = true },
                            onDisplay = { cropOpen = true },
                            onPowerCut = { drillOpen = true },
                            onSetupAgain = {
                                container.setup.reset()
                                tried = null
                                later = FinishLater.left(container.laterFacts())
                                setupStep = SetupStep.ABOUT
                                start = SetupFlow.Start.WIZARD
                                settingsOpen = false
                            },
                            onDeveloper = { refresh(); developerOpen = true },
                            onUnlock = { container.devOptions.unlocked = true; settings = settingsView() },
                            onClose = { settingsOpen = false },
                            onBedtime = { on ->
                                container.dockPrefs.setBedtimeTile(on)
                                container.runner.refreshIdle()
                                settings = settingsView()
                            },
                            later = later,
                            onOpenLater = openLater,
                            onSkipLater = { container.setup.skip(it); refresh() },
                            onAbout = { aboutOpen = true },
                        )
                        start == SetupFlow.Start.WIZARD -> {
                            // S8: the TRY page embeds the real dock: same runner, same key router, same yes press.
                            val ui by vm.ui.collectAsState()
                            val night by vm.night.collectAsState()
                            val receipt by vm.receipt.collectAsState()
                            val phase by container.runner.phase.collectAsState()
                            val demoAc = if (demo) container.virtualAc.state.collectAsState().value else null
                            val demoUnplugged = demo && container.virtualAc.unplugged.collectAsState().value
                            LaunchedEffect(ui, setupStep) { if (setupStep == SetupStep.TRY) tried = TryOutcome.next(tried, ui) }
                            SetupWizard(
                                step = setupStep,
                                onStep = {
                                    setupStep = it
                                    // S3: reaching the finish page finishes setup; if the app is killed there, the dock opens next.
                                    if (it == SetupStep.FINISH) container.setup.finish(System.currentTimeMillis())
                                },
                                micGranted = micGranted.value, micAnswers = micAnswers.intValue, profile = container.setup.profile(),
                                onAskMic = { askMic.launch(Manifest.permission.RECORD_AUDIO) },
                                onProfile = { container.setup.save(it) },
                                onPair = { pairingOpen = true },
                                acReady = container.acReady(),
                                acName = container.pairedStore.load()?.id?.let { SetupCopy.acName(it) },
                                demo = demo,
                                later = later,
                                onOpenLater = openLater,
                                tryDock = { m ->
                                    Box(m.clip(MaterialTheme.shapes.extraLarge)) {
                                        DockScreen(
                                            ui, night = night, receipt = receipt, onTalkAreaTap = { router.onTalkArea() },
                                            onTalkAreaDown = { router.onTalkAreaDown() }, onSettingsHold = null, demoAc = demoAc,
                                            demoUnplugged = demoUnplugged, onRetry = { router.onRetry() }, onPick = { router.onPick(it) }, onSayAgain = { router.onSayAgain() }, onChanged = { router.onChanged() },
                                            onBedtimeTap = { router.onTile() },
                                        )
                                    }
                                },
                                tried = tried,
                                tryBackEnabled = phase == DockPhase.IDLE || phase == DockPhase.RESULT || phase == DockPhase.SETUP_NEEDED,
                                onFinish = { start = SetupFlow.Start.DOCK; refresh() },
                            )
                        }
                        start == SetupFlow.Start.MIC_ONLY -> MicDisclosure(
                            micAnswers = micAnswers.intValue,
                            onAskMic = { askMic.launch(Manifest.permission.RECORD_AUDIO) },
                            onDone = { start = SetupFlow.Start.DOCK },
                        )
                        else -> {
                            // Only here is Back consumed by the key router (G6).
                            DisposableEffect(Unit) {
                                dockShown = true
                                onDispose { dockShown = false }
                            }
                            val ui by vm.ui.collectAsState()
                            val night by vm.night.collectAsState()
                            val chupOn by vm.chupOn.collectAsState()
                            // FR-NIGHT-4 and A17 Step 2: the dimmest level at night and in chup (face down, nobody reads it).
                            LaunchedEffect(night, chupOn) {
                                window.attributes = window.attributes.apply {
                                    screenBrightness = if (night || chupOn) NightDock.brightness else DayDock.brightness
                                }
                            }
                            val receipt by vm.receipt.collectAsState()
                            val demoAc = if (demo) container.virtualAc.state.collectAsState().value else null
                            val demoUnplugged = demo && container.virtualAc.unplugged.collectAsState().value
                            val typed by container.runner.typed.collectAsState()
                            val notice = listOfNotNull(
                                "Typed command".takeIf { typed },
                                "Test-set capture on".takeIf { testSetOn },
                            ).joinToString(" · ").ifEmpty { null }
                            DockScreen(
                                ui, night = night, receipt = receipt, onTalkAreaTap = { router.onTalkArea() }, onTalkAreaDown = { router.onTalkAreaDown() },
                                onSettingsHold = { refresh(); settingsOpen = true }, demoAc = demoAc, notice = notice,
                                demoUnplugged = demoUnplugged,
                                onRetry = { router.onRetry() },
                                onPick = { router.onPick(it) },
                                onBedtimeTap = { router.onTile() },
                                onSayAgain = { router.onSayAgain() }, onChanged = { router.onChanged() },
                            )
                        }
                    }
                }
            }
        }
        // After setContent: before the window has its view, Android 16 throws from getInsetsController (found on a realme phone, 19 Dec).
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun deviceSetup() = container.devices.let {
        DeviceSetup(
            tv = it.tv(), tvTested = it.tvTested(), stb = it.stb(), stbTested = it.stbTested(), favourites = it.favourites(),
            fan = it.fan(), fanTested = it.fanTested(), fanBeeps = it.fanBeeps(),
        )
    }

    private fun debugInfo() = DebugInfo(
        devices = "TV ${container.devices.tv() ?: "none"} · fan ${container.devices.fan() ?: "none"}",
        thermalHeadroom = getSystemService(PowerManager::class.java)?.getThermalHeadroom(10),
        demoActive = container.demoMode,
        demoSwitchedOn = container.demoSwitchedOn,
        hasIrEmitter = container.hasIrEmitter,
        offTime = container.offTime.pendingAt()?.let {
            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalTime().withSecond(0).withNano(0).toString() +
                " (${container.offTime.mode?.name?.lowercase()})"
        },
        acFamily = container.pairedStore.load()?.let { p ->
            "${p.id} (" + (if (p.forced) "forced" else "paired, ${p.copies} cop${if (p.copies == 1) "y" else "ies"}") + ")"
        } ?: if (demo()) "${VirtualAc.DEFAULT_FAMILY} (virtual AC default)" else null,
        ir = if (demo()) null else {
            "longest frame ${container.irCapUs / 1000} ms" + (if (container.irCapInferredAtStart) " (inferred)" else "") +
                " · lag " + (container.irReturnLagNs?.let { String.format(Locale.ROOT, "%.1f ms", it / 1e6) } ?: "not measured")
        },
        alerts = container.alertSettings.account()?.let { a ->
            val allowed = container.alertSettings.allowed
            val n = SettingsStatus.sentKinds(allowed)
            val unsent = allowed.size - n
            val waiting = container.alertQueue.snapshot().size
            "${a.label.name} · $n type${if (n == 1) "" else "s"} approved" + (if (unsent > 0) " (+$unsent not sent yet)" else "") +
                (if (waiting > 0) " · $waiting waiting" else "")
        } ?: "off (talking remote only)",
        acAlert = acAlertLine(container.alertSettings.account() != null, container.alertSettings.allowed),
        display = if (demo()) "not used in demo mode (the virtual AC has no display)" else container.displayReader.status() +
            (displayCamera.lastError?.let { " · camera: $it" } ?: "") +
            (displayCamera.frameSize?.let { " · ${it.width}×${it.height}" } ?: ""),
        testSet = container.testSet?.status(),
        eval = container.evalTools?.status(),
        model = container.llm.status.value,
        modelNote = container.modelNote,
        acUnplugged = demo() && container.virtualAc.unplugged.value,
        relayUrl = container.alertSettings.relayUrl,
        relayBot = container.alertSettings.botName,
        relayRegistered = container.alertSettings.account() != null,
        relayBuilt = BuildConfig.RELAY_URL,
        relayBuiltBot = BuildConfig.RELAY_BOT,
        relaySavedUrl = container.alertSettings.savedUrl,
        relaySavedBot = container.alertSettings.savedBot,
    )

    /** O1: what the Settings rows say now. Reads the alert account (a Keystore decrypt) on the main thread, once per open. */
    private fun settingsView(): SettingsView {
        val paired = container.pairedStore.load()
        val account = container.alertSettings.account()
        return SettingsView(
            ac = SettingsStatus.ac(paired?.id, forced = paired?.forced == true, demo = demo()),
            alerts = SettingsStatus.alerts(account?.label?.let(::whoSaysHaan), SettingsStatus.sentKinds(container.alertSettings.allowed)),
            display = SettingsStatus.display(container.displayReader.displayCheck(), demo = demo()),
            powerCut = SettingsStatus.powerCut(container.powerDrill.passed()),
            night = SettingsStatus.night(container.night.start, container.night.end),
            version = BuildConfig.VERSION_NAME,
            developer = DevOptions.visible(BuildConfig.BUILD_TYPE, container.devOptions.unlocked),
            bedtimeOn = container.dockPrefs.bedtimeTile(),
            bedtime = SettingsStatus.bedtime(container.dockPrefs.bedtimeTile(), container.runner.eveningFrom, container.night.start),
            bedtimeDetail = SettingsCopy.bedtimeDetail(container.runner.eveningFrom, container.night.start),
        )
    }

    private fun alertsView(): AlertsView {
        val s = container.alertSettings
        return AlertsView(s.relayUrl, s.botName, s.account(), s.allowed, container.alertQueue.snapshot().size)
    }

    /** The bench's view of the emitter and the port's settings; the longest frame shown is the one saved for next start. */
    private fun irInfo() = IrInfo(
        hasEmitter = container.hasIrEmitter,
        carriers = if (container.hasIrEmitter) container.irHal.carrierRanges() else emptyList(),
        kernel = container.kernel,
        capUs = container.nextIrCapUs,
        capInferred = container.irCapInferred,
        returnLagNs = container.irReturnLagNs,
    )

    private fun demo() = container.demoMode

    /** FR-TRACE-1: the trace files go out only when the child shares them from Developer. */
    private fun exportTrace() {
        val files = container.traceFile.files()
        if (files.isEmpty()) return
        val uris = ArrayList(files.map { FileProvider.getUriForFile(this, "$packageName.trace", it) })
        val send = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("text/plain")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, "Pakka trace"))
    }

    private companion object {
        const val TAG = "Dock"

        /** Families Developer can force: the full-state ones pairing can find too. */
        val FORCEABLE: List<String> = Encoders.sweepable(Long.MAX_VALUE).map { it.id }
    }
}
