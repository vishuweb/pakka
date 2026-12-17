package app.pakka.core.audio.dsp

import app.pakka.core.audio.AudioFrame
import app.pakka.core.audio.BeepDetector
import app.pakka.core.audio.BeepEvent
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * Finds beeps of unknown tone (research 03, beep detector steps 1 and 2).
 *
 * Every [hop] samples a [fftN]-point Hann FFT looks at 1–6 kHz. Each bin keeps a noise floor: a running mean of
 * log power over about 1 s, seeded from the first 0.5 s and held still near a tone while it sounds (log power,
 * so a loud click barely moves it). A frame is tonal when the bin that rises most over its floor rises at least
 * [riseDb] and stands [neighbourDb] above the bins 250–500 Hz away. [minTonalFrames] tonal frames at one tone
 * make a sound; its pulses are then timed to about 1 ms from a 5 ms band envelope at the tone (the half-level
 * crossings). Pulses of one tone with gaps of [maxGapMs] or less are one [BeepEvent], given out once the gap
 * has passed or on [flush]. A tone that lasts over 2 s (a whistle, a held note) is not a beep.
 *
 * Times are on the frames' clock: sample i of a frame is at t0Ns + i / sampleRate.
 */
class ToneOnsetDetector(
    val sampleRate: Int = 16_000,
    val fftN: Int = 512,
    val hop: Int = 160,
    val riseDb: Double = 12.0,
    val neighbourDb: Double = 10.0,
    val minTonalFrames: Int = 3,
    val maxGapMs: Int = 300,
) : BeepDetector {
    private val binHz = sampleRate.toDouble() / fftN
    private val kLo = ceil(LO_HZ / binHz).toInt()
    private val kHi = min(floor(HI_HZ / binHz).toInt(), fftN / 2 - 1)
    private val nNear = (NEAR_HZ / binHz).roundToInt()
    private val nFar = (FAR_HZ / binHz).roundToInt()
    private val seedFrames = (SEED_S * sampleRate / hop).roundToInt()
    private val alpha = hop / (FLOOR_S * sampleRate)
    private val riseLn = riseDb / DB_PER_LN
    private val neighbourLn = neighbourDb / DB_PER_LN
    private val minFloorLn: Double
    private val maxTrackFrames = MAX_TRACK_MS.toLong() * sampleRate / (1000L * hop)
    private val envN = sampleRate * ENV_MS / 1000
    private val envStep = max(1, sampleRate / 1000)   // 1 ms
    private val maxGapNs = maxGapMs * 1_000_000L
    private val windowNs = fftN * 1_000_000_000L / sampleRate

    private val fft = Fft(fftN)
    private val win = DoubleArray(fftN) { 0.5 - 0.5 * cos(2 * PI * it / fftN) }
    private val re = DoubleArray(fftN)
    private val im = DoubleArray(fftN)
    private val pw = DoubleArray(fftN / 2 + 1)
    private val logFloor = DoubleArray(fftN / 2 + 1)   // running mean of ln(power) per bin

    private var buf = ShortArray(sampleRate * 2)
    private var bufStart = 0L   // global index of buf[0]
    private var bufLen = 0
    private val anchorAt = ArrayList<Long>()   // global sample index where a frame began
    private val anchorNs = ArrayList<Long>()   // and that frame's t0Ns

    private var nextFrame = 0L
    private var track: Track? = null
    private var pending: MutableList<Pulse>? = null
    private var lastPulseEnd = Double.NEGATIVE_INFINITY   // global sample position where the last timed pulse ended
    private val out = ArrayList<BeepEvent>()

    init {
        require(fftN >= 64 && fftN and (fftN - 1) == 0) { "fftN must be a power of two, at least 64" }
        require(hop in 1..fftN) { "hop must be 1..fftN" }
        require(kLo - nFar >= 1 && kHi + nFar <= fftN / 2) { "1–6 kHz and its neighbours must fit below Nyquist" }
        require(minTonalFrames >= 1 && envN >= 8) { "bad parameters" }
        val a = FULL_SCALE * 10.0.pow(MIN_FLOOR_DBFS / 20)   // a tone this loud fills one bin with (a·N/4)²
        minFloorLn = ln((a * fftN / 4).pow(2))
    }

    override fun feed(frame: AudioFrame): List<BeepEvent> {
        require(frame.sampleRate == sampleRate) { "expected $sampleRate Hz, got ${frame.sampleRate}" }
        append(frame)
        while (nextFrame * hop + fftN <= bufStart + bufLen) {
            step(nextFrame)
            nextFrame++
        }
        return drain()
    }

    override fun flush(): List<BeepEvent> {
        track?.let { finish(it) }
        pending?.let { out += event(it) }
        pending = null
        return drain()
    }

    private fun drain(): List<BeepEvent> = if (out.isEmpty()) emptyList() else ArrayList(out).also { out.clear() }

    private fun append(f: AudioFrame) {
        val n = f.samples.size
        if (n == 0) return
        if (bufLen + n > buf.size) {
            val keepFrom = max(bufStart, (min(nextFrame, track?.firstFrame ?: nextFrame) - KEEP_FRAMES) * hop)
            val drop = (keepFrom - bufStart).toInt()
            if (drop > 0) {
                System.arraycopy(buf, drop, buf, 0, bufLen - drop)
                bufStart += drop
                bufLen -= drop
                while (anchorAt.size >= 2 && anchorAt[1] <= bufStart) {
                    anchorAt.removeAt(0)
                    anchorNs.removeAt(0)
                }
            }
            if (bufLen + n > buf.size) buf = buf.copyOf(max(buf.size * 2, bufLen + n))
        }
        anchorAt += bufStart + bufLen
        anchorNs += f.t0Ns
        System.arraycopy(f.samples, 0, buf, bufLen, n)
        bufLen += n
    }

    /** Time of a (fractional) global sample position, from the frame that holds it. */
    private fun timeNs(pos: Double): Long {
        var i = anchorAt.size - 1
        while (i > 0 && anchorAt[i] > pos) i--
        return anchorNs[i] + ((pos - anchorAt[i]) * 1e9 / sampleRate).roundToLong()
    }

    private fun step(j: Long) {
        val off = (j * hop - bufStart).toInt()
        for (i in 0 until fftN) {
            re[i] = buf[off + i] * win[i]
            im[i] = 0.0
        }
        fft.transform(re, im)
        for (k in pw.indices) pw[k] = re[k] * re[k] + im[k] * im[k]

        if (j < seedFrames) {
            for (k in kLo..kHi) logFloor[k] += (ln(pw[k] + TINY) - logFloor[k]) / (j + 1)
            return
        }

        val peak = tonalPeak()
        var used = false
        track?.let { t ->
            if (peak >= 0 && abs(peak - t.bin) <= 1) {
                t.add(j, pw)
                used = true
            } else if (++t.misses >= 2) {
                finish(t)
            }
        }
        if (!used && peak >= 0 && track == null) track = Track(peak, j, pw.size).also { it.add(j, pw) }

        val held = track?.takeIf { !it.isLong(j, maxTrackFrames) }
        for (k in kLo..kHi) {
            if (held != null && abs(k - held.bin) <= FREEZE_BINS) continue
            logFloor[k] += alpha * (ln(pw[k] + TINY) - logFloor[k])
        }

        val p = pending
        if (p != null && track == null && timeNs((j * hop + fftN).toDouble()) - p.last().offsetNs > maxGapNs + windowNs) {
            out += event(p)
            pending = null
        }
    }

    private fun floorLn(k: Int) = max(logFloor[k] + EULER_GAMMA, minFloorLn)

    /** The bin of a tonal frame, or -1. */
    private fun tonalPeak(): Int {
        var best = -1
        var bestRise = Double.NEGATIVE_INFINITY
        for (k in kLo..kHi) {
            val rise = ln(pw[k] + TINY) - floorLn(k)
            if (rise > bestRise) {
                bestRise = rise
                best = k
            }
        }
        if (bestRise < riseLn) return -1
        var sum = 0.0
        var c = 0
        for (d in nNear..nFar) {
            sum += pw[best - d] + pw[best + d]
            c += 2
        }
        return if (ln(pw[best] + TINY) - ln(sum / c + TINY) >= neighbourLn) best else -1
    }

    private fun finish(t: Track) {
        track = null
        if (t.tonalFrames < minTonalFrames || t.isLong(t.lastFrame, maxTrackFrames)) return
        for (pulse in measure(t)) {
            val p = pending
            if (p != null && sameTone(p[0].freqHz, pulse.freqHz) && pulse.onsetNs - p.last().offsetNs <= maxGapNs) {
                p += pulse
            } else {
                if (p != null) out += event(p)
                pending = mutableListOf(pulse)
            }
        }
    }

    private fun sameTone(a: Double, b: Double) = abs(a - b) <= max(2 * binHz, 0.03 * a)

    private fun event(p: List<Pulse>) = BeepEvent(
        onsetNs = p[0].onsetNs,
        durationMs = p.map { it.durationMs }.average().roundToInt(),
        freqHz = p.map { it.freqHz }.average().roundToInt(),
        count = p.size,
    )

    /** The tone of a track: the peak of its summed spectrum, refined by a parabola through log power. */
    private fun peakHz(t: Track): Double {
        val s = t.sum
        var kp = t.bin
        for (k in max(kLo, t.bin - 2)..min(kHi, t.bin + 2)) if (s[k] > s[kp]) kp = k
        val y0 = ln(s[kp - 1] + TINY)
        val y1 = ln(s[kp] + TINY)
        val y2 = ln(s[kp + 1] + TINY)
        val d = y0 - 2 * y1 + y2
        val delta = if (d < 0) (0.5 * (y0 - y2) / d).coerceIn(-0.5, 0.5) else 0.0
        return (kp + delta) * binHz
    }

    /** Times the pulses of a track from a 5 ms envelope at its tone, sliding 1 ms. */
    private fun measure(t: Track): List<Pulse> {
        val f0 = peakHz(t)
        val g = Goertzel(f0, sampleRate, envN, hann = false)
        val from = max(bufStart, (t.firstFrame - KEEP_FRAMES + 1) * hop)
        val to = min(bufStart + bufLen, t.lastFrame * hop + fftN + 2L * hop)
        if (to - from < envN + 2L * envStep) return emptyList()
        val nBlocks = ((to - from - envN) / envStep).toInt() + 1
        val base = (from - bufStart).toInt()
        val amp = DoubleArray(nBlocks) { sqrt(g.power(buf, base + it * envStep)) }
        fun centre(i: Double) = from + i * envStep + envN / 2.0

        // Full level: the median over blocks that must lie inside the sound (from the end of the first tonal
        // window to the start of the last one), else the loudest block.
        val coreFrom = t.firstFrame * hop + fftN
        val coreTo = t.lastFrame * hop
        val core = (0 until nBlocks).filter { val s = from + it * envStep; s >= coreFrom && s + envN <= coreTo }
        val level = if (core.size >= 3) core.map { amp[it] }.sorted()[core.size / 2] else amp.max()
        if (level <= 0.0) return emptyList()
        val half = level / 2

        // Runs at or above half level; a dip shorter than MIN_DIP_MS does not split a pulse.
        val runs = ArrayList<IntArray>()
        var i = 0
        while (i < nBlocks) {
            if (amp[i] < half) { i++; continue }
            val a = i
            while (i < nBlocks && amp[i] >= half) i++
            val last = runs.lastOrNull()
            if (last != null && a - last[1] - 1 < MIN_DIP_MS * sampleRate / 1000 / envStep) last[1] = i - 1
            else runs += intArrayOf(a, i - 1)
        }

        // Keep pulses that overlap this track's tonal frames and start after the last pulse already timed
        // (the range reaches back far enough to catch the tail of an earlier beep).
        val tonalFrom = t.firstFrame * hop
        val tonalTo = t.lastFrame * hop + fftN
        val pulses = ArrayList<Pulse>()
        for ((a, b) in runs.map { it[0] to it[1] }) {
            val on = if (a == 0) centre(0.0) else centre(a - 1 + (half - amp[a - 1]) / (amp[a] - amp[a - 1]))
            val off = if (b == nBlocks - 1) centre(b.toDouble()) else centre(b + (amp[b] - half) / (amp[b] - amp[b + 1]))
            val ms = (off - on) * 1000.0 / sampleRate
            if (ms < MIN_PULSE_MS || off <= tonalFrom || on >= tonalTo || on <= lastPulseEnd) continue
            pulses += Pulse(timeNs(on), timeNs(off), ms, f0)
            lastPulseEnd = off
        }
        return pulses
    }

    private class Track(val bin: Int, val firstFrame: Long, size: Int) {
        var lastFrame = firstFrame
        var tonalFrames = 0
        var misses = 0
        val sum = DoubleArray(size)

        fun add(j: Long, p: DoubleArray) {
            lastFrame = j
            tonalFrames++
            misses = 0
            for (k in p.indices) sum[k] += p[k]
        }

        fun isLong(j: Long, maxFrames: Long) = j - firstFrame > maxFrames
    }

    private data class Pulse(val onsetNs: Long, val offsetNs: Long, val durationMs: Double, val freqHz: Double)

    private companion object {
        const val LO_HZ = 1_000.0
        const val HI_HZ = 6_000.0
        const val NEAR_HZ = 250.0
        const val FAR_HZ = 500.0
        const val SEED_S = 0.5
        const val FLOOR_S = 1.0
        const val MAX_TRACK_MS = 2_000
        const val ENV_MS = 5
        const val MIN_DIP_MS = 8
        const val MIN_PULSE_MS = 15.0
        const val FREEZE_BINS = 3
        const val KEEP_FRAMES = 5
        const val MIN_FLOOR_DBFS = -110.0
        const val FULL_SCALE = 32767.0
        const val TINY = 1e-9
        const val EULER_GAMMA = 0.5772156649015329   // E[ln X] = ln E[X] - gamma for exponential X
        const val DB_PER_LN = 4.342944819032518      // 10 / ln 10
    }
}
