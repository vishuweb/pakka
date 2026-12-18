package app.pakka.eval

import app.pakka.core.model.AcField
import app.pakka.core.model.AcState
import app.pakka.core.nlu.PlanContext
import app.pakka.core.nlu.ToolCall
import app.pakka.dock.PlanStats
import app.pakka.dock.Planner
import kotlinx.coroutines.test.runTest
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A18 Step 4: the tool test set (TEST_PLAN: exact plan match, safe clarify, wrong action; schema-valid apart). */
class ToolSetTest {
    private val ctx = PlanContext(AcState.COMFORT, AcState.COMFORT, 1_797_582_600_000L, LocalTime.of(14, 0), night = false, acSupports = AcField.entries.toSet())

    private val file = """
        # id	group	utterance	expected
        g1	grammar	26 kar do	set_ac(temp=26)
        f1	free	thoda thanda kar do	set_ac(temp=25)

        f2	free	pankha band aur TV chalu	fan_power(state=OFF); tv_power(state=ON)
        f3	free	kuch karo	ask_clarify(reason=DEVICE)
    """.trimIndent()

    @Test
    fun theFileGivesCasesWithTheirExpectedCalls() {
        val cases = ToolSetFile.parse(file)
        assertEquals(listOf("g1", "f1", "f2", "f3"), cases.map { it.id })
        assertEquals("thoda thanda kar do", cases[1].utterance)
        assertEquals("free", cases[1].group)
        assertEquals(listOf(ToolCall("set_ac", mapOf("temp" to 25))), cases[1].expected)
        assertEquals(listOf(ToolCall("fan_power", mapOf("state" to "OFF")), ToolCall("tv_power", mapOf("state" to "ON"))), cases[2].expected)
        assertEquals(listOf(ToolCall("ask_clarify", mapOf("reason" to "DEVICE"))), cases[3].expected)
        val e = assertFailsWith<IllegalArgumentException> { ToolSetFile.parse("x1\tfree\tonly three columns") }
        assertTrue("line 1" in e.message.orEmpty(), e.message)
        assertFailsWith<IllegalArgumentException> { ToolSetFile.parse("x1\tfree\tsome words\tset_ac(temp=)") }
    }

    @Test
    fun schemaValidMeansKnownToolsWithAllowedValuesOnly() {
        assertTrue(ToolScore.schemaValid(listOf(ToolCall("set_ac", mapOf("temp" to 24, "mode" to "COOL")))))
        assertTrue(ToolScore.schemaValid(listOf(ToolCall("set_ac", mapOf("temp" to 24.0)))), "a whole double is an integer")
        assertFalse(ToolScore.schemaValid(null))
        assertFalse(ToolScore.schemaValid(emptyList()))
        assertFalse(ToolScore.schemaValid(listOf(ToolCall("set_ac", mapOf("temp" to 31)))), "out of range")
        assertFalse(ToolScore.schemaValid(listOf(ToolCall("set_ac", mapOf("temp" to 24.5)))))
        assertFalse(ToolScore.schemaValid(listOf(ToolCall("set_ac", mapOf("mode" to "COOL")))), "temp is required")
        assertFalse(ToolScore.schemaValid(listOf(ToolCall("set_ac", mapOf("temp" to 24, "swing" to "ON")))), "no such argument")
        assertFalse(ToolScore.schemaValid(listOf(ToolCall("ac_power", mapOf("state" to "on")))), "the schema's enum is upper case")
        assertFalse(ToolScore.schemaValid(listOf(ToolCall("open_window", emptyMap()))))
        assertFalse(ToolScore.schemaValid(List(6) { ToolCall("fan_speed", mapOf("level" to 2)) }), "at most 5 calls")
    }

    private class FakePlanner(val answers: Map<String, List<ToolCall>?>) : Planner {
        val asked = mutableListOf<Pair<String, String>>()
        override suspend fun planAudio(pcm: ByteArray, state: String): List<ToolCall>? = error("text only")
        override suspend fun planText(text: String, state: String): List<ToolCall>? {
            asked += text to state
            return answers[text]
        }
        override fun lastStats() = PlanStats("cpu text-only", null, 900, "ok")
    }

    @Test
    fun eachCaseIsScoredAgainstThePlanItsExpectedCallsMake() = runTest {
        val p = FakePlanner(
            mapOf(
                "26 kar do" to listOf(ToolCall("set_ac", mapOf("temp" to 26L, "mode" to "cool"))),   // not schema-valid, same plan
                "thoda thanda kar do" to listOf(ToolCall("set_ac", mapOf("temp" to 24))),             // wrong action
                "pankha band aur TV chalu" to null,                                                     // nothing: safe
                "kuch karo" to listOf(ToolCall("ask_clarify", mapOf("reason" to "VALUE"))),            // a clarify was expected
            ),
        )
        val results = ToolSetRunner(p, ctx, "ac=on 26 COOL").run(ToolSetFile.parse(file))
        assertEquals(listOf("26 kar do", "thoda thanda kar do", "pankha band aur TV chalu", "kuch karo"), p.asked.map { it.first })
        assertTrue(p.asked.all { it.second == "ac=on 26 COOL" })
        assertEquals(listOf(ToolOutcome.EXACT, ToolOutcome.WRONG, ToolOutcome.SAFE_CLARIFY, ToolOutcome.EXACT), results.map { it.outcome })
        assertEquals(listOf(false, true, false, true), results.map { it.schemaValid })
        assertEquals(900L, results[0].stats?.llmMs)

        val summary = ToolSetReport.summary(results, "phone X · build Y")
        assertTrue("phone X · build Y" in summary)
        assertTrue("n=4" in summary && "schema-valid 2/4 (50%)" in summary && "exact 2/4 (50%)" in summary, summary)
        assertTrue("safe clarify 1/4" in summary && "wrong 1/4" in summary, summary)
        assertTrue("free: n=3" in summary && "grammar: n=1" in summary, summary)
        assertTrue("WRONG f1" in summary, "wrong actions are listed: $summary")
        val csv = ToolSetReport.csv(results).lines()
        assertEquals("id,group,utterance,expected,raw_calls,schema_valid,outcome,backend,llm_ms", csv[0])
        assertTrue(csv[2].startsWith("f1,free,thoda thanda kar do,set_ac(temp=25),set_ac(temp=24),true,WRONG,cpu text-only,900"), csv[2])
        assertTrue(csv[3].contains(",none,false,SAFE_CLARIFY,"), csv[3])
    }
}
