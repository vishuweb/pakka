package app.pakka.core.nlu

import app.pakka.core.model.AcField
import app.pakka.core.model.AcMode
import app.pakka.core.model.AcPatch
import app.pakka.core.model.AcState
import app.pakka.core.model.Plan
import app.pakka.core.model.PlanSource
import app.pakka.core.model.Step
import app.pakka.core.safety.Check
import app.pakka.core.safety.Limits
import java.time.LocalTime

enum class ClarifyReason { DEVICE, VALUE, OUT_OF_RANGE, NOT_SUPPORTED, HEARD_NOTHING }

sealed interface Validation {
    data class Ok(val plan: Plan) : Validation

    /** [phraseId], when set, replaces the reason's usual line (for example "off_time_range" or "sleep_nahi"). */
    data class Clarify(val reason: ClarifyReason, val phraseId: String? = null) : Validation
}

/**
 * What a plan is built against. [base] is the AC state from the display read and Pakka's log (null: no reading);
 * [lastConfirmed] the last state a display or beep confirmed; [local] the wall-clock time at [nowMs].
 */
data class PlanContext(
    val base: AcState?,
    val lastConfirmed: AcState?,
    val nowMs: Long,
    val local: LocalTime,
    val night: Boolean,
    val acSupports: Set<AcField>,
)

/** Checks model output against the tool schema and the rules of FR-NLU-4; anything doubtful becomes a Clarify. */
object Validator {
    const val MAX_CALLS = 5

    fun validate(calls: List<ToolCall>, ctx: PlanContext): Validation {
        if (calls.isEmpty() || calls.size > MAX_CALLS) return clarify(ClarifyReason.VALUE)

        // 1. Names, argument keys, types and enum values.
        val typed = ArrayList<Pair<String, Map<String, Any>>>()
        for (c in calls) {
            val spec = ToolSchema.byName[c.name] ?: return clarify(ClarifyReason.VALUE)
            if (!spec.params.keys.containsAll(c.args.keys)) return clarify(ClarifyReason.VALUE)
            val args = LinkedHashMap<String, Any>()
            for ((k, p) in spec.params) {
                val raw = c.args[k]
                if (raw == null) { if (p.required) return clarify(ClarifyReason.VALUE) else continue }
                args[k] = when (p.type) {
                    "integer" -> wholeNumber(raw) ?: return clarify(ClarifyReason.VALUE)
                    else -> (raw as? String)?.uppercase()?.takeIf { it in p.values!! } ?: return clarify(ClarifyReason.VALUE)
                }
            }
            typed += c.name to args
        }

        // 2. ask_clarify wins.
        typed.firstOrNull { it.first == "ask_clarify" }?.let { return clarify(ClarifyReason.valueOf(it.second["reason"] as String)) }

        // 3. At most one call per setting.
        if (typed.map { it.first }.toSet().size != typed.size) return clarify(ClarifyReason.VALUE)

        // 4. Ranges: a temperature outside 18..30 is OUT_OF_RANGE (spoken limit); any other bad number is a model error.
        for ((name, args) in typed) for ((k, v) in args) {
            val range = ToolSchema.byName.getValue(name).params.getValue(k).range ?: continue
            if ((v as Int) !in range) return clarify(if (name == "set_ac" && k == "temp") ClarifyReason.OUT_OF_RANGE else ClarifyReason.VALUE)
        }

        val by = typed.toMap()
        fun state(tool: String): Boolean? = (by[tool]?.get("state") as String?)?.let { it == "ON" }

        // 5. Calls that contradict each other.
        if (state("ac_power") == false && ("set_ac" in by || state("ac_sleep") == true || "ac_off_at" in by)) return clarify(ClarifyReason.VALUE)
        if (state("fan_power") == false && "fan_speed" in by) return clarify(ClarifyReason.VALUE)
        if (state("tv_power") == false && ("tv_volume" in by || "tv_fav" in by)) return clarify(ClarifyReason.VALUE)

        // 6. Night rules: the model may not turn the TV on at night (FR-NLU-4).
        if (state("tv_power") == true && ctx.night) return clarify(ClarifyReason.VALUE)

        val d = Draft(ctx)
        by["set_ac"]?.let { a -> d.acTemp = a["temp"] as Int; d.acMode = (a["mode"] as String?)?.let { AcMode.valueOf(it) } }
        d.acPower = state("ac_power")
        d.acSleep = state("ac_sleep")
        by["ac_off_at"]?.let { a -> d.offAtMs = OffTime.nextClockHour(a["hour"] as Int, ctx) }
        d.fanLevel = by["fan_speed"]?.get("level") as Int?
        d.fanOn = state("fan_power")
        d.tvOn = state("tv_power")
        d.tvUp = (by["tv_volume"]?.get("direction") as String?)?.let { it == "UP" }
        d.tvSlot = by["tv_fav"]?.get("slot") as Int?
        return d.build(PlanSource.MODEL)
    }

