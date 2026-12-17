package app.pakka.core.night

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** Night rules (FR-NIGHT): speak only after a tap, hold alerts until the day starts. */
class NightPolicy(val start: LocalTime = LocalTime.of(22, 0), val end: LocalTime = LocalTime.of(6, 0)) {
    fun isNight(t: LocalTime): Boolean = if (start > end) t >= start || t < end else t >= start && t < end

    /** FR-NIGHT-1: at night Pakka speaks only in response to a tap. */
    fun mayAnnounce(t: LocalTime, causedByTap: Boolean): Boolean = causedByTap || !isNight(t)

    /** The next [end] (06:00) at or after [nowMs] in [zone]: when alerts held at night may go out (FR-NIGHT-3). */
    fun nextDayStart(nowMs: Long, zone: ZoneId): Long {
        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        var at = now.toLocalDate().atTime(end).atZone(zone)
        if (at.isBefore(now)) at = now.toLocalDate().plusDays(1).atTime(end).atZone(zone)
        return at.toInstant().toEpochMilli()
    }
}
