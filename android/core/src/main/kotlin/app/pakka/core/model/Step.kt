package app.pakka.core.model

sealed interface Step {
    data class AcSet(val target: AcState) : Step

    data class AcOffAt(val atEpochMs: Long) : Step

    /** Speed 1..5. */
    data class FanSpeed(val level: Int) : Step

    data class FanPower(val on: Boolean) : Step

    /** FR-TV-5, "TV theek karo": the rescue routine, each step only while the TV makes no sound. */
    data object TvFix : Step

    /** Target state, sound-checked before any toggle (FR-TV-2). */
    data class TvPower(val on: Boolean) : Step

    data class TvVolume(val up: Boolean, val steps: Int = 3) : Step

    /** Favourite slot 1..5. */
    data class TvFav(val slot: Int) : Step
}

enum class PlanSource { GRAMMAR, MODEL, ROUTINE, RESTORE }

/** [notes] are phrase IDs the read-back adds before the yes prompt, for something asked but left out (V26, V27). */
data class Plan(val steps: List<Step>, val source: PlanSource, val notes: List<String> = emptyList())