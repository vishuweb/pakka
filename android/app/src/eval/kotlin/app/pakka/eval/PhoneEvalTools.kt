package app.pakka.eval

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import app.pakka.AppContainer
import app.pakka.audio.MicPurpose
import app.pakka.core.audio.dsp.LevelMeter
import app.pakka.core.audio.dsp.ToneOnsetDetector
import app.pakka.core.input.DockPhase
import app.pakka.core.input.TapAction
import app.pakka.core.ir.tv.TvEncoders
import app.pakka.core.model.AcField
import app.pakka.core.model.AcState
import app.pakka.core.nlu.PlanContext
import app.pakka.dock.ActionRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A18 on the phone (eval build only): the tool test set (Step 4), the battery run (Step 1), the TV reach, a quiet-room
 * false-beep run and the session's beep and placement counts (Step 2). One runs at a time; every result goes to
 * `files/eval/` with a header naming the phone and the build.
 */
class PhoneEvalTools(private val c: AppContainer) : EvalTools {
    private val ctx: Context = c.context
    private val dir = ctx.getExternalFilesDir("eval") ?: File(ctx.filesDir, "eval")
    private val tvs = TvEncoders.all.map { it.id }

    @Volatile private var job: Job? = null
    @Volatile private var state = "idle · put toolset.tsv in ${dir.path} for the tool test set"

    override val actions: List<String> =
        listOf("Tool test set", "Battery run (~70 min, unplugged)") +
            tvs.flatMap { listOf("TV reach $it 1 m", "TV reach $it 3 m") } +
            listOf("Quiet room 5 min", "Session counts")

    override fun status(): String = state

    override fun run(i: Int) {
        if (job?.isActive == true) {
            state = "busy: wait for the current run to finish"
            return
        }
        val tvActions = tvs.size * 2
        job = c.appScope.launch(Dispatchers.Default) {
            try {
                when {
                    i == 0 -> toolSet()
                    i == 1 -> battery()
                    i in 2 until 2 + tvActions -> tvReach(tvs[(i - 2) / 2], if ((i - 2) % 2 == 0) "1 m" else "3 m")
                    i == 2 + tvActions -> quietRoom()
                    else -> sessionCounts()
                }
            } catch (e: Exception) {
                state = "failed: ${e.javaClass.simpleName}: ${e.message}"
            }
        }
    }

    private fun header(what: String): String {
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull()
        return "$what · ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} · Pakka $version (${ctx.packageName}) · " +
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    }

