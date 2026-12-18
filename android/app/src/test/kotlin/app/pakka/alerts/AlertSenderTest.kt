package app.pakka.alerts

import app.pakka.core.alerts.AlertQueue
import app.pakka.core.alerts.Consent
import app.pakka.core.alerts.FaultType
import app.pakka.core.alerts.PendingAlert
import app.pakka.core.night.NightPolicy
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Collections
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A15 against a local fake relay (plan 4's routes): what the dock sends, and what it does with each answer. */
class AlertSenderTest {
    private class Req(val method: String, val path: String, val auth: String?, val body: String)

    /** Answers every request with [status] and [body], after [delayMs]. */
    private class FakeRelay {
        val requests: MutableList<Req> = Collections.synchronizedList(ArrayList())
        @Volatile var status = 202
        @Volatile var body = """{"id":"a1"}"""
        @Volatile var delayMs = 0L
        val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val b = ex.requestBody.readBytes().toString(Charsets.UTF_8)
                requests += Req(ex.requestMethod, ex.requestURI.path, ex.requestHeaders.getFirst("Authorization"), b)
                if (delayMs > 0) Thread.sleep(delayMs)
                val out = body.toByteArray()
                if (status == 204) {
                    ex.sendResponseHeaders(204, -1)
                } else {
                    ex.responseHeaders.add("Content-Type", "application/json")
                    ex.sendResponseHeaders(status, out.size.toLong())
                    ex.responseBody.use { it.write(out) }
                }
                ex.close()
            }
            start()
        }
        val url get() = "http://127.0.0.1:${server.address.port}"
    }

    private val relay = FakeRelay()
    private val zone = ZoneId.of("Asia/Kolkata")
    private val dir: File = Files.createTempDirectory("alerts").toFile()

    @AfterTest
    fun stop() {
        relay.server.stop(0)
        dir.deleteRecursively()
    }

    private fun at(h: Int, m: Int = 0, day: Int = 18) = LocalDate.of(2026, 12, day).atTime(LocalTime.of(h, m)).atZone(zone).toInstant().toEpochMilli()

    private class Rig(val queue: AlertQueue, val sender: AlertSender, val log: MutableList<String>, val store: QueueStore, var now: Long)

    private fun rig(
        now: Long,
        consent: Consent = Consent(setOf(FaultType.AC_NOT_RESPONDING), camera = false, network = true),
        consentNow: () -> Consent = { consent },
        url: String? = relay.url,
        token: String? = "tok_123",
        readMs: Int = 2_500,
    ): Rig {
        var n = 0
        val queue = AlertQueue(consentNow, NightPolicy(), zone, { "key-0000000${n++}" })
        val log = ArrayList<String>()
        val store = QueueStore(File(dir, "alerts.jsonl"))
        lateinit var r: Rig
        val client = RelayClient(baseUrl = { url }, deviceToken = { token }, connectMs = 1_000, readMs = readMs)
        val sender = AlertSender(queue, client, store, consent = consentNow, clock = { r.now }, log = { log += it })
        r = Rig(queue, sender, log, store, now)
        return r
    }

    @Test
    fun aDeliveredAlertIsRemovedAndTheBodyIsOnlyTypeKeyAndNight() {
        val r = rig(at(14))
        val a = assertNotNull(r.queue.raise(FaultType.AC_NOT_RESPONDING, r.now))
        assertTrue(r.sender.trySend(a))
        assertEquals(emptyList(), r.queue.snapshot())
        assertEquals(emptyList(), r.store.load())
        val q = relay.requests.single()
        assertEquals("POST", q.method)
        assertEquals("/v1/alerts", q.path)
        assertEquals("Bearer tok_123", q.auth)
        assertEquals("""{"type":"AC_NOT_RESPONDING","key":"${a.key}","night":false}""", q.body)
    }

    @Test
    fun aServerErrorBacksOffAndTheRetryUsesTheSameKey() {
        val r = rig(at(14))
        val a = assertNotNull(r.queue.raise(FaultType.AC_NOT_RESPONDING, r.now))
        relay.status = 503
        assertFalse(r.sender.trySend(a))
        val waiting = r.queue.snapshot().single()
        assertEquals(1, waiting.attempt)
        assertEquals(r.now + 30_000, waiting.dueMs)
        assertEquals(listOf(waiting), r.store.load(), "the backed-off alert is saved")
        r.now += 10_000
        assertEquals(0, r.sender.drain())
        assertEquals(1, relay.requests.size, "nothing before the back-off ends")
        relay.status = 202
        r.now += 21_000
        assertEquals(1, r.sender.drain())
        assertEquals(2, relay.requests.size)
        assertEquals(relay.requests[0].body, relay.requests[1].body, "same key: the relay sends one message")
        assertEquals(emptyList(), r.queue.snapshot())
    }

    @Test
    fun aTypeTheRelayRefusesIsDroppedAndLogged() {
        val r = rig(at(14))
        val a = assertNotNull(r.queue.raise(FaultType.AC_NOT_RESPONDING, r.now))
        relay.status = 403
        relay.body = """{"error":"type not allowed"}"""
        assertFalse(r.sender.trySend(a))
        assertEquals(emptyList(), r.queue.snapshot())
        assertTrue(r.log.any { "AC_NOT_RESPONDING" in it && "403" in it }, "${r.log}")
    }

    @Test
    fun aNightAlertGoesNowhereBeforeSixAndThenSaysNight() {
        val r = rig(at(23))
        val a = assertNotNull(r.queue.raise(FaultType.AC_NOT_RESPONDING, r.now))
        assertTrue(a.night)
        assertFalse(r.sender.trySend(a))
        r.now = at(5, 59, day = 19)
        assertEquals(0, r.sender.drain())
        assertTrue(relay.requests.isEmpty())
        r.now = at(6, 0, day = 19)
        assertEquals(1, r.sender.drain())
        assertTrue("\"night\":true" in relay.requests.single().body)
    }

    @Test
    fun aNightAlertIsSavedAtOnceSoAPowerCutDoesNotLoseIt() {
        val r = rig(at(23))
        val a = assertNotNull(r.queue.raise(FaultType.AC_NOT_RESPONDING, r.now))
        assertEquals(0, r.sender.drain())
        assertEquals(listOf(a), r.store.load())
    }

    @Test
    fun turningAlertsOffDropsWhatWaitsWithoutACall() {
        var c = Consent(setOf(FaultType.AC_NOT_RESPONDING), camera = false, network = true)
        val r = rig(at(23), consentNow = { c })
        assertNotNull(r.queue.raise(FaultType.AC_NOT_RESPONDING, r.now))
        r.sender.drain()
        c = Consent.TALKING_REMOTE_ONLY
        r.now = at(7, day = 19)
        assertEquals(0, r.sender.drain())
        assertEquals(emptyList(), r.queue.snapshot())
        assertEquals(emptyList(), r.store.load())
        assertTrue(relay.requests.isEmpty())
    }

    @Test
    fun talkingRemoteOnlySendsNothingAndMakesNoNetworkCall() {
        val r = rig(at(14), consent = Consent.TALKING_REMOTE_ONLY)
        assertNull(r.queue.raise(FaultType.AC_NOT_RESPONDING, r.now))
        assertEquals(0, r.sender.drain())
        assertFalse(r.sender.trySend(PendingAlert(FaultType.AC_NOT_RESPONDING, "key-12345678", false, r.now, 0)))
        assertTrue(relay.requests.isEmpty())
    }

    @Test
    fun aSlowRelayIsNotDeliveredAndBacksOff() {
        val r = rig(at(14), readMs = 300)
        val a = assertNotNull(r.queue.raise(FaultType.AC_NOT_RESPONDING, r.now))
        relay.delayMs = 1_500
        assertFalse(r.sender.trySend(a))
        assertEquals(1, r.queue.snapshot().single().attempt)
    }

    @Test
    fun withNoRelaySetUpNothingIsCalledAndTheAlertWaits() {
        val r = rig(at(14), url = null)
        val a = assertNotNull(r.queue.raise(FaultType.AC_NOT_RESPONDING, r.now))
        assertFalse(r.sender.trySend(a))
        assertTrue(relay.requests.isEmpty())
        assertEquals(1, r.queue.snapshot().size)
        val r2 = rig(at(14), token = null)
        assertFalse(r2.sender.trySend(assertNotNull(r2.queue.raise(FaultType.AC_NOT_RESPONDING, r2.now))))
        assertTrue(relay.requests.isEmpty())
    }

    @Test
    fun anAlertTheBackgroundSendAlreadyDeliveredCountsAsDelivered() {
        val r = rig(at(14))
        val a = assertNotNull(r.queue.raise(FaultType.AC_NOT_RESPONDING, r.now))
        assertEquals(1, r.sender.drain())
        assertTrue(r.sender.trySend(a))
        assertEquals(1, relay.requests.size)
    }

    @Test
    fun theQueueSurvivesARestartAndADamagedLineIsSkipped() {
        val store = QueueStore(File(dir, "q.jsonl"))
        val saved = listOf(
            PendingAlert(FaultType.AC_NOT_RESPONDING, "key-aaaaaaaa", night = true, dueMs = 123, attempt = 2),
            PendingAlert(FaultType.DOCK_UNPLUGGED, "key-bbbbbbbb", night = false, dueMs = 456, attempt = 0),
        )
        store.save(saved)
        assertEquals(saved, store.load())
        File(dir, "q.jsonl").appendText("{\"type\":\"NOPE\"}\nnot json\n")
        assertEquals(saved, store.load())
        assertEquals(emptyList(), QueueStore(File(dir, "missing.jsonl")).load())
    }

    @Test
    fun registeringAHomeAndSettingItsConsent() {
        val client = RelayClient(baseUrl = { relay.url + "/" }, deviceToken = { null })
        relay.status = 201
        relay.body = """{"homeId":"h_1","deviceToken":"dt_ABC-_9","linkCode":"K7PX2M9Q","childUrl":"https://relay.example/c/ct_1"}"""
        val reg = assertNotNull(client.register(HomeLabel.MAA))
        assertEquals(Registration("h_1", "dt_ABC-_9", "K7PX2M9Q", "https://relay.example/c/ct_1"), reg)
        assertEquals("""{"label":"MAA"}""", relay.requests[0].body)
        assertEquals("/v1/homes", relay.requests[0].path)
        assertNull(relay.requests[0].auth)

        val withToken = RelayClient(baseUrl = { relay.url }, deviceToken = { reg.deviceToken })
        relay.status = 204
        assertTrue(withToken.putConsent(reg.homeId, setOf(FaultType.AC_NOT_RESPONDING, FaultType.DOCK_UNPLUGGED)))
        val put = relay.requests[1]
        assertEquals("PUT", put.method)
        assertEquals("/v1/homes/h_1/consent", put.path)
        assertEquals("Bearer dt_ABC-_9", put.auth)
        assertEquals("""{"allowed":["AC_NOT_RESPONDING","DOCK_UNPLUGGED"]}""", put.body)
        assertTrue(withToken.deleteHome(reg.homeId))
        assertEquals("DELETE", relay.requests[2].method)

        relay.status = 400
        assertNull(client.register(HomeLabel.GHAR))
    }
}
