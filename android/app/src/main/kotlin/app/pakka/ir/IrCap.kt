package app.pakka.ir

/**
 * The longest frame the phone's kernel will send, **inferred** from its version, not measured (TEST_PLAN D3; research
 * 02 §2.1). LIRC's `IR_MAX_DURATION` is 500 ms up to upstream 7.0 and in the android14-6.1 and android15-6.6 kernels,
 * and 1,000 ms from upstream 7.1 and in android16-6.12 and android17-6.18. An unknown version gets the smaller cap.
 * A vendor driver can be stricter (upstream `ir-spi` ≈ 108 ms at 38 kHz up to 6.16): the AC session checks a long
 * frame from the bench.
 */
object IrCap {
    const val LIRC_OLD_US = 500_000L
    const val LIRC_NEW_US = 1_000_000L

    /** The framework's own limit (`ConsumerIrService.MAX_XMIT_TIME`): longer patterns throw IllegalArgumentException. */
    const val FRAMEWORK_US = 2_000_000L

    private val ACK = Regex("""-android(\d+)-""")
    private val VERSION = Regex("""^(\d+)\.(\d+)""")

    /** [osVersion] is `System.getProperty("os.version")`, e.g. "6.6.30-android15-8-g…". */
    fun inferUs(osVersion: String?): Long {
        val v = osVersion ?: return LIRC_OLD_US
        ACK.find(v)?.groupValues?.get(1)?.toIntOrNull()?.let { return if (it >= 16) LIRC_NEW_US else LIRC_OLD_US }
        val m = VERSION.find(v) ?: return LIRC_OLD_US
        val major = m.groupValues[1].toInt()
        val minor = m.groupValues[2].toInt()
        return if (major > 7 || (major == 7 && minor >= 1)) LIRC_NEW_US else LIRC_OLD_US
    }
}
