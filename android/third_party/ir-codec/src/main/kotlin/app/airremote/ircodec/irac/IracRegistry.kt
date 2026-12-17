// SPDX-License-Identifier: LGPL-2.1-only
package app.airremote.ircodec.irac

import app.airremote.ircodec.Mode

/**
 * Every code set driven through a port of an `IRac::<protocol>()` method, keyed by the name of
 * its vector file (`<PROTOCOL>` or `<PROTOCOL>-<model>`). Each function records what IRac sends
 * into the given [IrSend] and returns the protocol state the same way the vector generator
 * prints it.
 */
internal object IracRegistry {
    /** Settings each protocol sends as toggles, from `IRac::handleToggles()`. */
    private val TOGGLES =
        mapOf(
            "COOLIX" to Toggles.SWING,
            "TRANSCOLD" to Toggles.SWING,
            "MIDEA" to Toggles.SWING,
            "CORONA_AC" to Toggles.SWING,
            "HITACHI_AC344" to Toggles.SWING,
            "HITACHI_AC424" to Toggles.SWING,
            "SHARP_AC-A907" to Toggles.SWING,
            "SHARP_AC-A705" to Toggles.SWING,
            "SHARP_AC-A903" to Toggles.SWING,
            "KELON" to Toggles.POWER_AND_SWING,
            "DAIKIN128" to Toggles.POWER,
            "DAIKIN64" to Toggles.POWER,
            "AIRWELL" to Toggles.POWER,
            "PANASONIC_AC32" to Toggles.POWER,
            "WHIRLPOOL_AC-DG11J13A" to Toggles.POWER,
            "WHIRLPOOL_AC-DG11J191" to Toggles.POWER,
            "PANASONIC_AC-CKP" to Toggles.POWER,
        )

    /** Persisted encoder id of a code set: lower case, `_` replaced by `-`. Never change. */
    fun idOf(codeSet: String): String = codeSet.lowercase().replace('_', '-')

    /** Every IRac code set as a public encoder, keyed by [idOf]. */
    val encoders: Map<String, IracEncoder> by lazy {
        codeSets.entries.associate { (name, run) ->
            val send = APP_OVERRIDES[name] ?: run
            idOf(name) to
                IracEncoder(idOf(name), name, TOGGLES[name] ?: Toggles.NONE, send, UNSUPPORTED_MODES[name].orEmpty())
        }
    }

    /** Where the app deliberately differs from IRac (documented at each override). */
    private val APP_OVERRIDES: Map<String, (StdIn, IrSend) -> String> =
        mapOf("KELON" to { i, tx -> KelonAc.irac(i, tx, upstream = false) })

    /**
     * Modes a protocol maps to a different one which the probe cannot tell apart by frames
     * alone: IREuromAc::convertMode() sends "auto" as ventilate (fan).
     */
    private val UNSUPPORTED_MODES = mapOf("EUROM" to setOf(Mode.AUTO))

