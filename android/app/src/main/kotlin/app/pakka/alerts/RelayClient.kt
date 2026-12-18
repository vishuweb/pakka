package app.pakka.alerts

import app.pakka.core.alerts.FaultType
import app.pakka.core.alerts.PendingAlert
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** The home's label on the relay: an enum, never a name (FR-ALERT-2). */
enum class HomeLabel { MAA, PAPA, NANI, NANA, DADI, DADA, GHAR }

/** What `POST /v1/homes` returns. [linkCode] links the child's Telegram chat (single use, 24 h); [childUrl] is the status page. */
data class Registration(val homeId: String, val deviceToken: String, val linkCode: String, val childUrl: String)

/**
 * The relay's HTTP API (`relay/`), with `HttpURLConnection` and short timeouts. Bodies hold only enums, the
 * idempotency key and the night flag; nothing else leaves the phone. [baseUrl] is a setting (the hosted relay, or
 * hall mode at the final, see [RelayUrl]); [deviceToken] comes from the encrypted account store.
 */
class RelayClient(
    private val baseUrl: () -> String?,
    private val deviceToken: () -> String?,
    private val connectMs: Int = 2_500,
    private val readMs: Int = 2_500,
) {
    sealed interface Reply {
        data class Status(val code: Int, val body: String) : Reply
        data class NoAnswer(val reason: String) : Reply
    }

    /** Can an alert be posted at all: a relay URL and a device token. */
    fun ready(): Boolean = !baseUrl().isNullOrBlank() && !deviceToken().isNullOrBlank()

    fun postAlert(a: PendingAlert): Reply =
        call("POST", "/v1/alerts", """{"type":"${a.type.name}","key":"${json(a.key)}","night":${a.night}}""", auth = true)

    /** Null if the relay refused or didn't answer. */
    fun register(label: HomeLabel): Registration? {
        val r = call("POST", "/v1/homes", """{"label":"${label.name}"}""", auth = false) as? Reply.Status ?: return null
        if (r.code !in 200..299) return null
        val homeId = field(r.body, "homeId") ?: return null
        val token = field(r.body, "deviceToken") ?: return null
        return Registration(homeId, token, field(r.body, "linkCode").orEmpty(), field(r.body, "childUrl").orEmpty())
    }

    fun putConsent(homeId: String, allowed: Set<FaultType>): Boolean {
        val types = allowed.sortedBy { it.ordinal }.joinToString(",") { "\"${it.name}\"" }
        return ok(call("PUT", "/v1/homes/${path(homeId)}/consent", """{"allowed":[$types]}""", auth = true))
    }

    /** Wipes the home and its alerts on the relay (alerts switched off). */
    fun deleteHome(homeId: String): Boolean = ok(call("DELETE", "/v1/homes/${path(homeId)}", null, auth = true))

    private fun ok(r: Reply) = r is Reply.Status && r.code in 200..299

    private fun call(method: String, route: String, body: String?, auth: Boolean): Reply {
        val base = baseUrl()?.trim()?.trimEnd('/')
        if (base.isNullOrEmpty()) return Reply.NoAnswer("no relay URL")
        if (!RelayUrl.allowed(base)) return Reply.NoAnswer("relay address not allowed")
        val token = if (auth) deviceToken() ?: return Reply.NoAnswer("not registered") else null
        var c: HttpURLConnection? = null
        return try {
            c = (URL(base + route).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = connectMs
                readTimeout = readMs
                useCaches = false
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
                token?.let { setRequestProperty("Authorization", "Bearer $it") }
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
            }
            val code = c.responseCode
            val stream = if (code >= 400) c.errorStream else c.inputStream
            val text = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            Reply.Status(code, text.take(MAX_BODY))
        } catch (e: IOException) {
            Reply.NoAnswer(e.javaClass.simpleName)
        } catch (e: IllegalArgumentException) {
            Reply.NoAnswer("bad relay URL")
        } catch (e: SecurityException) {
            Reply.NoAnswer("no network permission")
        } finally {
            c?.disconnect()
        }
    }

    private companion object {
        const val MAX_BODY = 4_096

        fun json(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")

        fun path(s: String) = s.filter { it.isLetterOrDigit() || it in "_-" }

        /** A top-level string field of a flat JSON object. */
        fun field(body: String, name: String): String? {
            val m = Regex("\"" + Regex.escape(name) + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(body) ?: return null
            return m.groupValues[1].replace(Regex("\\\\(.)")) { it.groupValues[1] }
        }
    }
}
