package app.pakka.core.nlu

/** One tool call from the model, before validation. Numbers arrive as Long or Double, enums as String. */
data class ToolCall(val name: String, val args: Map<String, Any?>)

/** type is "integer" (with [range]) or "string" (with [values]). */
data class ParamSpec(val type: String, val range: IntRange? = null, val values: Set<String>? = null, val required: Boolean = true)

data class ToolSpec(val name: String, val params: Map<String, ParamSpec>)

/** The 10 tools offered to the model (spec Appendix B). Every argument is an enum or a bounded integer. */
object ToolSchema {
    private val ON_OFF = setOf("ON", "OFF")
    private fun int(range: IntRange) = ParamSpec("integer", range = range)
    private fun enum(vararg v: String, required: Boolean = true) = ParamSpec("string", values = v.toSet(), required = required)

    val tools: List<ToolSpec> = listOf(
        ToolSpec("set_ac", linkedMapOf("temp" to int(18..30), "mode" to enum("COOL", "DRY", "FAN", required = false))),
        ToolSpec("ac_power", mapOf("state" to ParamSpec("string", values = ON_OFF))),
        ToolSpec("ac_sleep", mapOf("state" to ParamSpec("string", values = ON_OFF))),
        ToolSpec("ac_off_at", mapOf("hour" to int(1..12))),
        ToolSpec("fan_speed", mapOf("level" to int(1..5))),
        ToolSpec("fan_power", mapOf("state" to ParamSpec("string", values = ON_OFF))),
        ToolSpec("tv_power", mapOf("state" to ParamSpec("string", values = ON_OFF))),
        ToolSpec("tv_volume", mapOf("direction" to enum("UP", "DOWN"))),
        ToolSpec("tv_fav", mapOf("slot" to int(1..5))),
        ToolSpec("ask_clarify", mapOf("reason" to ParamSpec("string", values = ClarifyReason.entries.map { it.name }.toSet()))),
    )

    internal val byName: Map<String, ToolSpec> = tools.associateBy { it.name }

    /** The JSON schema of one tool's parameters, for the model's tool declaration (plan 2 A12). */
    fun jsonSchemaFor(name: String): String {
        val t = requireNotNull(byName[name]) { "no tool $name" }
        val props = t.params.entries.joinToString(",") { (k, p) ->
            val body = when (p.type) {
                "integer" -> "\"type\":\"integer\",\"minimum\":${p.range!!.first},\"maximum\":${p.range.last}"
                else -> "\"type\":\"string\",\"enum\":[" + p.values!!.joinToString(",") { "\"$it\"" } + "]"
            }
            "\"$k\":{$body}"
        }
        val required = t.params.filterValues { it.required }.keys.joinToString(",") { "\"$it\"" }
        return "{\"type\":\"object\",\"properties\":{$props},\"required\":[$required],\"additionalProperties\":false}"
    }
}
