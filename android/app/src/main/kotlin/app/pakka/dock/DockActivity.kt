package app.pakka.dock

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.content.pm.ApplicationInfo
import android.os.Bundle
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
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.compose.runtime.collectAsState
import app.pakka.PakkaApp
import app.pakka.core.input.TapGate
import app.pakka.input.KeyRouter
import app.pakka.ui.dock.DockScreen
import app.pakka.ui.dock.StatesGallery
import app.pakka.ui.theme.DayDock

/**
 * The dock window: landscape, kept on, immersive, true black. The action runner drives the state. Debug builds open the states gallery with
 * `adb shell am start -n app.pakka/.dock.DockActivity --ez gallery true`.
 */
class DockActivity : ComponentActivity() {
    private val container get() = (application as PakkaApp).container

    private val vm: DockViewModel by lazy {
        ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = DockViewModel(container.runner) as T
            },
        )[DockViewModel::class.java]
    }

    /** The runner supplies the phase (what a tap means) and takes the actions. */
    private val router = KeyRouter(
        gate = TapGate(),
        phase = { vm.phase },
        onAction = { Log.i(TAG, "tap: $it"); vm.onTapAction(it) },
        now = { SystemClock.elapsedRealtime() },
    )

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        Log.i(TAG, "microphone permission: $granted")
    }

    // Overriding the platform Activity.dispatchKeyEvent is public API; lint flags the androidx.core override.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        router.onKey(event.keyCode, event.action, event.repeatCount) || super.dispatchKeyEvent(event)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Targeting 36, predictive back may never reach dispatchKeyEvent: swallow it here too.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = Unit
        })
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply {
            screenBrightness = DayDock.brightness
            preferredRefreshRate = 60f
        }
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val debuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val gallery = debuggable && intent.getBooleanExtra("gallery", false)
        // The setup wizard (A16) asks with an explanation; until then the dock asks once.
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
        val demo = container.demoMode
        setContent {
            if (gallery) {
                StatesGallery()
            } else {
                val ui by vm.ui.collectAsState()
                val night by vm.night.collectAsState()
                val receipt by vm.receipt.collectAsState()
                val demoAc = if (demo) container.virtualAc.state.collectAsState().value else null
                DockScreen(ui, night = night, receipt = receipt, onTalkAreaTap = { router.onTalkArea() }, demoAc = demoAc)
            }
        }
    }

    private companion object {
        const val TAG = "Dock"
    }
}
