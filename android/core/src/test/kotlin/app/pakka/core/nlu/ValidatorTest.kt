package app.pakka.core.nlu

import app.pakka.core.model.AcField
import app.pakka.core.model.AcMode
import app.pakka.core.model.AcState
import app.pakka.core.model.Plan
import app.pakka.core.model.PlanSource
import app.pakka.core.model.Step
import app.pakka.core.nlu.Contexts.HOUR
import app.pakka.core.nlu.Contexts.NOW
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ValidatorTest {
    private val ctx = Contexts.at(21, 0)
    private fun v(vararg c: ToolCall, context: PlanContext = ctx) = Validator.validate(c.toList(), context)
    private fun call(name: String, vararg args: Pair<String, Any?>) = ToolCall(name, mapOf(*args))
    private val value = Validation.Clarify(ClarifyReason.VALUE)

    @Test fun `unknown tool, extra key, out of range, HEAT and a sixth call all clarify`() {
        assertIs<Validation.Clarify>(v(ToolCall("open_door", emptyMap())))
        assertIs<Validation.Clarify>(v(ToolCall("set_ac", mapOf("temp" to 25, "note" to "x"))))
        assertEquals(Validation.Clarify(ClarifyReason.OUT_OF_RANGE), v(ToolCall("set_ac", mapOf("temp" to 31))))
        assertIs<Validation.Clarify>(v(ToolCall("set_ac", mapOf("temp" to 25, "mode" to "HEAT"))))
        assertIs<Validation.Clarify>(v(*Array(6) { ToolCall("fan_speed", mapOf("level" to 2)) }))
    }

    @Test fun `temperature below 18 is out of range too`() =
        assertEquals(Validation.Clarify(ClarifyReason.OUT_OF_RANGE), v(call("set_ac", "temp" to 17)))

    @Test fun `ask_clarify wins over other calls`() =
        assertEquals(Validation.Clarify(ClarifyReason.DEVICE), v(call("set_ac", "temp" to 25), call("ask_clarify", "reason" to "DEVICE")))

    @Test fun `ask_clarify wins even over an out-of-range call`() =
        assertEquals(Validation.Clarify(ClarifyReason.DEVICE), v(call("set_ac", "temp" to 35), call("ask_clarify", "reason" to "DEVICE")))

    @Test fun `ask_clarify with an unknown reason is a value problem`() =
        assertEquals(value, v(call("ask_clarify", "reason" to "BORED")))

    @Test fun `two calls for one setting clarify`() =
        assertEquals(value, v(call("set_ac", "temp" to 25), call("set_ac", "temp" to 24)))

    @Test fun `contradicting calls clarify`() {
        assertEquals(value, v(call("ac_power", "state" to "OFF"), call("set_ac", "temp" to 25)))
        assertEquals(value, v(call("ac_power", "state" to "OFF"), call("ac_off_at", "hour" to 4)))
        assertEquals(value, v(call("fan_power", "state" to "OFF"), call("fan_speed", "level" to 2)))
        assertEquals(value, v(call("tv_power", "state" to "OFF"), call("tv_volume", "direction" to "UP")))
    }

    @Test fun `tv on after 22h becomes a question`() {
        assertEquals(value, v(call("tv_power", "state" to "ON"), context = Contexts.at(22, 30)))
        assertIs<Validation.Ok>(v(call("tv_power", "state" to "ON"), context = Contexts.at(19, 0)))
    }

    /** Like Gson's LazilyParsedNumber, which LiteRT-LM puts in a tool call's arguments: a Number that is no boxed type. */
    private class TextNumber(private val text: String) : Number() {
        override fun toDouble() = text.toDouble()
        override fun toFloat() = text.toFloat()
        override fun toLong() = text.toDouble().toLong()
        override fun toInt() = text.toDouble().toInt()
        override fun toShort() = toInt().toShort()
        override fun toByte() = toInt().toByte()
        override fun toString() = text
    }

    @Test fun `an integer argument accepts any whole Number, as the phone's runtime gives it`() {
        assertIs<Validation.Ok>(v(call("set_ac", "temp" to TextNumber("24"))))
        assertIs<Validation.Ok>(v(call("set_ac", "temp" to java.math.BigDecimal("24"))))
        assertIs<Validation.Ok>(v(call("ac_off_at", "hour" to TextNumber("2"))))
        assertEquals(value, v(call("set_ac", "temp" to TextNumber("24.5"))))
        assertEquals(Validation.Clarify(ClarifyReason.OUT_OF_RANGE), v(call("set_ac", "temp" to TextNumber("31"))))
    }

    @Test fun `an integer argument accepts a whole JSON number only`() {
        assertIs<Validation.Ok>(v(call("set_ac", "temp" to 25L)))
        assertIs<Validation.Ok>(v(call("set_ac", "temp" to 25.0)))
        assertEquals(value, v(call("set_ac", "temp" to 25.5)))
        assertEquals(value, v(call("set_ac", "temp" to "25")))
        assertEquals(value, v(call("set_ac", "temp" to null)))
        assertEquals(value, v(call("set_ac", "temp" to true)))
    }

    @Test fun `enum values are case-insensitive, and an optional null is left out`() {
        val ok = v(call("set_ac", "temp" to 24, "mode" to "dry"))
        assertIs<Validation.Ok>(ok)
        assertEquals(AcMode.DRY, (ok.plan.steps.single() as Step.AcSet).target.mode)
        assertIs<Validation.Ok>(v(call("set_ac", "temp" to 24, "mode" to null)))
    }

    @Test fun `a missing required argument or an empty answer clarifies`() {
        assertEquals(value, v(call("set_ac")))
        assertEquals(value, v())
    }

    @Test fun `a bad level or slot is a value problem, not a temperature one`() {
        assertEquals(value, v(call("fan_speed", "level" to 7)))
        assertEquals(value, v(call("tv_fav", "slot" to 0)))
        assertEquals(value, v(call("ac_off_at", "hour" to 13)))
    }

    @Test fun `a valid plan keeps the display's other settings and runs the AC`() {
        val base = AcState.COMFORT.copy(power = false, tempC = 27, swing = true)
        val r = v(call("set_ac", "temp" to 25), call("fan_speed", "level" to 2), context = Contexts.at(21, 0, base = base))
        assertEquals(Validation.Ok(Plan(listOf(Step.FanSpeed(2), Step.AcSet(base.copy(power = true, tempC = 25))), PlanSource.MODEL)), r)
    }

    @Test fun `steps come out in a fixed order, TV, fan, AC, off-time`() {
        val r = v(call("ac_off_at", "hour" to 11), call("set_ac", "temp" to 26), call("fan_speed", "level" to 2),
            call("tv_power", "state" to "OFF"), context = Contexts.at(21, 0))
        assertIs<Validation.Ok>(r)
        assertEquals(listOf(Step.TvPower::class, Step.FanSpeed::class, Step.AcSet::class, Step.AcOffAt::class),
            r.plan.steps.map { it::class })
    }

    @Test fun `ac_off_at maps to the next occurrence of that clock hour`() {
        val r = v(call("ac_off_at", "hour" to 4), context = Contexts.at(13, 0))
        assertEquals(Step.AcOffAt(NOW + 3 * HOUR), (r as Validation.Ok).plan.steps.single())
    }

    @Test fun `an off-time over 10 h away is refused with its own line`() =
        // 15:00 + "2 baje" -> 02:00, 11 h away
        assertEquals(Validation.Clarify(ClarifyReason.OUT_OF_RANGE, "off_time_range"),
            v(call("ac_off_at", "hour" to 2), context = Contexts.at(15, 0)))

    @Test fun `sleep on an AC without sleep mode`() {
        val noSleep = Contexts.at(21, 0, supports = Contexts.ALL - AcField.SLEEP)
        assertEquals(Validation.Clarify(ClarifyReason.NOT_SUPPORTED, "sleep_nahi"), v(call("ac_sleep", "state" to "ON"), context = noSleep))
        val r = v(call("ac_sleep", "state" to "ON"), call("fan_speed", "level" to 2), context = noSleep)
        assertEquals(Validation.Ok(Plan(listOf(Step.FanSpeed(2)), PlanSource.MODEL, listOf("sleep_nahi"))), r)
    }

    @Test fun `a temperature on an AC paired without temperature control is not supported`() =
        assertEquals(Validation.Clarify(ClarifyReason.NOT_SUPPORTED),
            v(call("set_ac", "temp" to 25), context = Contexts.at(21, 0, supports = setOf(AcField.POWER))))

    @Test fun `every tool in the schema has a JSON schema with its arguments`() {
        assertEquals(10, ToolSchema.tools.size)
        for (t in ToolSchema.tools) {
            val s = ToolSchema.jsonSchemaFor(t.name)
            assertTrue(s.startsWith("{\"type\":\"object\""), s)
            t.params.keys.forEach { assertTrue("\"$it\"" in s, "$it missing in $s") }
        }
        assertTrue("\"enum\":[\"COOL\",\"DRY\",\"FAN\"]" in ToolSchema.jsonSchemaFor("set_ac"))
        assertTrue("\"minimum\":18,\"maximum\":30" in ToolSchema.jsonSchemaFor("set_ac"))
        assertTrue("\"required\":[\"temp\"]" in ToolSchema.jsonSchemaFor("set_ac"))
    }
}
