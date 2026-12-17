package app.pakka.core.alerts

/** FR-ALERT-2: the only payload besides an idempotency key and a night flag. */
enum class FaultType { AC_NOT_RESPONDING, TV_NOT_RESPONDING, POWER_RESTORE_FAILED, DOCK_UNPLUGGED }

/** What the parent agreed to at setup (FR-PRIV-6). Talking-remote-only is all off (FR-ALERT-5). */
data class Consent(val alertsAllowed: Set<FaultType>, val camera: Boolean, val network: Boolean) {
    fun allows(type: FaultType): Boolean = network && type in alertsAllowed

    companion object {
        val TALKING_REMOTE_ONLY = Consent(emptySet(), camera = false, network = false)
    }
}
