package app.pakka.alerts

import java.net.URI
import java.net.URISyntaxException

/**
 * Where the device token may be sent: any https address, or plain http only to this phone (USB `adb reverse`) or to a
 * private LAN address (hall mode at the final: the relay on the laptop, same Wi-Fi). [RelayClient] checks this before
 * every request; it is the app's only network code, which is why the platform's cleartext switch can be on.
 */
object RelayUrl {
    fun allowed(url: String?): Boolean {
        val u = try {
            URI(url?.trim() ?: return false)
        } catch (e: URISyntaxException) {
            return false
        }
        val host = u.host ?: return false
        return when (u.scheme?.lowercase()) {
            "https" -> true
            "http" -> host == "localhost" || host == "127.0.0.1" || isPrivateIpv4(host)
            else -> false
        }
    }

    /** 10/8, 172.16/12 or 192.168/16, as a dotted IPv4 literal: never a name, which could resolve anywhere. */
    fun isPrivateIpv4(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        val n = parts.map { p -> p.toIntOrNull()?.takeIf { it in 0..255 && p == it.toString() } ?: return false }
        return n[0] == 10 || (n[0] == 172 && n[1] in 16..31) || (n[0] == 192 && n[1] == 168)
    }
}