    private fun stamp() = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))

    private fun write(name: String, text: String): File {
        dir.mkdirs()
        return File(dir, name).also { it.writeText(text) }
    }

    private suspend fun toolSet() {
        val input = File(dir, "toolset.tsv")
        if (!input.isFile) {
            state = "no ${input.path}: write the 60 utterances (id, group, utterance, expected calls; tab-separated)"
            return
        }
        if (!c.llm.ready()) {
            state = "the model isn't loaded: ${c.llm.status.value}"
            return
        }
        val cases = ToolSetFile.parse(input.readText())
        val now = LocalTime.now()
        val pc = PlanContext(AcState.COMFORT, AcState.COMFORT, System.currentTimeMillis(), now, night = false, acSupports = AcField.entries.toSet())
        val line = "ac=on ${AcState.COMFORT.mode} ${AcState.COMFORT.tempC}; time=${now.withSecond(0).withNano(0)}; night=false"
        val results = ToolSetRunner(c.llm, pc, line).run(cases) { n -> state = "tool test set: $n/${cases.size}" }
        val s = stamp()
        write("toolset-$s.csv", ToolSetReport.csv(results))
        val summary = ToolSetReport.summary(results, header("Tool test set (typed text, STATE \"$line\")"))
        write("toolset-$s.txt", summary)
        state = "done: " + summary.lines()[1] + " · ${dir.path}/toolset-$s.*"
    }

    private suspend fun battery() {
        if (!c.llm.ready()) {
            state = "the battery run's actions are typed commands through the model: load the model first"
            return
        }
        val bm = ctx.getSystemService(BatteryManager::class.java)
        val probe = BatteryProbe {
            val sticky = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            BatterySample(
                tMs = SystemClock.elapsedRealtime(),
                currentUa = bm?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)?.takeIf { it != Long.MIN_VALUE },
                voltageMv = sticky?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it > 0 },
                chargeUah = bm?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)?.takeIf { it != Long.MIN_VALUE && it > 0 },
                tempDeciC = sticky?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE },
                plugged = (sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0,
            )
        }
        val runner = BatteryRunner(
            probe = probe,
            action = { n -> typedCommand(if (n % 2 == 0) "25 kar do" else "26 kar do") },
            clock = SystemClock::elapsedRealtime,
            onBlock = { state = "battery run: $it" },
        )
        val report = runner.run()
        val s = stamp()
        write("battery-$s.csv", report.csv())
        val summary = report.summary(header("Battery run (typed commands through the model, auto yes; 6 pairs × 5 min)"))
        write("battery-$s.txt", summary)
        state = "done: " + summary.lines().drop(1).first { it.startsWith("J/action") || it.startsWith("INVALID") } + " · ${dir.path}/battery-$s.*"
    }

    /** One typed command, the yes given automatically: ms from submit to the result, or null if it never reached the yes. */
    private suspend fun typedCommand(text: String): Long? {
        val r = c.runner
        val t0 = SystemClock.elapsedRealtime()
        r.submit(ActionRequest.Typed(text))
        return withTimeoutOrNull(30_000) {
            r.phase.first { it != DockPhase.IDLE }
            // A press counts as yes only once the read-back has been said (D2).
            if (r.phase.first { it == DockPhase.ASKING || it == DockPhase.IDLE } == DockPhase.IDLE) return@withTimeoutOrNull null
            r.taps.emit(TapAction.YES)
            r.phase.first { it == DockPhase.RESULT || it == DockPhase.IDLE }
            SystemClock.elapsedRealtime() - t0
        }
    }

    private suspend fun level(ms: Long): Double = c.hub.window(ms, MicPurpose.CALIBRATION) { frames ->
        val m = LevelMeter()
        withTimeoutOrNull(ms + 500) { frames.collect { m.feed(it) } }
        m.dbfs()
    }

    private suspend fun tvReach(tv: String, distance: String) {
        val frame = TvEncoders.byId(tv).power(null)
        val reach = TvReach(
            send = { withContext(Dispatchers.IO) { IrBench(c.irHal).run("$tv power", frame, 1, gapMs = 0).errors == 0 } },
            level = ::level,
        )
        val tries = reach.run(20) { n -> state = "TV reach $tv $distance: $n/20" }
        val line = TvReach.summary(tries, "$tv $distance")
        dir.mkdirs()
        File(dir, "bench.txt").appendText(header("TV reach") + "\n" + line + "\n\n")
        state = "done: $line"
    }

    private suspend fun quietRoom() {
        state = "quiet room: listening for 5 min (no AC commands, no talking)"
        val r = QuietRoom(listen = { ms ->
            c.hub.window(ms, MicPurpose.CALIBRATION) { frames ->
                val d = ToneOnsetDetector()
                var n = 0
                withTimeoutOrNull(ms + 500) { frames.collect { n += d.feed(it).size } }
                n + d.flush().size
            }
        }).run(minutes = 5)
        dir.mkdirs()
        File(dir, "bench.txt").appendText(header("Quiet room") + "\n" + r + "\n\n")
        state = "done: $r"
    }

    private fun sessionCounts() {
        val lines = c.traceFile.files().reversed().flatMap { it.readLines() }
        val s = SessionCounts.of(lines)
        dir.mkdirs()
        File(dir, "bench.txt").appendText(header("Session counts (trace)") + "\n" + s.summary() + "\n\n")
        state = String.format(Locale.ROOT, "done: %s", s.summary())
    }
}
