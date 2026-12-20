package app.pakka.core.audio.dsp

import app.pakka.core.audio.BeepEvent
import app.pakka.core.audio.BeepKind
import app.pakka.core.audio.dsp.Synth.SR
import kotlin.math.abs
import kotlin.math.log10
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BeepTest {
    private fun detect(x: DoubleArray, t0Ns: Long = 0): List<BeepEvent> {
        val d = ToneOnsetDetector()
        return Synth.frames(x, t0Ns).flatMap { d.feed(it) } + d.flush()
    }

    private fun msNs(ms: Double) = (ms * 1_000_000).toLong()

    private val templates = mapOf(
        BeepKind.START to BeepTemplate(2000, 100, 2),
        BeepKind.SET to BeepTemplate(2000, 120, 1),
        BeepKind.STOP to BeepTemplate(2000, 600, 1),
    )

    @Test fun `a 2 kHz 120 ms beep in noise is found, with its onset within 10 ms`() {
        val x = Synth.put(Synth.noise(3_000, -45.0), Synth.sine(2000.0, 120, -20.0), 1_300)
        val e = detect(x).single()
        assertTrue(abs(e.onsetNs - msNs(1_300.0)) <= msNs(10.0), "onset ${e.onsetNs / 1e6} ms")
        assertTrue(abs(e.freqHz - 2000) <= 40, "freq ${e.freqHz}")
        assertTrue(abs(e.durationMs - 120) <= 20, "duration ${e.durationMs}")
        assertEquals(1, e.count)
        assertEquals(BeepKind.SET, BeepClassifier(templates).classify(e))
    }

    @Test fun `a 600 ms beep is classified STOP`() {
        val x = Synth.put(Synth.noise(3_000, -45.0), Synth.sine(2000.0, 600, -20.0), 1_200)
        assertEquals(BeepKind.STOP, BeepClassifier(templates).classify(detect(x).single()))
    }

    @Test fun `two 100 ms beeps 150 ms apart are one event with count 2`() {
        val x = Synth.noise(3_000, -45.0)
        Synth.put(x, Synth.sine(2000.0, 100, -20.0), 1_200)
        Synth.put(x, Synth.sine(2000.0, 100, -20.0), 1_450)
        val e = detect(x).single()
        assertEquals(2, e.count)
        assertTrue(abs(e.onsetNs - msNs(1_200.0)) <= msNs(10.0))
        assertEquals(BeepKind.START, BeepClassifier(templates).classify(e))
    }

    @Test fun `beeps more than 300 ms apart are separate events`() {
        val x = Synth.noise(4_000, -45.0)
        Synth.put(x, Synth.sine(2000.0, 120, -20.0), 1_200)
        Synth.put(x, Synth.sine(2000.0, 120, -20.0), 1_800)
        assertEquals(listOf(1, 1), detect(x).map { it.count })
    }

    @Test fun `two beeps only 40 ms apart are still counted as two`() {
        val x = Synth.noise(3_000, -45.0)
        Synth.put(x, Synth.sine(2000.0, 100, -20.0), 1_200)
        Synth.put(x, Synth.sine(2000.0, 100, -20.0), 1_340)
        val e = detect(x).single()
        assertEquals(2, e.count)
        assertTrue(abs(e.durationMs - 100) <= 15, "duration ${e.durationMs}")
    }

    @Test fun `a whistle longer than 2 s is not a beep`() =
        assertEquals(emptyList(), detect(Synth.put(Synth.noise(6_000, -45.0), Synth.sine(2000.0, 3_000, -20.0), 1_000)))

    @Test fun `fan hum alone gives no event in 30 s`() = assertEquals(emptyList(), detect(Synth.fanHum(30_000)))

    @Test fun `a beep is still found over fan hum`() {
        val x = Synth.put(Synth.fanHum(4_000), Synth.sine(2000.0, 120, -25.0), 2_000)
        val e = detect(x).single()
        assertTrue(abs(e.onsetNs - msNs(2_000.0)) <= msNs(10.0), "onset ${e.onsetNs / 1e6} ms")
    }

    @Test fun `a 4 kHz beep 15 dB down is still found`() {
        val x = Synth.put(Synth.noise(3_000, -45.0), Synth.sine(4000.0, 120, -35.0), 1_500)
        val e = detect(x).single()
        assertTrue(abs(e.freqHz - 4000) <= 80, "freq ${e.freqHz}")
        assertTrue(abs(e.onsetNs - msNs(1_500.0)) <= msNs(10.0))
    }

    @Test fun `a broadband click is not a beep`() {
        val x = Synth.put(Synth.noise(3_000, -45.0), Synth.noise(60, -15.0, seed = 9), 1_500)
        assertEquals(emptyList(), detect(x))
    }

    @Test fun `onsets come back on the frame clock`() {
        val t0 = 7_000_000_000L
        val x = Synth.put(Synth.noise(3_000, -45.0), Synth.sine(2500.0, 150, -20.0), 1_700)
        val e = detect(x, t0).single()
        assertTrue(abs(e.onsetNs - (t0 + msNs(1_700.0))) <= msNs(10.0), "onset ${(e.onsetNs - t0) / 1e6} ms after t0")
    }

    @Test fun `templates match on frequency, duration and count`() {
        val t = BeepTemplate(2000, 120, 1)
        assertTrue(t.matches(BeepEvent(0, 130, 2030, 1)))
        assertTrue(!t.matches(BeepEvent(0, 130, 2100, 1)))   // 5% off
        assertTrue(!t.matches(BeepEvent(0, 200, 2000, 1)))   // 67% longer
        assertTrue(t.matches(BeepEvent(0, 120, 2000, 2)))    // two pulses: two copies can make it beep twice
        assertTrue(!t.matches(BeepEvent(0, 120, 2000, 3)))   // three pulses
    }

    @Test fun `a pattern no template knows is not classified`() =
        assertNull(BeepClassifier(templates).classify(BeepEvent(0, 100, 2000, 5)))   // LG's five beeps: not supported

    @Test fun `learning takes the median of repeated presses`() {
        val learned = BeepTemplate.learn(listOf(BeepEvent(0, 118, 2010, 1), BeepEvent(0, 125, 1995, 1), BeepEvent(0, 300, 2000, 1)))
        assertEquals(BeepTemplate(2000, 125, 1), learned)
        assertNull(BeepTemplate.learn(emptyList()))
    }

    @Test fun `Goertzel measures a sine's power and ignores other frequencies`() {
        val s = Synth.toShorts(Synth.sine(2000.0, 100, -20.0))
        val a = 32767 * 0.1
        val on = Goertzel(2000.0, SR, 256).power(s, 0)
        assertTrue(abs(10 * log10(on / (a * a / 2))) < 0.5, "on-frequency power ${10 * log10(on)}")
        val off = Goertzel(2400.0, SR, 256).power(s, 0)
        assertTrue(on / off > 1_000, "off-frequency rejection ${10 * log10(on / off)} dB")
    }

    @Test fun `level meter reads RMS in dBFS`() {
        val m = LevelMeter()
        Synth.frames(Synth.sine(1000.0, 500, -20.0)).forEach { m.feed(it) }
        assertTrue(abs(m.dbfs() - -23.0) < 0.3, "level ${m.dbfs()}")
        m.reset()
        Synth.frames(Synth.silence(200)).forEach { m.feed(it) }
        assertEquals(LevelMeter.FLOOR_DB, m.dbfs())
    }

    // ---- the first real AC (LG, 20 Dec): what the phone logged ------------------------------------------------------

    private val lgLearned = mapOf(
        BeepKind.SET to BeepTemplate(1603, 55, 1),     // learned from Pakka's own announcement
        BeepKind.START to BeepTemplate(3858, 90, 1),
        BeepKind.STOP to BeepTemplate(3934, 262, 1),
    )

    @Test fun `a template far from the two that agree takes their tone`() {
        val t = BeepClassifier.settled(lgLearned)
        assertEquals(BeepTemplate(3896, 90, 1), t[BeepKind.SET])
        assertEquals(lgLearned[BeepKind.START], t[BeepKind.START])
        assertEquals(lgLearned[BeepKind.STOP], t[BeepKind.STOP])
    }

    @Test fun `templates that do not show one odd tone are left as learned`() {
        val spread = mapOf(BeepKind.SET to BeepTemplate(2000, 60, 1), BeepKind.START to BeepTemplate(3000, 90, 2), BeepKind.STOP to BeepTemplate(4000, 250, 1))
        assertEquals(spread, BeepClassifier.settled(spread))
        val two = mapOf(BeepKind.SET to BeepTemplate(1600, 60, 1), BeepKind.START to BeepTemplate(3900, 90, 1))
        assertEquals(two, BeepClassifier.settled(two))
    }

    @Test fun `the LG's logged beeps are named and the other sounds are not`() {
        val c = BeepClassifier(lgLearned)
        for (e in listOf(BeepEvent(0, 97, 3934, 1), BeepEvent(0, 89, 3839, 2), BeepEvent(0, 43, 3936, 1))) {
            assertTrue(c.classify(e) in setOf(BeepKind.SET, BeepKind.START), "$e")
        }
        for (e in listOf(BeepEvent(0, 46, 2347, 2), BeepEvent(0, 44, 1409, 1), BeepEvent(0, 59, 1711, 3), BeepEvent(0, 84, 5461, 1), BeepEvent(0, 51, 2667, 4))) {
            assertNull(c.classify(e), "$e")
        }
        assertNull(c.classify(BeepEvent(0, 100, 3900, 5)), "five beeps, not supported")
    }

    @Test fun `a long LG beep after an on command is the expected kind, not STOP`() {
        val c = BeepClassifier(lgLearned)
        assertEquals(BeepKind.START, c.classify(BeepEvent(0, 143, 3934, 1), expected = BeepKind.START))
        assertEquals(BeepKind.SET, c.classify(BeepEvent(0, 146, 3935, 2), expected = BeepKind.SET))
        assertEquals(BeepKind.SET, c.classify(BeepEvent(0, 262, 3934, 1), expected = BeepKind.SET), "one buzzer: its length can't name the kind")
        assertNull(c.classify(BeepEvent(0, 125, 2824, 2), expected = BeepKind.STOP), "not the AC's tone")
    }

    // ---- one buzzer: the LG's beeps while filming (20 Dec, 17:44-17:47), all after sends the AC obeyed ------------

    @Test fun `on a one-tone AC any beep at its tone is the expected kind, whatever its length or pulses`() {
        val c = BeepClassifier(lgLearned)
        assertEquals(3896, c.oneTone)
        for (e in listOf(BeepEvent(0, 196, 3935, 2), BeepEvent(0, 119, 3933, 5), BeepEvent(0, 96, 3932, 5), BeepEvent(0, 124, 3933, 1))) {
            assertEquals(BeepKind.SET, c.classify(e, BeepKind.SET), "$e")
            assertEquals(BeepKind.STOP, c.classify(e, BeepKind.STOP), "$e")
        }
    }

    @Test fun `on a one-tone AC other sounds still do not count`() {
        val c = BeepClassifier(lgLearned)
        for (e in listOf(BeepEvent(0, 46, 2582, 1), BeepEvent(0, 83, 5085, 1), BeepEvent(0, 88, 2711, 2), BeepEvent(0, 31, 1069, 2),
            BeepEvent(0, 20, 3933, 1), BeepEvent(0, 1_900, 3933, 1), BeepEvent(0, 100, 3933, 8))) {
            assertNull(c.classify(e, BeepKind.SET), "$e")
        }
    }

    @Test fun `templates with different tones keep matching by kind`() {
        val spread = mapOf(BeepKind.SET to BeepTemplate(2000, 60, 1), BeepKind.START to BeepTemplate(3000, 90, 2), BeepKind.STOP to BeepTemplate(4000, 250, 1))
        val c = BeepClassifier(spread)
        assertNull(c.oneTone)
        assertEquals(BeepKind.STOP, c.classify(BeepEvent(0, 250, 4000, 1), BeepKind.SET), "STOP's tone: STOP, not the expected SET")
        assertNull(c.classify(BeepEvent(0, 100, 3500, 1), BeepKind.SET))
    }
}
