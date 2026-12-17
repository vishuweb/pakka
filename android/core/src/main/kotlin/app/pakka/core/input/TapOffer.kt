package app.pakka.core.input

import app.pakka.core.model.AcState
import app.pakka.core.model.CommandIntent
import app.pakka.core.nlu.Understood
import java.time.LocalTime

/**
 * What a tap with no speech offers (FR-IN-3, J2, D-26): from [eveningFrom] (20:00 by default, set by the family)
 * until 06:00 the bedtime routine (V02, "Sone wala AC lagaun?"); otherwise the AC at 26 (V02d, "AC 26 pe chalaun?").
 * The question is the read-back, so one yes tap runs it.
 */
object TapOffer {
    private val MORNING: LocalTime = LocalTime.of(6, 0)
    private val DEFAULT_EVENING: LocalTime = LocalTime.of(20, 0)

    fun forTime(t: LocalTime, eveningFrom: LocalTime = DEFAULT_EVENING): CommandIntent =
        if (inEvening(t, eveningFrom)) CommandIntent.ROUTINE_SLEEP else CommandIntent.AC_ON

    /** The match to build the plan from, so the plan does exactly what the question said (COOL 26 by day). */
    fun matchFor(t: LocalTime, eveningFrom: LocalTime = DEFAULT_EVENING): Understood.Matched =
        when (forTime(t, eveningFrom)) {
            CommandIntent.ROUTINE_SLEEP -> Understood.Matched(CommandIntent.ROUTINE_SLEEP, emptyMap())
            else -> Understood.Matched(CommandIntent.AC_ON, mapOf("temp" to AcState.COMFORT.tempC))
        }

    private fun inEvening(t: LocalTime, from: LocalTime): Boolean =
        if (from > MORNING) t >= from || t < MORNING else t >= from && t < MORNING
}
