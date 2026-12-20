package app.pakka.tts

import app.pakka.core.nlu.Clip
import app.pakka.core.nlu.DayPart

/**
 * The dock's spoken lines (UI-UX §5.2), each built from fixed recorded fragments, numbers and
 * clock hours. The read-back itself (V03) comes from `ReadBack.forPlan` in the core. `naam` is
 * the child's name, recorded at setup. The texts to record are in `scripts/make_placeholder_clips.py`.
 */
object VoiceLines {
    /** Whether an alert went with a failure: V12/V13's bracket plays only when alerts are on. */
    enum class Alert { OFF, QUEUED, DELIVERED }

    private fun p(id: String) = Clip.Phrase(id)

    private val HAAN = p("haan_ho_to_button")

    fun earcon(): List<Clip> = listOf(p("earcon_listen"))

    fun v02(): List<Clip> = listOf(p("sone_wala_ac_lagaun"), HAAN)
    fun v02d(temp: Int = 26): List<Clip> = listOf(p("ac"), Clip.Num(temp), p("pe_chalaun"), HAAN)
    fun v04(): List<Clip> = listOf(p("theek_hai_kuch_nahi"))

    /** After 'AC badal gaya': the parent's word is taken. */
    fun seen(): List<Clip> = listOf(p("theek_hai"))
    fun v05(): List<Clip> = listOf(p("samajh_nahi"))
    fun v06(): List<Clip> = listOf(p("ek_baar_aur"))

    /** Verified: the only line that says "pakka". [offAt] adds "4 baje band hoga". */
    fun v07(temp: Int, offAt: Clip.Hour?): List<Clip> = listOf(p("ac_pe"), Clip.Num(temp), p("hai_pakka")) + offTail(offAt)

    /** Acknowledged: a beep alone. */
    fun v08(temp: Int, offAt: Clip.Hour?): List<Clip> = listOf(p("ac_ne_beep_kiya"), Clip.Num(temp), p("bheja_hai")) + offTail(offAt)

    fun v09(level: Int): List<Clip> = listOf(p("pankhe_ko"), Clip.Num(level), p("bheja_hai"))
    fun v10(soundOn: Boolean): List<Clip> = listOf(p(if (soundOn) "tv_awaaz_aa_rahi" else "tv_band_ho_gaya"))

    /** A TV command sent but not confirmed by its sound: "TV ko bheja hai." (A14, for a Hindi speaker to confirm). */
    fun tvSent(): List<Clip> = listOf(p("tv_ko"), p("bheja_hai"))

    /** The TV still makes no sound: after the rescue, or a toggle not sent to a quiet TV. */
    fun tvNoSound(): List<Clip> = listOf(p("tv_awaaz_nahi"))

    /** A favourite sent to the set-top box: "Channel 2 bheja hai." */
    fun channelSent(slot: Int): List<Clip> = listOf(p("channel"), Clip.Num(slot), p("bheja_hai"))

    /** The fan's power key sent: "Pankhe ko band bheja hai." */
    fun fanOff(): List<Clip> = listOf(p("pankhe_ko"), p("band"), p("bheja_hai"))

    fun v12(temp: Int, alert: Alert): List<Clip> =
        listOf(p("ac_ne_jawab_nahi"), p("do_baar_bheja"), p("remote_se"), Clip.Num(temp), p("kar_lijiye")) +
            when (alert) {
                Alert.OFF -> emptyList()
                Alert.QUEUED -> listOf(p("naam"), p("ko_khabar_jayegi"))
                Alert.DELIVERED -> listOf(p("naam"), p("ko_bata_diya"))
            }

    fun v13(alertsOn: Boolean): List<Clip> =
        listOf(p("ac_ne_jawab_nahi"), p("remote_paas_ho_to")) +
            if (alertsOn) listOf(p("subah"), p("naam"), p("ko_khabar_jayegi")) else emptyList()

    fun v14(): List<Clip> = listOf(p("ac_screen_nahi_dikh"), HAAN)
    fun v16(): List<Clip> = listOf(p("bijli_aa_gayi"), p("ac_ne_beep_kiya"))
    /**
     * FR-PWR-4's announce at 4:30, 30 s before the resend: "Bijli aa gayi. AC 24 pe chalega." V17 says "in 5 minutes",
     * which is only right at power return, so the announce uses its clips without the time.
     */
    fun restoreAnnounce(temp: Int): List<Clip> = listOf(p("bijli_aa_gayi"), p("ac"), Clip.Num(temp), p("pe_chalega"))
    fun v17(temp: Int): List<Clip> = listOf(p("bijli_aa_gayi"), p("paanch_minute_baad_ac"), Clip.Num(temp), p("pe_chalega"))
    fun v18(on: Boolean): List<Clip> = listOf(p(if (on) "chup_on" else "chup_off"))

