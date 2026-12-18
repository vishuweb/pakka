package app.pakka.core.tv

/**
 * FR-TV-2 and FR-TV-3 on mic levels (dBFS, as `LevelMeter` reads them). The thresholds are first guesses for a phone
 * about 3 m from a TV at its usual volume; they are tuned on a real TV (BUILD-LOG, A14 device checks).
 */
object SoundCheck {
    /** At or above this the TV is taken to be making sound. */
    const val PRESENT_DB = -50.0

    /** The change that confirms TV power: the sound starting or stopping (FR-TV-3). */
    const val POWER_CHANGE_DB = 6.0

    /** The change that confirms a few volume steps. */
    const val VOLUME_CHANGE_DB = 2.0

    fun present(db: Double): Boolean = db >= PRESENT_DB

    /**
     * FR-TV-2 and FR-SAFE-5: a power toggle goes only when the sound says the TV is in the opposite state; with no
     * reading ([soundPresent] null) it never goes. A discrete on or off code always goes: sending it twice is harmless.
     */
    fun shouldSendPower(on: Boolean, discrete: Boolean, soundPresent: Boolean?): Boolean =
        discrete || (soundPresent != null && soundPresent != on)

    /** Did the level move by at least [minDb] in the expected direction? */
    fun moved(beforeDb: Double, afterDb: Double, up: Boolean, minDb: Double): Boolean =
        if (up) afterDb - beforeDb >= minDb else beforeDb - afterDb >= minDb
}
