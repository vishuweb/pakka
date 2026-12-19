package app.pakka.alerts

/**
 * A1: the alert server's address and the Telegram bot's name. A value saved on this phone (typed under Developer, or
 * saved by an older version) wins over the one built into the APK; a blank saved value means the built-in one.
 */
object RelayDefaults {
    fun pick(saved: String?, built: String): String? =
        saved?.trim()?.takeIf { it.isNotEmpty() } ?: built.trim().takeIf { it.isNotEmpty() }

    fun pickBot(saved: String?, built: String): String? = pick(saved, built)?.removePrefix("@")

    /**
     * The address in effect. A registered home stays at [registeredAt], the address it registered at, whatever a later
     * APK has built in, so the device token never goes to another host. Before registering (or for a home an older
     * version registered, which pinned nothing) it is the saved or built-in one.
     */
    fun inEffect(registeredAt: String?, saved: String?, built: String): String? =
        registeredAt?.trim()?.takeIf { it.isNotEmpty() } ?: pick(saved, built)

    /** The bot in effect, pinned the same way: the child's chat is linked through the registered relay's bot. */
    fun inEffectBot(registeredWith: String?, saved: String?, built: String): String? =
        registeredWith?.trim()?.takeIf { it.isNotEmpty() }?.removePrefix("@") ?: pickBot(saved, built)
}

/** A1: what Developer may save, and the words the alerts screen shows when registering fails. */
object RelaySetup {
    const val MISSING = "Alerts can't be set up on this phone yet: the alert server's address is missing."
    const val NOT_ALLOWED = "The alert server's address isn't allowed: it must start with https://. Fix it under Developer."
    const val NOT_REGISTERED = "The alert server didn't register this home. Check this phone's internet connection and try again."
    const val NOT_SEALED = "Couldn't save the alert setup safely on this phone; nothing was saved."
    const val REGISTERED = "Registered. Now read each alert to the parent."

    const val WHILE_REGISTERED = "Turn alerts off first: this home is registered at the current address."
    const val BAD_URL = "Use an https:// address, or in hall mode http:// with the laptop's Wi-Fi address (like 192.168.1.5)."
    const val BAD_BOT = "A Telegram bot name has 5 to 32 letters, digits or _ and ends in \"bot\"."
    const val SAVED = "Saved."

    /** Telegram's rule for a bot's username. */
    fun botOk(name: String): Boolean = Regex("[A-Za-z0-9_]{5,32}").matches(name) && name.endsWith("bot", ignoreCase = true)

    /**
     * Why [url] and [bot] can't be saved, or null if they can; blank means the build's own value. While the home is
     * [registered] nothing changes, so the device token never goes to a host it wasn't registered with.
     */
    fun problem(url: String, bot: String, registered: Boolean): String? = when {
        registered -> WHILE_REGISTERED
        url.isNotBlank() && !RelayUrl.allowed(url) -> BAD_URL
        bot.isNotBlank() && !botOk(bot.trim().removePrefix("@")) -> BAD_BOT
        else -> null
    }
}