    /** V20's two halves: before the offer, and after the result. */
    fun micOff(): List<Clip> = listOf(p("mic_band_hai"))
    fun chupTail(): List<Clip> = listOf(p("mic_band_isliye"))
    fun v20(temp: Int): List<Clip> = listOf(p("mic_band_hai"), Clip.Num(temp), p("bheja_hai"), p("mic_band_isliye"))
    fun v21(): List<Clip> = listOf(p("ek_pal_rukiye"))
    fun v22(): List<Clip> = listOf(p("setup_baaki"), p("naam"), p("ko_phone_kijiye"))
    fun v23(): List<Clip> = listOf(p("help_scope"))
    fun v24(): List<Clip> = listOf(p("button_battery_kam"), p("naam"), p("ko_bataiye"))
    fun v25(keep: Boolean?): List<Clip> = when (keep) {
        null -> listOf(p("kya_ac_kharab"), p("naam"), p("ko_batate_rahein"), HAAN)
        else -> listOf(p("theek_hai_ab"), p("naam"), p("ko_kuch_nahi_jayega"))
    }
    fun v26(): List<Clip> = listOf(p("sleep_nahi"))
    fun v27(): List<Clip> = listOf(p("off_time_nahi"))
    fun v28(): List<Clip> = listOf(p("kaunsa"))
    fun v29(): List<Clip> = listOf(p("temp_range"))
    fun v30(): List<Clip> = listOf(p("off_time_range"))

    /**
     * V36 (D5), after V05 on a second miss: "Screen par tasveer chhuiye." A draft for a Hindi speaker to confirm;
     * "chhuiye" is for the screen, "dabaiye" stays the button's only verb.
     */
    fun pick(): List<Clip> = listOf(p("tasveer_chhuiye")) // Draft: Hindi review

    // Proposed lines built from recorded fragments (not yet in the copy deck; they need the owner's OK).

    /** SENT for the AC (no beep learned, no display): "26 bheja hai. [4 baje band hoga.]" */
    fun sent(temp: Int, offAt: Clip.Hour?): List<Clip> = listOf(Clip.Num(temp), p("bheja_hai")) + offTail(offAt)

    /** An off-time on its own: "4 baje band hoga." */
    fun offAt(hour: Clip.Hour): List<Clip> = offTail(hour)

    /** The AC beeped after off: "AC ne beep kiya. AC band." */
    fun offAcknowledged(): List<Clip> = listOf(p("ac_ne_beep_kiya"), p("ac_band"))

    /** "AC band bheja hai.": an off that went out with nothing to confirm it (no learned beep, or chup). */
    fun offSent(): List<Clip> = listOf(p("ac_band"), p("bheja_hai"))  // Draft: Hindi review

    /** Off failed: "AC ne jawab nahi diya. Remote paas ho to usse kar lijiye." with V12/V13's alert bracket. */
    fun offFailed(alert: Alert, night: Boolean): List<Clip> =
        listOf(p("ac_ne_jawab_nahi"), p("remote_paas_ho_to")) +
            when {
                alert == Alert.OFF -> emptyList()
                night -> listOf(p("subah"), p("naam"), p("ko_khabar_jayegi"))
                alert == Alert.DELIVERED -> listOf(p("naam"), p("ko_bata_diya"))
                else -> listOf(p("naam"), p("ko_khabar_jayegi"))
            }

    private fun offTail(offAt: Clip.Hour?): List<Clip> = if (offAt == null) emptyList() else listOf(offAt, p("band_hoga"))

    /** Fragments beyond the core's read-back phrases. */
    val FRAGMENTS: Set<String> = setOf(
        "earcon_listen", "sone_wala_ac_lagaun", "pe_chalaun", "theek_hai_kuch_nahi", "ek_baar_aur", "ac_pe", "hai_pakka",
        "band_hoga", "ac_ne_beep_kiya", "bheja_hai", "pankhe_ko", "tv_band_ho_gaya", "tv_awaaz_aa_rahi", "ac_ne_jawab_nahi",
        "do_baar_bheja", "remote_se", "kar_lijiye", "naam", "ko_bata_diya", "ko_khabar_jayegi", "remote_paas_ho_to", "subah",
        "ac_screen_nahi_dikh", "bijli_aa_gayi", "paanch_minute_baad_ac", "pe_chalega", "chup_on", "chup_off", "mic_band_hai",
        "mic_band_isliye", "ek_pal_rukiye", "setup_baaki", "ko_phone_kijiye", "button_battery_kam", "ko_bataiye",
        "kya_ac_kharab", "ko_batate_rahein", "theek_hai_ab", "ko_kuch_nahi_jayega", "tasveer_chhuiye",
    )

    val IDS: Set<String> = setOf(
        "V02", "V02d", "V03", "V04", "V05", "V06", "V07", "V08", "V09", "V10", "V12", "V13", "V14", "V16", "V17", "V18",
        "V20", "V21", "V22", "V23", "V24", "V25", "V26", "V27", "V28", "V29", "V30", "V36",
    )

    /** One example of every line, for the registry test and the recording check. */
    fun samples(): Map<String, List<Clip>> {
        val four = Clip.Hour(4, DayPart.SUBAH)
        return mapOf(
            "V02" to v02(), "V02d" to v02d(),
            "V03" to listOf(p("tv_band"), p("pankha"), Clip.Num(2), p("ac"), Clip.Num(26), p("sone_wala"), four, p("band"), HAAN),
            "V04" to v04(), "V05" to v05(), "V06" to v06(), "V07" to v07(26, four), "V08" to v08(26, four), "V09" to v09(2),
            "V10" to v10(false) + v10(true), "V12" to v12(26, Alert.QUEUED) + v12(26, Alert.DELIVERED).takeLast(1),
            "V13" to v13(true), "V14" to v14(), "V16" to v16(), "V17" to v17(26), "V18" to v18(true) + v18(false),
            "V20" to v20(26), "V21" to v21(), "V22" to v22(), "V23" to v23(), "V24" to v24(), "V25" to v25(null) + v25(false),
            "V26" to v26(), "V27" to v27(), "V28" to v28(), "V29" to v29(), "V30" to v30(), "V36" to pick(),
        )
    }
}