    private fun clarify(r: ClarifyReason) = Validation.Clarify(r)

    /**
     * A JSON number with no fractional part, as an Int; anything else (25.5, "25", true) is null. Any [Number] counts:
     * on the phone, LiteRT-LM hands over Gson's LazilyParsedNumber, which is none of the boxed types.
     */
    private fun wholeNumber(v: Any): Int? = when (v) {
        is Int -> v
        is Long -> if (v in Int.MIN_VALUE..Int.MAX_VALUE) v.toInt() else null
        is Short -> v.toInt()
        is Byte -> v.toInt()
        is Number -> runCatching { v.toDouble() }.getOrNull()?.let { d -> if (d % 1.0 == 0.0 && d in -1e9..1e9) d.toInt() else null }
        else -> null
    }
}

/** Off-time arithmetic on the context's wall clock; no time zone needed. */
internal object OffTime {
    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 24 * HOUR_MS

    /** The next time (strictly after now) the clock shows [hour] (1..12) o'clock, am or pm, whichever comes first. */
    fun nextClockHour(hour: Int, ctx: PlanContext): Long =
        ctx.nowMs + minOf(untilHour24(hour % 12, ctx), untilHour24(hour % 12 + 12, ctx))

    /** The next time (strictly after now) the clock shows [hour24]:00, for example the routine's 04:00. */
    fun next24(hour24: Int, ctx: PlanContext): Long = ctx.nowMs + untilHour24(hour24, ctx)

    private fun untilHour24(h: Int, ctx: PlanContext): Long {
        val d = Math.floorMod(h * HOUR_MS - ctx.local.toNanoOfDay() / 1_000_000, DAY_MS)
        return if (d == 0L) DAY_MS else d
    }

    fun inHours(hours: Int, ctx: PlanContext): Long = ctx.nowMs + hours * HOUR_MS
}

/** Collects what was asked, then turns it into ordered steps: TV, fan, AC, off-time. Shared by the model and grammar paths. */
internal class Draft(private val ctx: PlanContext) {
    var acTemp: Int? = null
    var acMode: AcMode? = null
    var acPower: Boolean? = null
    var acSleep: Boolean? = null
    var offAtMs: Long? = null
    var fanLevel: Int? = null
    var fanOn: Boolean? = null
    var tvOn: Boolean? = null
    var tvUp: Boolean? = null
    var tvSlot: Int? = null
    var tvFix = false

    /** Overrides the usual base (display read, then last confirmed, then COMFORT). */
    var base: AcState? = null
    val notes = ArrayList<String>()

    fun build(source: PlanSource): Validation {
        val supports = ctx.acSupports
        acTemp?.let { t ->
            if (AcField.TEMP !in supports) return Validation.Clarify(ClarifyReason.NOT_SUPPORTED)
            if (Limits.checkTemp(t) != Check.Ok) return Validation.Clarify(ClarifyReason.OUT_OF_RANGE)
        }
        if (acMode != null && acMode != AcMode.COOL && AcField.MODE !in supports) return Validation.Clarify(ClarifyReason.NOT_SUPPORTED)
        var sleep = acSleep
        if (sleep != null && AcField.SLEEP !in supports) {
            if (sleep) notes += "sleep_nahi"
            sleep = null
        }
        offAtMs?.let { at ->
            if (Limits.checkOffTime(ctx.nowMs, at) != Check.Ok) return Validation.Clarify(ClarifyReason.OUT_OF_RANGE, "off_time_range")
        }

        val steps = ArrayList<Step>()
        if (tvFix) steps += Step.TvFix
        tvOn?.let { steps += Step.TvPower(it) }
        tvSlot?.let { steps += Step.TvFav(it) }
        tvUp?.let { steps += Step.TvVolume(up = it) }
        val level = fanLevel
        if (level != null) steps += Step.FanSpeed(level) else fanOn?.let { steps += Step.FanPower(it) }
        if (acTemp != null || acMode != null || acPower != null || sleep != null) {
            val from = base ?: ctx.base ?: ctx.lastConfirmed ?: AcState.COMFORT
            // Setting a temperature, a mode or sleep on means "run at that"; sleep off alone keeps the power as it is.
            val power = acPower ?: if (acTemp != null || acMode != null || sleep == true) true else from.power
            steps += Step.AcSet(from.with(AcPatch(power = power, mode = acMode, tempC = acTemp, sleep = sleep)))
        }
        offAtMs?.let { steps += Step.AcOffAt(it) }

        if (steps.isEmpty()) return Validation.Clarify(ClarifyReason.NOT_SUPPORTED, notes.firstOrNull())
        return Validation.Ok(Plan(steps, source, notes.toList()))
    }
}
