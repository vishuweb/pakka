package app.pakka.eval

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.pakka.core.ir.Encoders
import app.pakka.core.ir.IrPattern
import app.pakka.core.ir.tv.TvEncoders
import app.pakka.core.model.AcState
import app.pakka.ir.IrCap
import app.pakka.ui.theme.PakkaButton
import app.pakka.ui.theme.PakkaChipRow
import app.pakka.ui.theme.PakkaScreen
import app.pakka.ui.theme.PakkaText
import app.pakka.ui.theme.PakkaTheme
import app.pakka.ui.theme.SetupColors
import java.util.Locale
import kotlinx.coroutines.launch

/** What the bench shows about the emitter and the port's settings. */
data class IrInfo(
    val hasEmitter: Boolean,
    val carriers: List<IntRange>,
    val kernel: String,
    val capUs: Long,
    val capInferred: Boolean,
    val returnLagNs: Long?,
)

/** A frame the bench can send: every AC family's 26 °C cool frame, and the TVs' power toggle. */
data class BenchFrame(val label: String, val pattern: IrPattern)

val BENCH_FRAMES: List<BenchFrame> by lazy {
    Encoders.all.map { BenchFrame("${it.id} 26 cool", it.encode(AcState.COMFORT)) } +
        TvEncoders.all.map { BenchFrame("${it.id} power", it.power(null)) }
}

/**
 * A4 Steps 2–3, from the debug overlay. Sends one frame N times and shows the return lag per send and its median,
 * which can be kept as the port's lag. Each run writes one `ir_bench` line to the trace. The longest frame is set
 * here when the AC session shows the inferred one is wrong (TEST_PLAN D3).
 */
@Composable
fun IrBenchScreen(
    info: IrInfo,
    run: suspend (BenchFrame, Int) -> IrBench.Result,
    onKeepLag: (Long) -> Unit,
    onCap: (Long?) -> Unit,
    onClose: () -> Unit,
) {
    val c = SetupColors
    var frame by remember { mutableIntStateOf(0) }
    var count by remember { mutableIntStateOf(1) }
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<IrBench.Result?>(null) }
    val scope = rememberCoroutineScope()
    val chosen = BENCH_FRAMES[frame]

    PakkaScreen("IR bench", onBack = onClose, backEnabled = !running, spacing = 10.dp) {
        val t = MaterialTheme.typography
        Text(
            "IR emitter: ${if (info.hasEmitter) "yes" else "no"} · carriers: " +
                (info.carriers.takeIf { it.isNotEmpty() }?.joinToString { "${it.first / 1000}–${it.last / 1000} kHz" } ?: "none reported"),
            t.bodyMedium,
        )
        Text("Kernel ${info.kernel.ifEmpty { "unknown" }}", t.bodySmall, color = c.inkSoft)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text("Longest frame: ${info.capUs / 1000} ms (${if (info.capInferred) "inferred from the kernel" else "set by hand"})", t.bodyMedium)
            Tonal("500 ms") { onCap(IrCap.LIRC_OLD_US) }
            Tonal("1 s") { onCap(IrCap.LIRC_NEW_US) }
            Tonal("Inferred") { onCap(null) }
        }
        Text("A change to the longest frame applies after a restart.", t.bodySmall, color = c.inkSoft)
        Text("Return lag: ${info.returnLagNs?.let { ms(it) + " ms (measured)" } ?: "not measured: a frame's end is taken as the call's return"}", t.bodyMedium)

        Text("Frame", t.titleMedium)
        Chips(BENCH_FRAMES.map { it.label }, frame) { frame = it; result = null }
        Text("${chosen.pattern.timingsUs.size} entries, ${ms(chosen.pattern.durationUs * 1_000)} ms at ${chosen.pattern.carrierHz / 1000} kHz", t.bodySmall, color = c.inkSoft)
        Text("Times", t.titleMedium)
        Chips(listOf("1", "5", "20"), listOf(1, 5, 20).indexOf(count)) { count = listOf(1, 5, 20)[it] }
        Text("For the 20-frame lag test, point the phone away from the AC and the TV: an AC frame turns the AC on at 26, and a TV frame toggles the TV.", t.bodySmall, color = c.inkSoft)
        Tonal(if (running) "Sending…" else "Send", enabled = info.hasEmitter && !running) {
            running = true
            scope.launch {
                result = runCatching { run(chosen, count) }.getOrNull()
                running = false
            }
        }
        result?.let { r ->
            val lags = r.lagsNs
            Text(
                "${r.sends.size - r.errors} of ${r.sends.size} sent" +
                    (if (r.errors > 0) ", errors: ${r.sends.mapNotNull { it.error }.distinct().joinToString()}" else ""),
                t.titleMedium, if (r.errors == 0) c.pass else c.fault,
            )
            if (lags.isNotEmpty()) {
                Text("Return lag: median ${ms(r.medianLagNs!!)} ms, ${ms(lags.min())}–${ms(lags.max())} ms", t.bodyMedium)
                Text(lags.joinToString(" ") { ms(it) }, t.bodySmall, color = c.inkSoft)
                Tonal("Keep ${ms(r.medianLagNs!!)} ms as the return lag") { onKeepLag(r.medianLagNs!!) }
            }
        }
    }
}

private fun ms(ns: Long) = String.format(Locale.ROOT, "%.1f", ns / 1e6)

@Composable
private fun Chips(labels: List<String>, selected: Int, onPick: (Int) -> Unit) = PakkaChipRow(labels, selected, onPick = onPick)

@Composable
private fun Text(text: String, style: TextStyle = MaterialTheme.typography.bodyLarge, color: Color = SetupColors.ink) = PakkaText(text, style, color)

@Composable
private fun Tonal(label: String, enabled: Boolean = true, onClick: () -> Unit) = PakkaButton(label, enabled, onClick = onClick)

@Preview(widthDp = 720, heightDp = 340)
@Composable
private fun IrBenchPreview() {
    PakkaTheme {
        IrBenchScreen(
            IrInfo(true, listOf(30_000..60_000), "6.6.30-android15-8", 500_000, capInferred = true, returnLagNs = null),
            run = { f, n -> IrBench.Result(f.label, f.pattern.durationUs, emptyList()) }, onKeepLag = {}, onCap = {}, onClose = {},
        )
    }
}
