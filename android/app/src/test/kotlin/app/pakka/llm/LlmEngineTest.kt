package app.pakka.llm

import app.pakka.core.nlu.ToolCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LlmEngineTest {
    private val set24 = listOf(ToolCall("set_ac", mapOf("temp" to 24.0)))

    private class FakeModel(override val choice: BackendChoice, val reply: suspend (ByteArray?, String) -> List<ToolCall>) : LlmModel {
        val sent = mutableListOf<Pair<ByteArray?, String>>()
        var cancelled = 0
        var closed = false
        var active = 0
        var maxActive = 0
        override suspend fun send(wav: ByteArray?, text: String): List<ToolCall> {
            sent += wav to text
            active++
            maxActive = maxOf(maxActive, active)
            try {
                return reply(wav, text)
            } catch (e: CancellationException) {
                cancelled++
                throw e
            } finally {
                active--
            }
        }
        override fun close() { closed = true }
    }

    private class FakeRuntime(val works: Set<BackendChoice>, val reply: suspend (ByteArray?, String) -> List<ToolCall>) : LlmRuntime {
        val tried = mutableListOf<BackendChoice>()
        var model: FakeModel? = null
        override suspend fun open(path: String, choice: BackendChoice): LlmModel {
            tried += choice
            delay(1_000)
            if (choice !in works) throw IllegalStateException("no $choice")
            return FakeModel(choice, reply).also { model = it }
        }
    }

    private fun TestScope.engine(rt: FakeRuntime, ram: Long = 8_000_000_000L, hot: () -> Boolean = { false }) =
        LlmEngine(rt, ram, hot, clock = { testScheduler.currentTime })

    @Test
    fun aPhoneUnder7GbNeverLoadsTheModel() = runTest {
        val rt = FakeRuntime(BackendChoice.entries.toSet()) { _, _ -> set24 }
        val e = engine(rt, ram = 5_800_000_000L)
        assertNull(e.open("/m"))
        assertEquals(emptyList(), rt.tried)
        assertTrue("RAM" in e.status.value, e.status.value)
        assertNull(e.planText("thoda thanda", "ac=unknown"))
    }

    @Test
    fun backendsAreTriedGpuThenCpuThenTextOnly() = runTest {
        val rt = FakeRuntime(setOf(BackendChoice.CPU_AUDIO)) { _, _ -> set24 }
        val e = engine(rt)
        assertEquals(BackendChoice.CPU_AUDIO, e.open("/m"))
        assertEquals(listOf(BackendChoice.GPU_AUDIO, BackendChoice.CPU_AUDIO), rt.tried)
        assertTrue("ready" in e.status.value && "cpu+audio" in e.status.value, e.status.value)
    }

    @Test
    fun whenNothingLoadsThePlannerGivesNothing() = runTest {
        val rt = FakeRuntime(emptySet()) { _, _ -> set24 }
        val e = engine(rt)
        assertNull(e.open("/m"))
        assertEquals(BackendChoice.entries.toList(), rt.tried)
        assertTrue("failed" in e.status.value, e.status.value)
        assertNull(e.planAudio(ByteArray(3200), "ac=unknown"))
    }

    @Test
    fun beforeOpeningThePlannerGivesNothing() = runTest {
        val e = engine(FakeRuntime(BackendChoice.entries.toSet()) { _, _ -> set24 })
        assertNull(e.planText("thoda thanda", "ac=unknown"))
        assertNull(e.lastStats())
    }

    @Test
    fun audioGoesAsWavWithTheStateLine() = runTest {
        val rt = FakeRuntime(BackendChoice.entries.toSet()) { _, _ -> delay(1_500); set24 }
        val e = engine(rt)
        e.open("/m")
        val pcm = ByteArray(64_000)   // 2 s
        assertEquals(set24, e.planAudio(pcm, "ac=on COOL 26"))
        val (wav, text) = rt.model!!.sent.single()
        assertEquals("RIFF", String(wav!!, 0, 4))
        assertEquals(44 + pcm.size, wav.size)
        assertEquals(Prompt.userTurn("ac=on COOL 26", null), text)
        val s = e.lastStats()!!
        assertEquals("gpu+audio", s.backend)
        assertEquals(2_000L, s.audioMs)
        assertEquals(1_500L, s.llmMs)
        assertEquals("ok", s.outcome)
    }

    @Test
    fun aTextOnlyModelTakesTypedWordsButNoAudio() = runTest {
        val rt = FakeRuntime(setOf(BackendChoice.CPU_TEXT)) { _, _ -> set24 }
        val e = engine(rt)
        assertEquals(BackendChoice.CPU_TEXT, e.open("/m"))
        assertNull(e.planAudio(ByteArray(3200), "ac=unknown"))
        assertEquals(emptyList(), rt.model!!.sent, "the audio never reaches a text-only model")
        assertEquals(set24, e.planText("thoda thanda", "ac=unknown"))
        assertEquals(null to Prompt.userTurn("ac=unknown", "thoda thanda"), rt.model!!.sent.single())
        assertNull(e.lastStats()!!.audioMs)
    }

    /** The realme took 7.8–9.7 s for a typed request (19 Dec), so the old 8 s limit cut off about half of them. */
    @Test
    fun anAnswerInTenSecondsGetsThrough() = runTest {
        val rt = FakeRuntime(BackendChoice.entries.toSet()) { _, _ -> delay(9_700); set24 }
        val e = engine(rt)
        e.open("/m")
        assertEquals(set24, e.planText("kamra bahut garam hai", "ac=unknown"))
        assertEquals("ok", e.lastStats()!!.outcome)
    }

    @Test
    fun aSlowModelIsCancelledAfter15Seconds() = runTest {
        val rt = FakeRuntime(BackendChoice.entries.toSet()) { _, _ -> delay(16_000); set24 }
        val e = engine(rt)
        e.open("/m")
        val t0 = testScheduler.currentTime
        assertNull(e.planText("thoda thanda", "ac=unknown"))
        assertEquals(15_000L, testScheduler.currentTime - t0)
        assertEquals(1, rt.model!!.cancelled)
        assertEquals("timeout", e.lastStats()!!.outcome)
    }

    @Test
    fun aHotPhoneSkipsTheModel() = runTest {
        var hot = true
        val rt = FakeRuntime(BackendChoice.entries.toSet()) { _, _ -> set24 }
        val e = engine(rt, hot = { hot })
        e.open("/m")
        assertNull(e.planAudio(ByteArray(3200), "ac=unknown"))
        assertEquals(emptyList(), rt.model!!.sent)
        assertEquals("hot", e.lastStats()!!.outcome)
        hot = false
        assertEquals(set24, e.planAudio(ByteArray(3200), "ac=unknown"))
    }

    @Test
    fun aModelErrorGivesNothing() = runTest {
        val rt = FakeRuntime(BackendChoice.entries.toSet()) { _, _ -> throw IllegalStateException("bad output") }
        val e = engine(rt)
        e.open("/m")
        assertNull(e.planText("thoda thanda", "ac=unknown"))
        assertEquals("error IllegalStateException", e.lastStats()!!.outcome)
    }

    @Test
    fun oneModelCallAtATime() = runTest {
        val rt = FakeRuntime(BackendChoice.entries.toSet()) { _, _ -> delay(500); set24 }
        val e = engine(rt)
        e.open("/m")
        val a = async { e.planText("a", "s") }
        val b = async { e.planText("b", "s") }
        assertEquals(set24, a.await())
        assertEquals(set24, b.await())
        assertEquals(1, rt.model!!.maxActive)
    }

    @Test
    fun closingReleasesTheModel() = runTest {
        val rt = FakeRuntime(BackendChoice.entries.toSet()) { _, _ -> set24 }
        val e = engine(rt)
        e.open("/m")
        e.close()
        assertTrue(rt.model!!.closed)
        assertNull(e.planText("a", "s"))
    }
}
