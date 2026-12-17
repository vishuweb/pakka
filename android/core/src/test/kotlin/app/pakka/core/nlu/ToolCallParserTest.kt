package app.pakka.core.nlu

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ToolCallParserTest {
    @Test fun `an array of calls`() = assertEquals(
        listOf(ToolCall("set_ac", mapOf("temp" to 25L)), ToolCall("fan_speed", mapOf("level" to 2L))),
        ToolCallParser.parse("""[{"name":"set_ac","arguments":{"temp":25}}, {"name":"fan_speed","args":{"level":2}}]"""))

    @Test fun `a single call, and a tool_calls wrapper with string arguments`() {
        assertEquals(listOf(ToolCall("ac_sleep", mapOf("state" to "ON"))), ToolCallParser.parse("""{"name":"ac_sleep","parameters":{"state":"ON"}}"""))
        assertEquals(listOf(ToolCall("set_ac", mapOf("temp" to 24L, "mode" to "dry"))),
            ToolCallParser.parse("""{"tool_calls":[{"function":{"name":"set_ac","arguments":"{\"temp\":24,\"mode\":\"dry\"}"}}]}"""))
    }

    @Test fun `numbers keep whether they were whole`() = assertEquals(
        listOf(ToolCall("set_ac", mapOf("temp" to 25.5))), ToolCallParser.parse("""[{"name":"set_ac","arguments":{"temp":25.5}}]"""))

    @Test fun `a call with no arguments`() =
        assertEquals(listOf(ToolCall("ask_clarify", emptyMap())), ToolCallParser.parse("""{"name":"ask_clarify"}"""))

    @Test fun `escapes and unicode in strings`() = assertEquals(
        listOf(ToolCall("x", mapOf("s" to "a\"b\\c\nदो"))), ToolCallParser.parse("""{"name":"x","arguments":{"s":"a\"b\\c\nदो"}}"""))

    @Test fun `malformed is null`() {
        listOf("", "set_ac(25)", "[{\"name\":\"set_ac\",\"arguments\":{\"temp\":25}", "{\"arguments\":{}}", "[1,2]",
            "{\"name\":5}", "{\"name\":\"x\",\"arguments\":[1]}", "[{\"name\":\"x\"}] trailing", "{\"name\":\"x\",\"arguments\":\"not json\"}")
            .forEach { assertNull(ToolCallParser.parse(it), it) }
    }

    @Test fun `an empty array is an empty plan, which the validator then refuses`() =
        assertEquals(emptyList(), ToolCallParser.parse("[]"))

    @Test fun `deep nesting is refused, not a crash`() = assertNull(ToolCallParser.parse("[".repeat(10_000)))
}
