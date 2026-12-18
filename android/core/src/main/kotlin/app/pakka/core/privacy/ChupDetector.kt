package app.pakka.core.privacy

import kotlin.math.abs

/**
 * FR-PRIV-4, "chup": the phone face down turns the mic and camera off until it is upright again (A17 Step 1). Face
 * down is the accelerometer's z below [faceDownZ] m/s² (the screen to the table), or the proximity sensor near while
 * the phone lies flat (|z| above [flatZ]). Either has to hold for [holdMs] to start chup, and neither for [holdMs] to
 * end it, so a bump or a hand passing doesn't switch it.
 */
class ChupDetector(
    private val holdMs: Long = 1_000,
    private val faceDownZ: Float = -8f,
    private val flatZ: Float = 8f,
) {
    var chup: Boolean = false
        private set

    private var z: Float? = null
    private var near = false

    /** When the readings started to disagree with [chup]; null while they agree. */
    private var since: Long? = null

    /** Each returns the new state when it changed, else null. */
    fun accel(z: Float, atMs: Long): Boolean? {
        this.z = z
        return step(atMs)
    }

    fun proximity(near: Boolean, atMs: Long): Boolean? {
        this.near = near
        return step(atMs)
    }

    /** Turns a reading that has held long enough into a change when no new sensor event comes. */
    fun tick(atMs: Long): Boolean? = step(atMs)

    private fun faceDown(): Boolean {
        val z = z ?: return false
        return z < faceDownZ || (near && abs(z) > flatZ)
    }

    private fun step(atMs: Long): Boolean? {
        if (faceDown() == chup) {
            since = null
            return null
        }
        val from = since ?: atMs.also { since = it }
        if (atMs - from < holdMs) return null
        chup = !chup
        since = null
        return chup
    }
}
