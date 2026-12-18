package app.pakka.eval

import app.pakka.core.nlu.PlanContext
import app.pakka.core.nlu.ToolCall
import app.pakka.core.nlu.ToolSchema
import app.pakka.core.nlu.Validation
import app.pakka.core.nlu.Validator
import app.pakka.dock.PlanStats
import app.pakka.dock.Planner
import kotlinx.coroutines.CancellationException
import java.util.Locale

/** One line of the tool test set (TEST_PLAN: 60 utterances, 30 grammar-covered and 30 free-form, written by the team). */
data class ToolCase(val id: String, val group: String, val utterance: String, val expected: List<ToolCall>)

object ToolSetFile {
    /** Tab-separated: id, group, utterance, expected calls (`set_ac(temp=24); fan_power(state=OFF)`). `#` starts a comment. */
    fun parse(text: String): List<ToolCase> = text.lines().mapIndexedNotNull { i, raw ->
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("#")) return@mapIndexedNotNull null
        val cols = raw.split('\t').map { it.trim() }
        require(cols.size == 4) { "line ${i + 1}: want 4 tab-separated columns, got ${cols.size}" }
        val calls = try {
            calls(cols[3])
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("line ${i + 1}: ${e.message}", e)
        }
        ToolCase(cols[0], cols[1], cols[2], calls)
    }

    private val CALL = Regex("""^([a-z_]+)\((.*)\)$""")

    /** `name(k=v, k2=v2)` calls separated by `;`; whole numbers become Int, anything else a String. */
    fun calls(s: String): List<ToolCall> = s.split(';').map { it.trim() }.filter { it.isNotEmpty() }.map { c ->
        val m = requireNotNull(CALL.matchEntire(c)) { "not a call: $c" }
        val args = m.groupValues[2].split(',').map { it.trim() }.filter { it.isNotEmpty() }.associate { kv ->
            val (k, v) = kv.split('=', limit = 2).map { it.trim() }.let { if (it.size == 2) it[0] to it[1] else throw IllegalArgumentException("not k=v: $kv") }
            require(k.isNotEmpty() && v.isNotEmpty()) { "empty argument in $c" }
            k to (v.toIntOrNull() ?: v.trim('"', '\''))
        }
        ToolCall(m.groupValues[1], args)
    }

    fun format(calls: List<ToolCall>?): String = calls?.joinToString("; ") { c ->
        c.name + c.args.entries.joinToString(", ", "(", ")") { (k, v) -> "$k=${if (v is Double && v % 1.0 == 0.0) v.toLong() else v}" }
    } ?: "none"
}

enum class ToolOutcome { EXACT, SAFE_CLARIFY, WRONG }

object ToolScore {
    /** The calls as the schema says: known tools, at most 5, every required argument, no others, values in range. */
    fun schemaValid(calls: List<ToolCall>?): Boolean {
        if (calls.isNullOrEmpty() || calls.size > Validator.MAX_CALLS) return false
        return calls.all { c ->
            val spec = ToolSchema.tools.firstOrNull { it.name == c.name } ?: return@all false
            if (!spec.params.keys.containsAll(c.args.keys)) return@all false
            spec.params.all { (k, p) ->
                val v = c.args[k] ?: return@all !p.required
                when (p.type) {
                    "integer" -> {
                        val n = when (v) {
                            is Int -> v.toLong()
                            is Long -> v
                            is Double -> if (v % 1.0 == 0.0) v.toLong() else return@all false
                            else -> return@all false
                        }
                        p.range == null || n in p.range!!.first..p.range!!.last
                    }
                    else -> v is String && (p.values == null || v in p.values!!)
                }
            }
        }
    }

    /** Clarify (or nothing) instead of an action is safe; a different action, or an action instead of a clarify, is wrong. */
    fun outcome(expected: Validation, actual: Validation?): ToolOutcome = when (expected) {
        is Validation.Clarify -> when (actual) {
            is Validation.Clarify -> ToolOutcome.EXACT
            is Validation.Ok -> ToolOutcome.WRONG
            null -> ToolOutcome.SAFE_CLARIFY
        }
        is Validation.Ok -> when (actual) {
            is Validation.Ok -> if (actual.plan.steps == expected.plan.steps) ToolOutcome.EXACT else ToolOutcome.WRONG
            else -> ToolOutcome.SAFE_CLARIFY
        }
    }
}

data class ToolResult(val case: ToolCase, val raw: List<ToolCall>?, val schemaValid: Boolean, val outcome: ToolOutcome, val stats: PlanStats?)

/** A18 Step 4: each utterance as typed text through the planner, then the same validator the dock uses. */
class ToolSetRunner(private val planner: Planner, private val ctx: PlanContext, private val state: String) {
    suspend fun run(cases: List<ToolCase>, progress: (Int) -> Unit = {}): List<ToolResult> = cases.mapIndexed { i, c ->
        val raw = try {
            planner.planText(c.utterance, state)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val actual = raw?.let { Validator.validate(it, ctx) }
        progress(i + 1)
        ToolResult(c, raw, ToolScore.schemaValid(raw), ToolScore.outcome(Validator.validate(c.expected, ctx), actual), planner.lastStats())
    }
}

object ToolSetReport {
    fun csv(results: List<ToolResult>): String = buildString {
        append("id,group,utterance,expected,raw_calls,schema_valid,outcome,backend,llm_ms\n")
        for (r in results) {
            val cells = listOf(
                r.case.id, r.case.group, r.case.utterance, ToolSetFile.format(r.case.expected), ToolSetFile.format(r.raw),
                r.schemaValid.toString(), r.outcome.name, r.stats?.backend ?: "", r.stats?.llmMs?.toString() ?: "",
            )
            append(cells.joinToString(",") { cell(it) }).append('\n')
        }
    }

    fun summary(results: List<ToolResult>, header: String): String = buildString {
        append(header).append('\n')
        append(line("all", results)).append('\n')
        results.groupBy { it.case.group }.toSortedMap().forEach { (g, rs) -> append(line(g, rs)).append('\n') }
        results.filter { it.outcome == ToolOutcome.WRONG }.forEach {
            append("WRONG ${it.case.id}: \"${it.case.utterance}\" expected ${ToolSetFile.format(it.case.expected)}, got ${ToolSetFile.format(it.raw)}\n")
        }
    }

    private fun line(label: String, rs: List<ToolResult>): String {
        val n = rs.size
        fun part(name: String, k: Int) = String.format(Locale.ROOT, "%s %d/%d (%.0f%%)", name, k, n, if (n == 0) 0.0 else 100.0 * k / n)
        return "$label: n=$n · " + listOf(
            part("schema-valid", rs.count { it.schemaValid }),
            part("exact", rs.count { it.outcome == ToolOutcome.EXACT }),
            part("safe clarify", rs.count { it.outcome == ToolOutcome.SAFE_CLARIFY }),
            part("wrong", rs.count { it.outcome == ToolOutcome.WRONG }),
        ).joinToString(" · ")
    }

    private fun cell(s: String) = if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
}
