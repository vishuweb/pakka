package app.pakka.core.model

enum class AcMode { COOL, DRY, FAN }

enum class FanLevel { AUTO, LOW, MID, HIGH }

enum class AcField { POWER, MODE, TEMP, FAN, SWING, SLEEP, OFF_TIMER }

data class AcState(
    val power: Boolean,
    val mode: AcMode,
    val tempC: Int,
    val fan: FanLevel,
    val swing: Boolean,
    val sleep: Boolean,
) {
    /** Requested fields win; the rest come from the base. */
    fun with(requested: AcPatch): AcState = AcState(
        power = requested.power ?: power,
        mode = requested.mode ?: mode,
        tempC = requested.tempC ?: tempC,
        fan = fan,
        swing = swing,
        sleep = requested.sleep ?: sleep,
    )

    companion object {
        /** Power on, COOL, 26, AUTO, swing off, sleep off. */
        val COMFORT: AcState = AcState(
            power = true,
            mode = AcMode.COOL,
            tempC = 26,
            fan = FanLevel.AUTO,
            swing = false,
            sleep = false,
        )
    }
}

data class AcPatch(
    val power: Boolean? = null,
    val mode: AcMode? = null,
    val tempC: Int? = null,
    val sleep: Boolean? = null,
)