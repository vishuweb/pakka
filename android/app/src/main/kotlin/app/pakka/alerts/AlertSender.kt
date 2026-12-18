package app.pakka.alerts

import app.pakka.core.alerts.AlertQueue
import app.pakka.core.alerts.Consent
import app.pakka.core.alerts.PendingAlert
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Delivers the [AlertQueue] to the relay (FR-ALERT-1..5). One alert at a time; blocking HTTP, so callers run it on an
 * IO thread. A 2xx removes the alert. A refusal that won't change on a retry (400, 403 "type not allowed", other
 * 4xx) drops it and logs why. No answer, a 401, 408, 429 or 5xx backs off per the queue (30 s, 2 min, 10 min,
 * 30 min, then hourly) with the same key, so the relay sends one message however often the dock retries. Nothing is
 * sent before an alert is due (a night alert waits for 06:00), and nothing at all without consent: talking-remote-only
 * makes no network call. Every change is saved to [store].
 */
class AlertSender(
    private val queue: AlertQueue,
    private val relay: RelayClient,
    private val store: QueueStore?,
    private val consent: () -> Consent,
    private val clock: () -> Long,
    private val log: (String) -> Unit = {},
) {
    private val lock = Any()

    /** Keys the relay accepted, so a second try of an alert the background send delivered still reads as delivered. */
    private val delivered = LinkedHashSet<String>()

    /**
     * One try now. True only if the relay answered 2xx (now, or earlier for this key). The runner waits at most 5 s
     * for it before saying "{Naam} ko bata diya" (UI-UX §5.2); otherwise it says "{Naam} ko khabar jayegi".
     */
    fun trySend(a: PendingAlert): Boolean = synchronized(lock) {
        if (a.key in delivered) return true
        if (!consent().allows(a.type)) {
            queue.due(clock())   // drops alerts whose type is no longer allowed
            save()
            return false
        }
        val now = clock()
        val current = queue.snapshot().firstOrNull { it.key == a.key } ?: return false   // dropped earlier
        if (current.dueMs > now) return false
        if (!relay.ready()) {
            log("alert ${a.type} waits: no relay set up")
            queue.failed(a.key, now)
            save()
            return false
        }
        val ok = when (val r = relay.postAlert(current)) {
            is RelayClient.Reply.Status -> when {
                r.code in 200..299 -> {
                    queue.delivered(a.key)
                    remember(a.key)
                    true
                }
                r.code == 401 || r.code == 408 || r.code == 429 || r.code >= 500 -> {
                    log("alert ${a.type} not taken (HTTP ${r.code}); retry ${current.attempt + 1}")
                    queue.failed(a.key, now)
                    false
                }
                else -> {
                    log("alert ${a.type} dropped: the relay refused it (HTTP ${r.code})")
                    queue.delivered(a.key)
                    false
                }
            }
            is RelayClient.Reply.NoAnswer -> {
                log("alert ${a.type} not sent (${r.reason}); retry ${current.attempt + 1}")
                queue.failed(a.key, now)
                false
            }
        }
        save()
        ok
    }

    /**
     * Saves what waits (a night alert raised at 23:00 is on disk at once, not at 06:00), drops what is no longer
     * allowed, and sends every alert that is due. Returns how many the relay took.
     */
    fun drain(): Int {
        val due = synchronized(lock) {
            queue.due(clock()).also { saveIfChanged() }   // without consent nothing is due: no call
        }
        return due.count { trySend(it) }
    }

    /** Drains every [everyMs] (30 s: the first back-off step; a night alert goes out within 30 s of 06:00). */
    fun start(scope: CoroutineScope, io: CoroutineDispatcher, everyMs: Long = 30_000): Job = scope.launch {
        while (isActive) {
            withContext(io) { runCatching { drain() } }
            delay(everyMs)
        }
    }

    private fun remember(key: String) {
        delivered += key
        while (delivered.size > 64) delivered.remove(delivered.first())
    }

    private var saved: List<PendingAlert>? = null

    private fun save() {
        val now = queue.snapshot()
        store?.save(now)
        saved = now
    }

    private fun saveIfChanged() {
        if (queue.snapshot() != saved) save()
    }
}