    val codeSets: Map<String, (StdIn, IrSend) -> String> =
        linkedMapOf(
            "COOLIX" to CoolixAc::irac,
            "TRANSCOLD" to TranscoldAc::irac,
            "MIDEA" to MideaAc::irac,
            "KELVINATOR" to KelvinatorAc::irac,
            "GREE-YAW1F" to { i, tx -> GreeAc.irac(GreeAc.YAW1F, i, tx) },
            "GREE-YBOFB" to { i, tx -> GreeAc.irac(GreeAc.YBOFB, i, tx) },
            "GREE-YX1FSF" to { i, tx -> GreeAc.irac(GreeAc.YX1FSF, i, tx) },
            "TCL112AC-TAC09CHSD" to { i, tx -> Tcl112Ac.irac(Tcl112Ac.TAC09CHSD, i, tx) },
            "TCL112AC-GZ055BE1" to { i, tx -> Tcl112Ac.irac(Tcl112Ac.GZ055BE1, i, tx) },
            "TECO" to TecoAc::irac,
            "LG-GE6711AR2853M" to { i, tx -> LgAc.irac(LgAc.GE6711AR2853M, i, tx) },
            "LG-AKB75215403" to { i, tx -> LgAc.irac(LgAc.AKB75215403, i, tx) },
            "LG-AKB74955603" to { i, tx -> LgAc.irac(LgAc.AKB74955603, i, tx) },
            "LG-AKB73757604" to { i, tx -> LgAc.irac(LgAc.AKB73757604, i, tx) },
            "LG-LG6711A20083V" to { i, tx -> LgAc.irac(LgAc.LG6711A20083V, i, tx) },
            "SAMSUNG_AC" to SamsungAc::irac,
            "PANASONIC_AC-LKE" to { i, tx -> PanasonicAc.irac(PanasonicAc.LKE, i, tx) },
            "PANASONIC_AC-NKE" to { i, tx -> PanasonicAc.irac(PanasonicAc.NKE, i, tx) },
            "PANASONIC_AC-DKE" to { i, tx -> PanasonicAc.irac(PanasonicAc.DKE, i, tx) },
            "PANASONIC_AC-JKE" to { i, tx -> PanasonicAc.irac(PanasonicAc.JKE, i, tx) },
            "PANASONIC_AC-CKP" to { i, tx -> PanasonicAc.irac(PanasonicAc.CKP, i, tx) },
            "PANASONIC_AC-RKR" to { i, tx -> PanasonicAc.irac(PanasonicAc.RKR, i, tx) },
            "PANASONIC_AC32" to PanasonicAc32::irac,
            "TOSHIBA_AC" to ToshibaAc::irac,
            "MITSUBISHI_AC" to MitsubishiAc::irac,
            "MITSUBISHI136" to Mitsubishi136::irac,
            "MITSUBISHI112" to Mitsubishi112::irac,
            "MITSUBISHI_HEAVY_88" to MitsubishiHeavy88::irac,
            "MITSUBISHI_HEAVY_152" to MitsubishiHeavy152::irac,
            "HAIER_AC" to HaierAc::irac,
            "HAIER_AC_YRW02" to HaierAc176::iracYrw02,
            "HAIER_AC160" to HaierAc176::irac160,
            "HAIER_AC176-V9014557_A" to { i, tx -> HaierAc176.irac176(HaierAc176.V9014557_A, i, tx) },
            "HAIER_AC176-V9014557_B" to { i, tx -> HaierAc176.irac176(HaierAc176.V9014557_B, i, tx) },
            "HITACHI_AC" to HitachiAc::irac,
            "HITACHI_AC1-R_LT0541_HTA_A" to { i, tx -> HitachiAc1.irac(HitachiAc1.R_LT0541_HTA_A, i, tx) },
            "HITACHI_AC1-R_LT0541_HTA_B" to { i, tx -> HitachiAc1.irac(HitachiAc1.R_LT0541_HTA_B, i, tx) },
            "HITACHI_AC264" to HitachiAc424::irac264,
            "HITACHI_AC296" to HitachiAc296::irac,
            "HITACHI_AC344" to HitachiAc424::irac344,
            "HITACHI_AC424" to HitachiAc424::irac424,
            "FUJITSU_AC-ARRAH2E" to { i, tx -> FujitsuAc.irac(FujitsuAc.ARRAH2E, i, tx) },
            "FUJITSU_AC-ARDB1" to { i, tx -> FujitsuAc.irac(FujitsuAc.ARDB1, i, tx) },
            "FUJITSU_AC-ARREB1E" to { i, tx -> FujitsuAc.irac(FujitsuAc.ARREB1E, i, tx) },
            "FUJITSU_AC-ARJW2" to { i, tx -> FujitsuAc.irac(FujitsuAc.ARJW2, i, tx) },
            "FUJITSU_AC-ARRY4" to { i, tx -> FujitsuAc.irac(FujitsuAc.ARRY4, i, tx) },
            "FUJITSU_AC-ARREW4E" to { i, tx -> FujitsuAc.irac(FujitsuAc.ARREW4E, i, tx) },
            "SHARP_AC-A907" to { i, tx -> SharpAc.irac(SharpAc.A907, i, tx) },
            "SHARP_AC-A705" to { i, tx -> SharpAc.irac(SharpAc.A705, i, tx) },
            "SHARP_AC-A903" to { i, tx -> SharpAc.irac(SharpAc.A903, i, tx) },
            "VOLTAS-122LZF" to { i, tx -> VoltasAc.irac(VoltasAc.M122LZF, i, tx) },
            "VOLTAS-UNKNOWN" to { i, tx -> VoltasAc.irac(VoltasAc.UNKNOWN, i, tx) },
            "WHIRLPOOL_AC-DG11J13A" to { i, tx -> WhirlpoolAc.irac(WhirlpoolAc.DG11J13A, i, tx) },
            "WHIRLPOOL_AC-DG11J191" to { i, tx -> WhirlpoolAc.irac(WhirlpoolAc.DG11J191, i, tx) },
            "DAIKIN128" to Daikin128::irac,
            "DAIKIN64" to Daikin64::irac,
            "CARRIER_AC64" to CarrierAc64::irac,
            "ELECTRA_AC" to ElectraAc::irac,
            "NEOCLIMA" to NeoclimaAc::irac,
            "VESTEL_AC" to VestelAc::irac,
            "GOODWEATHER" to GoodweatherAc::irac,
            "AIRTON" to AirtonAc::irac,
            "AIRWELL" to AirwellAc::irac,
            "AMCOR" to AmcorAc::irac,
            "TRUMA" to TrumaAc::irac,
            "TECHNIBEL_AC" to TechnibelAc::irac,
            "TROTEC" to TrotecAc::irac,
            "TROTEC_3550" to Trotec3550::irac,
            "DELONGHI_AC" to DelonghiAc::irac,
            "ECOCLIM" to EcoclimAc::irac,
            "RHOSS" to RhossAc::irac,
            "KELON" to KelonAc::irac,
            "CORONA_AC" to CoronaAc::irac,
            "SANYO_AC" to SanyoAc::irac,
            "SANYO_AC88" to SanyoAc88::irac,
            "BOSCH144" to Bosch144Ac::irac,
            "EUROM" to EuromAc::irac,
            "MIRAGE-KKG9AC1" to { i, tx -> MirageAc.irac(MirageAc.KKG9AC1, i, tx) },
            "MIRAGE-KKG29AC1" to { i, tx -> MirageAc.irac(MirageAc.KKG29AC1, i, tx) },
            "ARGO" to ArgoAc::irac,
            "ARGO-WREM3" to ArgoWrem3Ac::irac,
        )
}
