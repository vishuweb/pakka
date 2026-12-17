package app.pakka.core.alerts

import app.pakka.core.night.NightPolicy
import java.time.Instant
import java.time.ZoneId

/** [night]: the fault happened between 22:00 and 06:00 (shown only as "raat mein"). [attempt]: failed deliveries so far. */
data class PendingAlert(val type: FaultType, val key: String, val night: Boolean, val dueMs: Long, val attempt: Int)

/**
 * Alerts waiting on the phone (FR-ALERT-1..3, FR-NIGHT-3). Only consented types are raised; a fault already
 * pending is not raised twice; nothing is due during the night (it goes out at 06:00); failed deliveries back off.
 * Consent is read each time, so a withdrawn consent drops what is queued. Persisted by the app as JSON lines.
 */
class AlertQueue(
    val consent: () -> Consent,
    val night: NightPolicy,
    val zone: ZoneId,
    val newKey: () -> String,
) {
    private val items = ArrayList<PendingAlert>()

    /** Null when the parent did not allow this type. A pending alert of the same type is returned as it is. */
    @Synchronized
    fun raise(type: FaultType, nowMs: Long): PendingAlert? {
        if (!consent().allows(type)) return null
        items.firstOrNull { it.type == type }?.let { return it }
        val atNight = isNight(nowMs)
        val a = PendingAlert(type, newKey(), atNight, if (atNight) night.nextDayStart(nowMs, zone) else nowMs, attempt = 0)
        items += a
        return a
    }

    @Synchronized
    fun due(nowMs: Long): List<PendingAlert> {
        val c = consent()
        items.removeAll { !c.allows(it.type) }
        return items.filter { it.dueMs <= nowMs }
    }

    @Synchronized
    fun delivered(key: String) {
        items.removeAll { it.key == key }
    }

    @Synchronized
    fun failed(key: String, nowMs: Long) {
        val i = items.indexOfFirst { it.key == key }
        if (i < 0) return
        val a = items[i]
        var due = nowMs + Backoff.delayMs(a.attempt + 1)
        if (isNight(due)) due = night.nextDayStart(due, zone)
        items[i] = a.copy(dueMs = due, attempt = a.attempt + 1)
    }

    @Synchronized
    fun snapshot(): List<PendingAlert> = ArrayList(items)

    @Synchronized
    fun restore(saved: List<PendingAlert>) {
        items.clear()
        items += saved
    }

    private fun isNight(ms: Long) = night.isNight(Instant.ofEpochMilli(ms).atZone(zone).toLocalTime())
}
