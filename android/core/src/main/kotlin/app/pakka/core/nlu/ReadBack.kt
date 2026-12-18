package app.pakka.core.nlu

import app.pakka.core.model.AcMode
import app.pakka.core.model.Plan
import app.pakka.core.model.Step
import java.time.Duration

enum class DayPart { SUBAH, DOPAHAR, SHAAM, RAAT }

/** One recorded piece of speech: a phrase from the copy deck, a number, or a clock hour ("subah 4 baje"). */
sealed interface Clip {
    data class Phrase(val id: String) : Clip
    data class Num(val n: Int) : Clip
    data class Hour(val h: Int, val part: DayPart) : Clip
}

/**
 * Builds what Pakka says from fixed clips (FR-NLU-7), never from model text.
 * Phrase IDs and their lines are in the UI-UX copy deck §5.2; plan 2 A6 checks each ID has a recording.
 */
object ReadBack {
    val ALL_PHRASE_IDS: Set<String> = setOf(
        // read-back fragments (V03)
        "ac", "ac_band", "sone_wala", "mode_dry", "mode_fan", "band", "ghante_baad", "pankha", "pankha_band", "pankha_chalu",
        "tv_band", "tv_chalu", "awaaz_zyada", "awaaz_kam", "channel", "tv_theek", "haan_ho_to_button",
        // notes for something asked but left out (V26, V27)
        "sleep_nahi", "off_time_nahi",
        // clarify lines (V05, V23, V28-V30)
        "samajh_nahi", "kaunsa", "temp_range", "off_time_range", "help_scope",
    )

    fun forPlan(p: Plan, ctx: PlanContext): List<Clip> {
        val out = ArrayList<Clip>()
        for (s in p.steps) when (s) {
            is Step.AcSet -> {
                val t = s.target
                if (!t.power) out += phrase("ac_band") else {
                    out += phrase("ac"); out += Clip.Num(t.tempC)
                    when (t.mode) { AcMode.DRY -> out += phrase("mode_dry"); AcMode.FAN -> out += phrase("mode_fan"); AcMode.COOL -> Unit }
                    if (t.sleep) out += phrase("sone_wala")
                }
            }
            is Step.AcOffAt -> {
                val ahead = s.atEpochMs - ctx.nowMs
                val at = ctx.local.plus(Duration.ofMillis(ahead))
                if (at.minute == 0 && at.second == 0) out += hourClip(at.hour)
                else { out += Clip.Num(Math.round(ahead / 3_600_000.0).toInt()); out += phrase("ghante_baad") }
                out += phrase("band")
            }
            is Step.FanSpeed -> { out += phrase("pankha"); out += Clip.Num(s.level) }
            is Step.FanPower -> out += phrase(if (s.on) "pankha_chalu" else "pankha_band")
            is Step.TvPower -> out += phrase(if (s.on) "tv_chalu" else "tv_band")
            is Step.TvVolume -> out += phrase(if (s.up) "awaaz_zyada" else "awaaz_kam")
            is Step.TvFav -> { out += phrase("channel"); out += Clip.Num(s.slot) }
            Step.TvFix -> out += phrase("tv_theek")
        }
        p.notes.forEach { out += phrase(it) }
        out += phrase("haan_ho_to_button")
        return out
    }

    fun forClarify(r: ClarifyReason): List<Clip> = listOf(
        phrase(
            when (r) {
                ClarifyReason.DEVICE -> "kaunsa"
                ClarifyReason.VALUE, ClarifyReason.HEARD_NOTHING -> "samajh_nahi"
                ClarifyReason.OUT_OF_RANGE -> "temp_range"
                ClarifyReason.NOT_SUPPORTED -> "help_scope"
            },
        ),
    )

    fun forClarify(c: Validation.Clarify): List<Clip> = c.phraseId?.let { listOf(phrase(it)) } ?: forClarify(c.reason)

    /** 04-11 subah, 12-15 dopahar, 16-19 shaam, 20-03 raat; 0 and 12 are said as 12. */
    fun hourClip(h24: Int): Clip.Hour {
        val part = when (h24) { in 4..11 -> DayPart.SUBAH; in 12..15 -> DayPart.DOPAHAR; in 16..19 -> DayPart.SHAAM; else -> DayPart.RAAT }
        return Clip.Hour(if (h24 % 12 == 0) 12 else h24 % 12, part)
    }

    private fun phrase(id: String): Clip.Phrase {
        check(id in ALL_PHRASE_IDS) { "phrase $id is not in the copy deck list" }
        return Clip.Phrase(id)
    }
}
