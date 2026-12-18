package app.pakka.core.nlu

import app.pakka.core.model.AcField
import app.pakka.core.model.AcMode
import app.pakka.core.model.AcState
import app.pakka.core.model.CommandIntent
import app.pakka.core.model.Plan
import app.pakka.core.model.PlanSource
import app.pakka.core.model.Step
import app.pakka.core.nlu.Contexts.HOUR
import app.pakka.core.nlu.Contexts.NOW
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReadBackTest {
    private val ctx = Contexts.at(22, 40)
    private val yes = Clip.Phrase("haan_ho_to_button")

    @Test fun `read-back is clips, ends with the yes prompt`() {
        val clips = ReadBack.forPlan(Plan(listOf(Step.AcSet(AcState.COMFORT.copy(tempC = 25)), Step.FanSpeed(2)), PlanSource.MODEL), ctx)
        assertEquals(listOf(Clip.Phrase("ac"), Clip.Num(25), Clip.Phrase("pankha"), Clip.Num(2),
            Clip.Phrase("haan_ho_to_button")), clips)   // "AC 25, pankha 2. Haan ho to button phir dabaiye." (UI-UX §5.2)
    }

    @Test fun `the bedtime routine reads back like V03`() {
        val plan = (PlanBuilder.fromRoutine(Routine.SLEEP, ctx) as Validation.Ok).plan
        // "TV band, pankha 2, AC 26 sone wala, subah 4 baje band. Haan ho to button phir dabaiye."
        assertEquals(listOf(Clip.Phrase("tv_band"), Clip.Phrase("pankha"), Clip.Num(2), Clip.Phrase("ac"), Clip.Num(26),
            Clip.Phrase("sone_wala"), Clip.Hour(4, DayPart.SUBAH), Clip.Phrase("band"), yes), ReadBack.forPlan(plan, ctx))
    }

    @Test fun `the routine by day adds V27 before the yes prompt`() {
        val day = Contexts.at(14, 0)
        val plan = (PlanBuilder.fromRoutine(Routine.SLEEP, day) as Validation.Ok).plan
        val clips = ReadBack.forPlan(plan, day)
        assertEquals(listOf(Clip.Phrase("off_time_nahi"), yes), clips.takeLast(2))
    }

    @Test fun `an off-time in so many hours reads back as hours from now`() {
        val plan = Plan(listOf(Step.AcOffAt(NOW + 2 * HOUR)), PlanSource.GRAMMAR)
        assertEquals(listOf(Clip.Num(2), Clip.Phrase("ghante_baad"), Clip.Phrase("band"), yes), ReadBack.forPlan(plan, ctx))
    }

    @Test fun `clock hours get the right part of the day`() {
        fun hourClip(h: Int): Clip {
            val c = Contexts.at(h, 0)
            // an off-time exactly 1 h ahead lands on the clock hour h + 1
            return ReadBack.forPlan(Plan(listOf(Step.AcOffAt(NOW + HOUR)), PlanSource.GRAMMAR), c).first()
        }
        assertEquals(Clip.Hour(12, DayPart.RAAT), hourClip(23))
        assertEquals(Clip.Hour(4, DayPart.SUBAH), hourClip(3))
        assertEquals(Clip.Hour(12, DayPart.DOPAHAR), hourClip(11))
        assertEquals(Clip.Hour(4, DayPart.SHAAM), hourClip(15))
        assertEquals(Clip.Hour(11, DayPart.RAAT), hourClip(22))
        assertEquals(Clip.Hour(8, DayPart.RAAT), hourClip(19))
    }

    @Test fun `AC off, modes and other devices`() {
        fun rb(vararg s: Step) = ReadBack.forPlan(Plan(s.toList(), PlanSource.MODEL), Contexts.at(15, 0)).dropLast(1)
        assertEquals(listOf(Clip.Phrase("ac_band")), rb(Step.AcSet(AcState.COMFORT.copy(power = false))))
        assertEquals(listOf(Clip.Phrase("ac"), Clip.Num(24), Clip.Phrase("mode_dry")), rb(Step.AcSet(AcState.COMFORT.copy(tempC = 24, mode = AcMode.DRY))))
        assertEquals(listOf(Clip.Phrase("ac"), Clip.Num(24), Clip.Phrase("mode_fan")), rb(Step.AcSet(AcState.COMFORT.copy(tempC = 24, mode = AcMode.FAN))))
        assertEquals(listOf(Clip.Phrase("pankha_band"), Clip.Phrase("pankha_chalu")), rb(Step.FanPower(false), Step.FanPower(true)))
        assertEquals(listOf(Clip.Phrase("tv_band"), Clip.Phrase("tv_chalu")), rb(Step.TvPower(false), Step.TvPower(true)))
        assertEquals(listOf(Clip.Phrase("awaaz_zyada"), Clip.Phrase("awaaz_kam")), rb(Step.TvVolume(true), Step.TvVolume(false)))
        assertEquals(listOf(Clip.Phrase("channel"), Clip.Num(3)), rb(Step.TvFav(3)))
    }

    @Test fun `each clarify reason has its fixed line`() {
        assertEquals(listOf(Clip.Phrase("kaunsa")), ReadBack.forClarify(ClarifyReason.DEVICE))
        assertEquals(listOf(Clip.Phrase("samajh_nahi")), ReadBack.forClarify(ClarifyReason.VALUE))
        assertEquals(listOf(Clip.Phrase("temp_range")), ReadBack.forClarify(ClarifyReason.OUT_OF_RANGE))
        assertEquals(listOf(Clip.Phrase("help_scope")), ReadBack.forClarify(ClarifyReason.NOT_SUPPORTED))
    }

    @Test
    fun theTvRescueReadsBackAsItsOwnFragment() {
        val p = Plan(listOf(Step.TvFix), PlanSource.GRAMMAR)
        assertEquals(listOf(Clip.Phrase("tv_theek"), Clip.Phrase("haan_ho_to_button")), ReadBack.forPlan(p, Contexts.at(15, 0)))
        assertTrue("tv_theek" in ReadBack.ALL_PHRASE_IDS)
        assertEquals(listOf(Clip.Phrase("samajh_nahi")), ReadBack.forClarify(ClarifyReason.HEARD_NOTHING))
        assertEquals(listOf(Clip.Phrase("off_time_range")),
            ReadBack.forClarify(Validation.Clarify(ClarifyReason.OUT_OF_RANGE, "off_time_range")))
        assertEquals(listOf(Clip.Phrase("temp_range")), ReadBack.forClarify(Validation.Clarify(ClarifyReason.OUT_OF_RANGE)))
    }

    @Test fun `every phrase the core can emit is in ALL_PHRASE_IDS`() {
        val emitted = HashSet<String>()
        fun add(clips: List<Clip>) = clips.filterIsInstance<Clip.Phrase>().forEach { emitted += it.id }
        for (r in ClarifyReason.entries) add(ReadBack.forClarify(r))
        val contexts = listOf(Contexts.at(22, 40), Contexts.at(14, 0), Contexts.at(15, 0, supports = Contexts.ALL - AcField.SLEEP),
            Contexts.at(23, 0, base = null, lastConfirmed = null))
        for (c in contexts) {
            val results = Routine.entries.map { PlanBuilder.fromRoutine(it, c) } +
                CommandIntent.entries.flatMap { i ->
                    listOf(emptyMap(), mapOf("temp" to 25, "level" to 2, "slot" to 1), mapOf("hour" to 4), mapOf("hours" to 2), mapOf("hours" to 11), mapOf("temp" to 40))
                        .map { PlanBuilder.fromIntent(Understood.Matched(i, it), c) }
                }
            for (r in results) when (r) {
                is Validation.Ok -> add(ReadBack.forPlan(r.plan, c))
                is Validation.Clarify -> add(ReadBack.forClarify(r))
            }
        }
        add(ReadBack.forPlan(Plan(listOf(Step.AcSet(AcState.COMFORT.copy(mode = AcMode.DRY)), Step.AcSet(AcState.COMFORT.copy(mode = AcMode.FAN)),
            Step.FanPower(true), Step.FanPower(false), Step.TvPower(true), Step.TvVolume(true), Step.TvVolume(false), Step.TvFav(2)),
            PlanSource.MODEL), Contexts.at(15, 0)))
        val missing = emitted - ReadBack.ALL_PHRASE_IDS
        assertTrue(missing.isEmpty(), "not in ALL_PHRASE_IDS: $missing")
        assertEquals(ReadBack.ALL_PHRASE_IDS, emitted, "ALL_PHRASE_IDS lists phrases nothing emits")
    }
}
