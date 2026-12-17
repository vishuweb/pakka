package app.pakka.dock

import android.annotation.SuppressLint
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
import androidx.compose.runtime.collectAsState
import app.pakka.PakkaApp
import app.pakka.core.input.DockPhase
import app.pakka.core.input.TapGate
import app.pakka.input.KeyRouter
import app.pakka.ui.dock.DockScreen
import app.pakka.ui.dock.DockUiState
import app.pakka.ui.dock.StatesGallery
import app.pakka.ui.theme.DayDock

/**
 * The dock window: landscape, kept on, immersive, true black. The runner (A8) drives the state;
 * until then it shows the idle day state. Debug builds open the states gallery with
 * `adb shell am start -n app.pakka/.dock.DockActivity --ez gallery true`.
 */
class DockActivity : ComponentActivity() {
    /** The runner (A8) supplies the phase and takes the actions; until then taps are only logged. */
    private val router = KeyRouter(
        gate = TapGate(),
        phase = { DockPhase.IDLE },
        onAction = { Log.i(TAG, "tap: $it") },
        now = { SystemClock.elapsedRealtime() },
    )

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
        val container = (application as PakkaApp).container
        val demo = container.demoMode
        setContent {
            val demoAc = if (demo) container.virtualAc.state.collectAsState().value else null
            if (gallery) StatesGallery()
            else DockScreen(DockUiState.IdleDay(null), night = false, receipt = null, onTalkAreaTap = { router.onTalkArea() }, demoAc = demoAc)
        }
    }

    private companion object {
        const val TAG = "Dock"
    }
}
