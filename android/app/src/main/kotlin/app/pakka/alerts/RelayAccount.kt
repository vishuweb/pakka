package app.pakka.alerts

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import app.pakka.core.alerts.Consent
import app.pakka.core.alerts.FaultType
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The home on the relay. [deviceToken] is the only secret the phone holds (FR-ALERT-6). */
data class RelayAccount(val label: HomeLabel, val registration: Registration)

/**
 * Alerts setup kept on the phone: the relay URL, an optional Telegram bot name (for the child's QR), the account and
 * the alert types the parent approved. The device token is encrypted with an AES-GCM key in the Android Keystore;
 * a token that can't be decrypted (a restored backup, a wiped key) reads as "not registered".
 */
class AlertSettings(context: Context) {
    private val prefs = context.getSharedPreferences("pakka_alerts", Context.MODE_PRIVATE)

    var relayUrl: String?
        get() = prefs.getString(KEY_URL, null)?.takeIf { it.isNotBlank() }
        set(v) = prefs.edit { putString(KEY_URL, v?.trim()) }

    /** The Telegram bot's username, without "@"; the child's QR opens it with the link code. */
    var botName: String?
        get() = prefs.getString(KEY_BOT, null)?.takeIf { it.isNotBlank() }
        set(v) = prefs.edit { putString(KEY_BOT, v?.trim()?.removePrefix("@")) }

    /** The types the parent approved with her tap (FR-ALERT-1). */
    var allowed: Set<FaultType>
        get() = prefs.getString(KEY_ALLOWED, "").orEmpty().split(',').mapNotNull { n -> FaultType.entries.firstOrNull { it.name == n } }.toSet()
        set(v) = prefs.edit { putString(KEY_ALLOWED, v.sortedBy { it.ordinal }.joinToString(",") { it.name }) }

    @Volatile
    private var cached: RelayAccount? = null

    @Volatile
    private var loaded = false

    /** Decrypted once, then kept in memory (the queue asks on every alert). */
    fun account(): RelayAccount? {
        if (!loaded) {
            cached = load()
            loaded = true
        }
        return cached
    }

    private fun load(): RelayAccount? {
        val label = prefs.getString(KEY_LABEL, null)?.let { n -> HomeLabel.entries.firstOrNull { it.name == n } } ?: return null
        val homeId = prefs.getString(KEY_HOME, null) ?: return null
        val token = prefs.getString(KEY_TOKEN, null)?.let { decrypt(it) } ?: return null
        return RelayAccount(label, Registration(homeId, token, prefs.getString(KEY_LINK, "").orEmpty(), prefs.getString(KEY_CHILD, "").orEmpty()))
    }

    /** False if the token couldn't be encrypted (nothing is saved then). */
    fun save(a: RelayAccount): Boolean {
        val sealed = encrypt(a.registration.deviceToken) ?: return false
        prefs.edit {
            putString(KEY_LABEL, a.label.name)
            putString(KEY_HOME, a.registration.homeId)
            putString(KEY_TOKEN, sealed)
            putString(KEY_LINK, a.registration.linkCode)
            putString(KEY_CHILD, a.registration.childUrl)
        }
        cached = a
        loaded = true
        return true
    }

    /** Alerts off: the account and the approved types are forgotten (talking remote only). */
    fun clear() {
        prefs.edit { listOf(KEY_LABEL, KEY_HOME, KEY_TOKEN, KEY_LINK, KEY_CHILD, KEY_ALLOWED).forEach { remove(it) } }
        cached = null
        loaded = true
    }

    /** What the queue checks on every alert: network only once registered and at least one type approved. */
    fun consent(): Consent {
        val types = allowed
        return Consent(types, camera = false, network = types.isNotEmpty() && account() != null)
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return g.generateKey()
    }

    private fun encrypt(plain: String): String? = try {
        val c = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        b64(c.iv) + ":" + b64(ct)
    } catch (e: GeneralSecurityException) {
        null
    } catch (e: IllegalStateException) {
        null
    }

    private fun decrypt(sealed: String): String? = try {
        val (iv, ct) = sealed.split(':').takeIf { it.size == 2 } ?: return null
        val c = Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, unb64(iv))) }
        String(c.doFinal(unb64(ct)), Charsets.UTF_8)
    } catch (e: GeneralSecurityException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    } catch (e: IllegalStateException) {
        null
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "pakka_relay_token"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val KEY_URL = "relay_url"
        const val KEY_BOT = "tg_bot"
        const val KEY_ALLOWED = "allowed"
        const val KEY_LABEL = "label"
        const val KEY_HOME = "home_id"
        const val KEY_TOKEN = "device_token"
        const val KEY_LINK = "link_code"
        const val KEY_CHILD = "child_url"
    }
}
