package app.pakka.core.nlu

import app.pakka.core.model.AcField
import app.pakka.core.model.AcMode
import app.pakka.core.model.AcState
import app.pakka.core.model.CommandIntent
import app.pakka.core.model.Plan
import app.pakka.core.model.PlanSource
import app.pakka.core.model.Step
import app.pakka.core.nlu.Contexts.HOUR
import app.pakka.core.nlu.Contexts.MIN
import app.pakka.core.nlu.Contexts.NOW
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class PlanBuilderTest {
    private fun m(intent: CommandIntent, vararg slots: Pair<String, Int>) = Understood.Matched(intent, mapOf(*slots))
    private fun steps(r: Validation): List<Step> { assertIs<Validation.Ok>(r); return r.plan.steps }
    private val sleepAc = AcState.COMFORT.copy(sleep = true)

    @Test fun `relative command without a base uses last confirmed at night and asks by day`() {
        val last = AcState.COMFORT.copy(tempC = 27)
        val night = Contexts.at(23, 0, base = null, lastConfirmed = last)
        assertEquals(listOf(Step.AcSet(last.copy(tempC = 26))), steps(PlanBuilder.fromIntent(m(CommandIntent.AC_COOLER), night)))
        val day = Contexts.at(15, 0, base = null, lastConfirmed = last)
        assertEquals(Validation.Clarify(ClarifyReason.VALUE), PlanBuilder.fromIntent(m(CommandIntent.AC_COOLER), day))
        assertEquals(Validation.Clarify(ClarifyReason.VALUE),
            PlanBuilder.fromIntent(m(CommandIntent.AC_WARMER), Contexts.at(23, 0, base = null, lastConfirmed = null)))
    }

    @Test fun `relative command with a display read moves one degree from it`() {
        val ctx = Contexts.at(15, 0, base = AcState.COMFORT.copy(tempC = 24), lastConfirmed = AcState.COMFORT)
        assertEquals(listOf(Step.AcSet(AcState.COMFORT.copy(tempC = 23))), steps(PlanBuilder.fromIntent(m(CommandIntent.AC_COOLER), ctx)))
        assertEquals(listOf(Step.AcSet(AcState.COMFORT.copy(tempC = 25))), steps(PlanBuilder.fromIntent(m(CommandIntent.AC_WARMER), ctx)))
    }

    @Test fun `relative command past the limits is out of range`() {
        val ctx = Contexts.at(15, 0, base = AcState.COMFORT.copy(tempC = 18))
        assertEquals(Validation.Clarify(ClarifyReason.OUT_OF_RANGE), PlanBuilder.fromIntent(m(CommandIntent.AC_COOLER), ctx))
    }

    @Test fun `bedtime routine at night`() {
        val r = PlanBuilder.fromRoutine(Routine.SLEEP, Contexts.at(22, 40))
        assertEquals(Validation.Ok(Plan(listOf(Step.TvPower(false), Step.FanSpeed(2), Step.AcSet(sleepAc),
            Step.AcOffAt(NOW + 5 * HOUR + 20 * MIN)), PlanSource.ROUTINE)), r)
    }

    @Test fun `bedtime routine at 14_00 leaves out the 04_00 off-time and says so`() {
        val r = PlanBuilder.fromRoutine(Routine.SLEEP, Contexts.at(14, 0))
        assertEquals(Validation.Ok(Plan(listOf(Step.TvPower(false), Step.FanSpeed(2), Step.AcSet(sleepAc)),
            PlanSource.ROUTINE, listOf("off_time_nahi"))), r)
    }

    @Test fun `bedtime routine at 03_40 is too close to 04_00, so no off-time`() {
        val r = PlanBuilder.fromRoutine(Routine.SLEEP, Contexts.at(3, 40))
        assertEquals(listOf("off_time_nahi"), (r as Validation.Ok).plan.notes)
    }

    @Test fun `the routine sets COOL 26 from any starting state`() {
        val base = AcState(power = false, mode = AcMode.DRY, tempC = 22, fan = AcState.COMFORT.fan, swing = true, sleep = false)
        val r = PlanBuilder.fromRoutine(Routine.SLEEP, Contexts.at(22, 40, base = base))
        assertEquals(Step.AcSet(base.copy(power = true, mode = AcMode.COOL, tempC = 26, sleep = true)), steps(r)[2])
    }

    @Test fun `off_at hour maps to the next occurrence`() {
        val late = PlanBuilder.fromIntent(m(CommandIntent.AC_OFF_AT, "hour" to 4), Contexts.at(22, 40))
        assertEquals(listOf(Step.AcOffAt(NOW + 5 * HOUR + 20 * MIN)), steps(late))
        val noon = PlanBuilder.fromIntent(m(CommandIntent.AC_OFF_AT, "hour" to 4), Contexts.at(13, 0))
        assertEquals(listOf(Step.AcOffAt(NOW + 3 * HOUR)), steps(noon))
    }

    @Test fun `off in so many hours`() {
        val r = PlanBuilder.fromIntent(m(CommandIntent.AC_OFF_AT, "hours" to 2), Contexts.at(22, 40))
        assertEquals(listOf(Step.AcOffAt(NOW + 2 * HOUR)), steps(r))
        assertEquals(Validation.Clarify(ClarifyReason.OUT_OF_RANGE, "off_time_range"),
            PlanBuilder.fromIntent(m(CommandIntent.AC_OFF_AT, "hours" to 11), Contexts.at(22, 40)))
    }

    @Test fun `encoder without sleep leaves sleep out and says so`() {
        val r = PlanBuilder.fromRoutine(Routine.SLEEP, Contexts.at(22, 40, supports = Contexts.ALL - AcField.SLEEP))
        assertEquals(Validation.Ok(Plan(listOf(Step.TvPower(false), Step.FanSpeed(2), Step.AcSet(AcState.COMFORT),
            Step.AcOffAt(NOW + 5 * HOUR + 20 * MIN)), PlanSource.ROUTINE, listOf("sleep_nahi"))), r)
        assertEquals(Validation.Clarify(ClarifyReason.NOT_SUPPORTED, "sleep_nahi"),
            PlanBuilder.fromIntent(m(CommandIntent.AC_SLEEP_ON), Contexts.at(22, 40, supports = Contexts.ALL - AcField.SLEEP)))
    }

    @Test fun `wake routine turns the AC off and the fan to 3`() =
        assertEquals(listOf(Step.FanSpeed(3), Step.AcSet(AcState.COMFORT.copy(power = false))),
            steps(PlanBuilder.fromRoutine(Routine.WAKE, Contexts.at(7, 0))))

    @Test fun `temperature from the grammar is range-checked`() {
        assertEquals(Validation.Clarify(ClarifyReason.OUT_OF_RANGE), PlanBuilder.fromIntent(m(CommandIntent.AC_SET_TEMP, "temp" to 16), Contexts.at(15, 0)))
        val off = AcState.COMFORT.copy(power = false)
        assertEquals(listOf(Step.AcSet(AcState.COMFORT.copy(tempC = 24))),
            steps(PlanBuilder.fromIntent(m(CommandIntent.AC_SET_TEMP, "temp" to 24), Contexts.at(15, 0, base = off))))
    }

    @Test fun `AC on is COOL at the last setpoint, or 26`() {
        val dry = AcState.COMFORT.copy(power = false, mode = AcMode.DRY, tempC = 24)
        assertEquals(listOf(Step.AcSet(dry.copy(power = true, mode = AcMode.COOL))),
            steps(PlanBuilder.fromIntent(m(CommandIntent.AC_ON), Contexts.at(15, 0, base = dry))))
        assertEquals(listOf(Step.AcSet(AcState.COMFORT)),
            steps(PlanBuilder.fromIntent(m(CommandIntent.AC_ON), Contexts.at(15, 0, base = null, lastConfirmed = null))))
    }

    @Test fun `AC off`() = assertEquals(listOf(Step.AcSet(AcState.COMFORT.copy(power = false))),
        steps(PlanBuilder.fromIntent(m(CommandIntent.AC_OFF), Contexts.at(15, 0))))

    @Test fun `fan and TV intents`() {
        val c = Contexts.at(15, 0)
        assertEquals(listOf(Step.FanSpeed(4)), steps(PlanBuilder.fromIntent(m(CommandIntent.FAN_SPEED, "level" to 4), c)))
        assertEquals(listOf(Step.FanPower(false)), steps(PlanBuilder.fromIntent(m(CommandIntent.FAN_OFF), c)))
        assertEquals(listOf(Step.FanPower(true)), steps(PlanBuilder.fromIntent(m(CommandIntent.FAN_ON), c)))
        assertEquals(listOf(Step.TvPower(false)), steps(PlanBuilder.fromIntent(m(CommandIntent.TV_OFF), c)))
        assertEquals(listOf(Step.TvPower(true)), steps(PlanBuilder.fromIntent(m(CommandIntent.TV_ON), c)))
        assertEquals(listOf(Step.TvVolume(up = true)), steps(PlanBuilder.fromIntent(m(CommandIntent.TV_VOL_UP), c)))
        assertEquals(listOf(Step.TvVolume(up = false)), steps(PlanBuilder.fromIntent(m(CommandIntent.TV_VOL_DOWN), c)))
        assertEquals(listOf(Step.TvFav(3)), steps(PlanBuilder.fromIntent(m(CommandIntent.TV_FAV, "slot" to 3), c)))
    }

    @Test fun `grammar plans are marked as grammar, routines as routine`() {
        assertEquals(PlanSource.GRAMMAR, (PlanBuilder.fromIntent(m(CommandIntent.FAN_ON), Contexts.at(15, 0)) as Validation.Ok).plan.source)
        assertEquals(PlanSource.ROUTINE, (PlanBuilder.fromIntent(m(CommandIntent.ROUTINE_SLEEP), Contexts.at(22, 40)) as Validation.Ok).plan.source)
    }

    @Test fun `the TV rescue is a plan, so it is read back and needs the yes`() =
        assertEquals(listOf(Step.TvFix), (PlanBuilder.fromIntent(m(CommandIntent.TV_FIX), Contexts.at(15, 0)) as Validation.Ok).plan.steps)

    @Test fun `intents the dock handles never become plans`() =
        listOf(CommandIntent.YES, CommandIntent.NO, CommandIntent.REPEAT, CommandIntent.HELP, CommandIntent.AC_STATUS)
            .forEach { assertEquals(Validation.Clarify(ClarifyReason.NOT_SUPPORTED), PlanBuilder.fromIntent(m(it), Contexts.at(15, 0)), it.name) }

    @Test fun `a slot missing from a match is a value problem`() =
        assertEquals(Validation.Clarify(ClarifyReason.VALUE), PlanBuilder.fromIntent(m(CommandIntent.AC_SET_TEMP), Contexts.at(15, 0)))
}
