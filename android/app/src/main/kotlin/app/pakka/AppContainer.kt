package app.pakka

import android.content.Context
import android.hardware.ConsumerIrManager
import app.pakka.core.ir.Encoders
import app.pakka.demo.DemoIrPort
import app.pakka.demo.DemoMode
import app.pakka.demo.ToneBeeper
import app.pakka.demo.VirtualAc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Hand-written dependency container. Later tasks add the IR port, audio hub, runner and stores. */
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

    val demoMode: Boolean get() = DemoMode.on(hasIrEmitter, demoSwitchedOn)

    val virtualAc: VirtualAc by lazy {
        VirtualAc(Encoders.byId(VirtualAc.DEFAULT_FAMILY), appScope, clock = System::nanoTime, play = ToneBeeper::play)
    }

    val demoPort: DemoIrPort by lazy { DemoIrPort(virtualAc) }

    private companion object {
        const val KEY_DEMO = "demo_on"
    }
}
