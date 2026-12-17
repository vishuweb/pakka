package app.pakka.core.nlu

import app.pakka.core.model.AcField
import app.pakka.core.model.AcState
import java.time.LocalTime

/** Shared test contexts. nowMs is arbitrary; only differences from it matter. */
internal object Contexts {
    const val NOW = 1_000_000_000_000L
    const val HOUR = 3_600_000L
    const val MIN = 60_000L

    val ALL: Set<AcField> = AcField.entries.toSet()

    fun at(h: Int, m: Int, night: Boolean = h >= 22 || h < 6, base: AcState? = AcState.COMFORT,
           lastConfirmed: AcState? = AcState.COMFORT, supports: Set<AcField> = ALL) =
        PlanContext(base = base, lastConfirmed = lastConfirmed, nowMs = NOW, local = LocalTime.of(h, m),
            night = night, acSupports = supports)
}
