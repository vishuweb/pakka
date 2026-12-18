package app.pakka.core.nlu

import app.pakka.core.model.AcMode
import app.pakka.core.model.AcState
import app.pakka.core.model.CommandIntent
import app.pakka.core.model.PlanSource
import app.pakka.core.safety.Check
import app.pakka.core.safety.Limits

enum class Routine { SLEEP, WAKE }

/** Turns a fixed-phrase match or a routine into a plan, under the same limits as model output. */
object PlanBuilder {
    /** YES, NO, REPEAT, HELP and AC_STATUS are handled by the dock and never become plans. */
    fun fromIntent(m: Understood.Matched, ctx: PlanContext): Validation {
        val d = Draft(ctx)
        fun slot(name: String): Int? = m.slots[name]
        val missing = Validation.Clarify(ClarifyReason.VALUE)
        when (m.intent) {
            CommandIntent.ROUTINE_SLEEP -> return fromRoutine(Routine.SLEEP, ctx)
            CommandIntent.ROUTINE_WAKE -> return fromRoutine(Routine.WAKE, ctx)
            // COOL at the last setpoint (or 26). A temp slot comes only from the day tap offer, V02d "AC 26 pe chalaun?".
            CommandIntent.AC_ON -> { d.acPower = true; d.acMode = AcMode.COOL; slot("temp")?.let { d.acTemp = it } }
            CommandIntent.AC_OFF -> d.acPower = false
            CommandIntent.AC_SET_TEMP -> d.acTemp = slot("temp") ?: return missing
            CommandIntent.AC_COOLER, CommandIntent.AC_WARMER -> {
                // FR-NLU-6: needs a known set temperature. By day without a display read, ask; at night, use the last confirmed state.
                val from = ctx.base ?: (if (ctx.night) ctx.lastConfirmed else null) ?: return missing
                d.base = from
                d.acTemp = from.tempC + if (m.intent == CommandIntent.AC_COOLER) -1 else 1
            }
            CommandIntent.AC_SLEEP_ON -> d.acSleep = true
            CommandIntent.AC_OFF_AT -> d.offAtMs = slot("hour")?.let { OffTime.nextClockHour(it, ctx) }
                ?: slot("hours")?.let { OffTime.inHours(it, ctx) } ?: return missing
            CommandIntent.FAN_SPEED -> d.fanLevel = slot("level") ?: return missing
            CommandIntent.FAN_OFF -> d.fanOn = false
            CommandIntent.FAN_ON -> d.fanOn = true
            CommandIntent.TV_OFF -> d.tvOn = false
            CommandIntent.TV_ON -> d.tvOn = true
            CommandIntent.TV_VOL_UP -> d.tvUp = true
            CommandIntent.TV_VOL_DOWN -> d.tvUp = false
            CommandIntent.TV_FAV -> d.tvSlot = slot("slot") ?: return missing
            CommandIntent.TV_FIX -> d.tvFix = true
            CommandIntent.AC_STATUS, CommandIntent.YES, CommandIntent.NO,
            CommandIntent.REPEAT, CommandIntent.HELP -> return Validation.Clarify(ClarifyReason.NOT_SUPPORTED)
        }
        return d.build(PlanSource.GRAMMAR)
    }

    /**
     * SLEEP: TV off (sent only if its sound says it is on), fan 2, AC COOL 26 with sleep, off at the next 04:00.
     * If 04:00 is not 30 min to 10 h away (FR-SAFE-3), the off-time is left out and the read-back says so (D-21).
     * WAKE: AC off, fan 3.
     */
    fun fromRoutine(r: Routine, ctx: PlanContext): Validation {
        val d = Draft(ctx)
        when (r) {
            Routine.SLEEP -> {
                d.tvOn = false
                d.fanLevel = 2
                d.acPower = true; d.acMode = AcMode.COOL; d.acTemp = AcState.COMFORT.tempC; d.acSleep = true
                val at = OffTime.next24(4, ctx)   // 04:00, never 16:00
                if (Limits.checkOffTime(ctx.nowMs, at) == Check.Ok) d.offAtMs = at else d.notes += "off_time_nahi"
            }
            Routine.WAKE -> {
                d.acPower = false
                d.fanLevel = 3
            }
        }
        return d.build(PlanSource.ROUTINE)
    }
}
