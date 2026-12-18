package app.pakka.alerts

import app.pakka.core.alerts.FaultType
import app.pakka.core.alerts.PendingAlert
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RelayUrlTest {
    @Test
    fun httpsGoesAnywhere() {
        assertTrue(RelayUrl.allowed("https://relay.example"))
        assertTrue(RelayUrl.allowed(" https://pakka-relay.example.workers.dev/ "))
    }

    @Test
    fun plainHttpOnlyToThisPhoneOrAPrivateLanAddress() {
        for (u in listOf("http://192.168.1.5:8787", "http://10.0.2.2:8787", "http://172.16.0.9:8787", "http://172.31.255.1", "http://127.0.0.1:8787", "http://localhost:8787")) {
            assertTrue(RelayUrl.allowed(u), u)
        }
        for (u in listOf(
            "http://relay.example", "http://8.8.8.8", "http://172.32.0.1", "http://172.15.0.1", "http://192.169.1.1", "http://192.168.1",
            "http://192.168.001.5", "http://192.168.1.5.nip.io", "http://300.168.1.5", "ftp://192.168.1.5", "192.168.1.5:8787", "", null,
        )) {
            assertFalse(RelayUrl.allowed(u), u.toString())
        }
    }

    @Test
    fun aPrivateAddressIsExactlyFourPlainNumbers() {
        assertTrue(RelayUrl.isPrivateIpv4("192.168.0.1"))
        for (h in listOf("192.168.1", "192.168.1.5.6", "192.168.1.x", "192.168.-1.5", " 192.168.1.5", "")) assertFalse(RelayUrl.isPrivateIpv4(h), h)
    }

    @Test
    fun theClientSendsNothingOverPlainHttpToAPublicAddress() {
        val client = RelayClient(baseUrl = { "http://relay.example" }, deviceToken = { "t".repeat(43) }, connectMs = 200, readMs = 200)
        val alert = PendingAlert(FaultType.AC_NOT_RESPONDING, "key-0001", night = false, dueMs = 0, attempt = 0)
        assertEquals(RelayClient.Reply.NoAnswer("relay address not allowed"), client.postAlert(alert))
        assertNull(client.register(HomeLabel.MAA))
    }
}
