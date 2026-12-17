package app.pakka.dock

import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        setContent {
            if (gallery) StatesGallery() else DockScreen(DockUiState.IdleDay(null), night = false, receipt = null, onTalkAreaTap = {})
        }
    }
}
