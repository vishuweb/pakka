// SPDX-License-Identifier: LGPL-2.1-only
package app.airremote.ircodec.catalog

import app.airremote.ircodec.AcEncoder
import app.airremote.ircodec.irac.IracRegistry
import app.airremote.ircodec.protocol.Daikin
import app.airremote.ircodec.protocol.Daikin152
import app.airremote.ircodec.protocol.Daikin160
import app.airremote.ircodec.protocol.Daikin176
import app.airremote.ircodec.protocol.Daikin2
import app.airremote.ircodec.protocol.Daikin216
import app.airremote.ircodec.table.BrandLink
import app.airremote.ircodec.table.SmartIr

/** A code set as it appears for one brand: a short label and the remotes known to use it. */
data class RemoteModel(
    val id: String,
    /** Code printed on the remote or the protocol family, e.g. "ARC433" or "YAW1F". */
    val name: String,
    /** Units or remotes known to use it, as listed by IRremoteESP8266. */
    val examples: String,
    val encoder: AcEncoder,
)

/** Why a brand lists the code sets it does. */
enum class BrandBasis {
    /** IRremoteESP8266 documents these code sets for this brand. */
    DOCUMENTED,

    /**
     * No code set is documented for this brand; detection tries the protocols of the largest
     * OEM manufacturers, most common first. Field results are needed to confirm the order.
     */
    COMMON_OEM,
}

/** A brand with the code sets known or likely to work for it. */
data class Brand(
    val id: String,
    val name: String,
    /** Code sets in the order auto-detection tries them, most likely first. */
    val models: List<RemoteModel>,
    val basis: BrandBasis = BrandBasis.DOCUMENTED,
) {
    init {
        require(models.isNotEmpty())
        require(models.distinctBy { it.encoder.id }.size == models.size) { "duplicate code set in $id" }
    }

    /** Code sets in the order auto-detection tries them. */
    val autoDetectOrder: List<AcEncoder> get() = models.map { it.encoder }
}

/** Every brand and code set this version of the library can encode. */
object Catalog {
    /**
     * Identifies the brands and their detection order. Bump it whenever either changes, so
     * detection statistics can be told apart by the order users were offered.
     */
    const val VERSION: Int = 3

    private class Entry(
        val encoder: AcEncoder,
        val label: String,
        val examples: String,
    )

    private fun irac(
        codeSet: String,
        label: String,
        examples: String,
    ) = Entry(IracRegistry.encoders.getValue(IracRegistry.idOf(codeSet)), label, examples)

    /** Every code set with its label, keyed by a short local name used in [documentedBrands]. */
    private val SETS: Map<String, Entry> =
        mapOf(
            "daikin" to Entry(Daikin, "ARC433", "ARC466, ARC443; M series, FTXM-M"),
            "daikin152" to Entry(Daikin152, "ARC480", "ARC480A5"),
            "daikin216" to Entry(Daikin216, "ARC484", "ARC433B69; FTQ60TV16U2"),
            "daikin2" to Entry(Daikin2, "ARC477", "ARC477A1; FTXZ"),
            "daikin160" to Entry(Daikin160, "ARC423", "ARC423A5"),
            "daikin176" to Entry(Daikin176, "BRC4C", "BRC4C151, BRC4C153; FFQ35B8V1B"),
            "daikin64" to irac("DAIKIN64", "DGS01", "DGS01; FFN-C, FCN-F series"),
            "daikin128" to irac("DAIKIN128", "BRC52B63", "BRC52B63; 17 Series FTXB"),
            "coolix" to irac("COOLIX", "Coolix", "Midea RG52D, RG57; Toshiba WH-E1YE; Beko, Bosch, Tokio"),
            "midea" to irac("MIDEA", "Midea 48-bit", "RG57H, RG66B6; Comfee, Kaysun, Lennox, MrCool, Pioneer"),
            "transcold" to irac("TRANSCOLD", "Transcold", "M1-F-NO-6"),
            "gree-yaw1f" to irac("GREE-YAW1F", "YAW1F", "YAW1F, YAA1FBF, YB1F2F, YAN1F1"),
            "gree-ybofb" to irac("GREE-YBOFB", "YBOFB", "YBOFB, YBOFB2, YAPOF3"),
            "gree-yx1fsf" to irac("GREE-YX1FSF", "YX1FSF", "YX1F2F, YX1FF"),
            "kelvinator" to irac("KELVINATOR", "YALIF", "YALIF, YAPOF3, YAP0F8, YB1FA"),
            "lg" to irac("LG-GE6711AR2853M", "6711AR2853M", "6711AR2853M, AKB74395308"),
            "lg2" to irac("LG-AKB75215403", "AKB75215403", "AKB75215403, AKB73315611"),
            "lg-akb74955603" to irac("LG-AKB74955603", "AKB74955603", "AKB74955603"),
            "lg-akb73757604" to irac("LG-AKB73757604", "AKB73757604", "AKB73757604"),
            "lg-6711a20083v" to irac("LG-LG6711A20083V", "6711A20083V", "6711A20083V, TS-H122ERM1"),
            "samsung" to irac("SAMSUNG_AC", "DB93", "DB93-14195A, DB93-16761C, DB96-24901C"),
            "panasonic-nke" to irac("PANASONIC_AC-NKE", "NKE", "NKE series"),
            "panasonic-dke" to irac("PANASONIC_AC-DKE", "DKE", "A75C2616-1, A75C3704, PN1122V; DKE, DKW, PKR series"),
            "panasonic-jke" to irac("PANASONIC_AC-JKE", "JKE", "A75C3747; JKE series"),
            "panasonic-lke" to irac("PANASONIC_AC-LKE", "LKE", "LKE series"),
            "panasonic-ckp" to irac("PANASONIC_AC-CKP", "CKP", "A75C2311; CKP series, CS-ME10CKPG"),
            "panasonic-rkr" to irac("PANASONIC_AC-RKR", "RKR", "A75C4762; RKR series, CS-Z9RKR"),
            "panasonic32" to irac("PANASONIC_AC32", "A75C2295", "A75C2295"),
            "mitsubishi" to irac("MITSUBISHI_AC", "SG15D", "SG15D, RH151, SG153, KM14A; MSZ series"),
            "mitsubishi136" to irac("MITSUBISHI136", "PAR-FA32MA", "PAR-FA32MA, 001CP T7WE10714; PEAD ducted"),
            "mitsubishi112" to irac("MITSUBISHI112", "KPOA", "KPOA; MSH-A24WV, MUH-A24WV"),
            "mhi152" to irac("MITSUBISHI_HEAVY_152", "RLA502A700B", "RLA502A700B; SRKxxZM-S"),
            "mhi88" to irac("MITSUBISHI_HEAVY_88", "RKX502A001C", "RKX502A001C; SRKxxZJ-S"),
            "toshiba" to irac("TOSHIBA_AC", "WH-TA04NE", "WH-TA04NE, WC-L03SE, WH-UB03NJ, WH-TA01JE"),
            "hitachi" to irac("HITACHI_AC", "RAS-35THA6", "RAS-35THA6"),
            "hitachi1-a" to irac("HITACHI_AC1-R_LT0541_HTA_A", "R-LT0541-HTA A", "R-LT0541-HTA (A); KAZE-312KSDP"),
            "hitachi1-b" to irac("HITACHI_AC1-R_LT0541_HTA_B", "R-LT0541-HTA B", "R-LT0541-HTA (B)"),
            "hitachi264" to irac("HITACHI_AC264", "RAR-2P2", "RAR-2P2; RAK-25NH5"),
            "hitachi296" to irac("HITACHI_AC296", "RAR-3U3", "RAR-3U3; RAS-70YHA3"),
            "hitachi344" to irac("HITACHI_AC344", "RF11T1", "RF11T1; RAS-22NK"),
            "hitachi424" to irac("HITACHI_AC424", "RAR-8P2", "RAR-8P2; RAS-AJ25H"),
            "fujitsu-arrah2e" to irac("FUJITSU_AC-ARRAH2E", "AR-RAH2E", "AR-RAH2E, AR-RAC1E, AR-RAE1E, AR-RCE1E"),
            "fujitsu-arreb1e" to irac("FUJITSU_AC-ARREB1E", "AR-REB1E", "AR-REB1E, AR-RAH1U"),
            "fujitsu-arrew4e" to irac("FUJITSU_AC-ARREW4E", "AR-REW4E", "AR-REW4E, AR-REB4E"),
            "fujitsu-ardb1" to irac("FUJITSU_AC-ARDB1", "AR-DB1", "AR-DB1, AR-DL10"),
            "fujitsu-arjw2" to irac("FUJITSU_AC-ARJW2", "AR-JW2", "AR-JW2, AR-JW17, AR-JW19"),
            "fujitsu-arry4" to irac("FUJITSU_AC-ARRY4", "AR-RY4", "AR-RY4"),
            "sharp-a907" to irac("SHARP_AC-A907", "CRMC-A907", "CRMC-A907, CRMC-A950"),
            "sharp-a705" to irac("SHARP_AC-A705", "CRMC-A705", "CRMC-A705, CRMC-A863"),
            "sharp-a903" to irac("SHARP_AC-A903", "CRMC-A903", "CRMC-A903, CRMC-820"),
            "haier" to irac("HAIER_AC", "HSU07-HEA03", "HSU07-HEA03"),
            "haier-yrw02" to irac("HAIER_AC_YRW02", "YR-W02", "YR-W02; HSU-09HMC203"),
            "haier176-a" to irac("HAIER_AC176-V9014557_A", "V9014557 A", "V9014557 (A)"),
            "haier176-b" to irac("HAIER_AC176-V9014557_B", "V9014557 B", "V9014557 (B)"),
            "haier160" to irac("HAIER_AC160", "160-bit", "KFR-26GW/83@UI-Ge"),
            "sanyo" to irac("SANYO_AC", "RCS-2HS4E", "RCS-2HS4E, RCS-2S4E; SAP-K121AHA"),
            "sanyo88" to irac("SANYO_AC88", "88-bit", "Sanyo 88-bit remotes"),
            "voltas" to irac("VOLTAS-122LZF", "122LZF", "122LZF window A/C"),
            "voltas-full" to irac("VOLTAS-UNKNOWN", "Voltas", "Voltas, full function"),
            "whirlpool-dg11j13a" to irac("WHIRLPOOL_AC-DG11J13A", "DG11J1-3A", "DG11J1-3A, DG11J1-04"),
            "whirlpool-dg11j191" to irac("WHIRLPOOL_AC-DG11J191", "DG11J1-91", "DG11J1-91"),
            "kelon" to irac("KELON", "DG11R2-01", "DG11R2-01, RCH-R0Y3"),
            "tcl" to irac("TCL112AC-TAC09CHSD", "TAC-09CHSD", "TAC-09CHSD, GYKQ-58"),
            "tcl-gz055be1" to irac("TCL112AC-GZ055BE1", "GZ-055B-E1", "GZ-055B-E1, GYKQ-52E, EACM CL/N3"),
            "electra" to irac("ELECTRA_AC", "YKR", "YKR-T/011, YKR-M/003E, YKR-H/531E"),
            "carrier64" to irac("CARRIER_AC64", "42QG5A55970", "42QG5A55970, 619EGX series"),
            "teco" to irac("TECO", "Teco", "SAC9010QC"),
            "vestel" to irac("VESTEL_AC", "BIOX", "BIOX CXP-9"),
            "neoclima" to irac("NEOCLIMA", "ZH/TY-01", "ZH/TY-01, ZCF/TL-05"),
            "goodweather" to irac("GOODWEATHER", "ZH/JT-03", "ZH/JT-03"),
            "airton" to irac("AIRTON", "RD1A1", "RD1A1"),
            "airwell" to irac("AIRWELL", "RC08W", "RC08W, RC04"),
            "amcor" to irac("AMCOR", "TAC-495", "TAC-495, TAC-444"),
            "argo" to irac("ARGO", "WREM2", "Ulisse 13 DCI (WREM2)"),
            "argo-wrem3" to irac("ARGO-WREM3", "WREM3", "Ulisse Eco (WREM3)"),
            "bosch144" to irac("BOSCH144", "RG10A", "RG10A, RG10R"),
            "corona" to irac("CORONA_AC", "AR-01", "AR-01; CSH-N series"),
            "delonghi" to irac("DELONGHI_AC", "PAC A95", "PAC A95"),
            "ecoclim" to irac("ECOCLIM", "HYSFR-P348", "HYSFR-P348"),
            "eurom" to irac("EUROM", "Polar 16CH", "Polar 16CH"),
            "mirage-kkg9ac1" to irac("MIRAGE-KKG9AC1", "KKG9A-C1", "KKG9A-C1"),
            "mirage-kkg29ac1" to irac("MIRAGE-KKG29AC1", "KKG29A-C1", "KKG29A-C1"),
            "rhoss" to irac("RHOSS", "Idrowall", "Idrowall MPCV"),
            "technibel" to irac("TECHNIBEL_AC", "IRO PLUS", "IRO PLUS"),
            "trotec" to irac("TROTEC", "PAC 3200", "PAC 3200"),
            "trotec3550" to irac("TROTEC_3550", "PAC 3550", "PAC 3550 Pro, Duux DXMA04"),
            "truma" to irac("TRUMA", "40091-86700", "40091-86700; Aventa"),
        )

    /**
     * Protocols of the largest OEM manufacturers (Midea, Gree, AUX, Haier, TCL, Hisense), most
     * common first, for brands with no documented code set. An estimate to be refined with
     * field results.
     */
    private val COMMON_OEM =
        listOf("coolix", "gree-yaw1f", "midea", "kelvinator", "gree-ybofb", "electra", "tcl", "haier-yrw02", "kelon")

    private fun brand(
        id: String,
        name: String,
        vararg sets: String,
    ) = Brand(id, name, sets.map(::model))

    private fun oemBrand(
        id: String,
        name: String,
    ) = Brand(id, name, COMMON_OEM.map(::model), BrandBasis.COMMON_OEM)

    private fun model(key: String): RemoteModel {
        val entry = SETS.getValue(key)
        return RemoteModel(key, entry.label, entry.examples, entry.encoder)
    }

    /**
     * Brands documented by IRremoteESP8266 or picked for the target markets, alphabetical, before
     * SmartIR captures are added. Within a brand the order puts the protocols most used by units
     * sold in India, Indonesia and Vietnam first, where known.
     */
    val documentedBrands: List<Brand> =
        listOf(
            brand("aeg", "AEG", "electra"),
            brand("airton", "Airton", "airton"),
            brand("airwell", "Airwell", "airwell", "coolix"),
            brand("amcor", "Amcor", "amcor"),
            oemBrand("aqua", "Aqua"),
            brand("argo", "Argo", "argo", "argo-wrem3"),
            brand("aux", "AUX", "electra"),
            brand("beko", "Beko", "coolix"),
            oemBrand("bluestar", "Blue Star"),
            brand("bosch", "Bosch", "bosch144", "coolix"),
            brand("carrier", "Carrier", "carrier64", "toshiba", "coolix", "midea"),
            oemBrand("casper", "Casper"),
            oemBrand("changhong", "Changhong"),
            brand("comfee", "Comfee", "coolix", "midea"),
            brand("cooper-hunter", "Cooper & Hunter", "gree-yaw1f", "gree-ybofb"),
            brand("corona", "Corona", "corona"),
            brand("daewoo", "Daewoo", "tcl-gz055be1"),
            brand(
                "daikin",
                "Daikin",
                "daikin160",
                "daikin",
                "daikin2",
                "daikin216",
                "daikin152",
                "daikin176",
                "daikin64",
                "daikin128",
            ),
            brand("delonghi", "De'Longhi", "delonghi", "electra"),
            brand("ecoclim", "EcoClim", "ecoclim"),
            brand("electrolux", "Electrolux", "electra", "tcl-gz055be1"),
            brand("eurom", "Eurom", "eurom"),
            brand(
                "fujitsu",
                "Fujitsu",
                "fujitsu-arrah2e",
                "fujitsu-arreb1e",
                "fujitsu-arrew4e",
                "fujitsu-ardb1",
                "fujitsu-arjw2",
                "fujitsu-arry4",
            ),
            oemBrand("funiki", "Funiki"),
            brand("ge", "General Electric", "lg"),
            oemBrand("godrej", "Godrej"),
            brand("goodweather", "Goodweather", "goodweather"),
            brand("gree", "Gree", "gree-yaw1f", "gree-ybofb", "kelvinator", "gree-yx1fsf"),
            brand("haier", "Haier", "haier-yrw02", "haier176-a", "haier176-b", "haier160", "haier"),
            brand("hisense", "Hisense", "kelon"),
            brand(
                "hitachi",
                "Hitachi",
                "hitachi424",
                "hitachi344",
                "hitachi",
                "hitachi264",
                "hitachi296",
                "hitachi1-a",
                "hitachi1-b",
            ),
            brand("kaysun", "Kaysun", "coolix", "midea"),
            brand("kelon", "Kelon", "kelon"),
            brand("kelvinator", "Kelvinator", "kelvinator"),
            brand("lg", "LG", "lg2", "lg-akb74955603", "lg-akb73757604", "lg", "lg-6711a20083v"),
            oemBrand("lloyd", "Lloyd"),
            brand("maxell", "Maxell", "mirage-kkg9ac1"),
            brand("midea", "Midea", "coolix", "midea"),
            brand("mirage", "Mirage", "mirage-kkg9ac1", "mirage-kkg29ac1"),
            brand("mitsubishi-electric", "Mitsubishi Electric", "mitsubishi", "mitsubishi136", "mitsubishi112"),
            brand("mitsubishi-heavy", "Mitsubishi Heavy", "mhi152", "mhi88"),
            oemBrand("nagakawa", "Nagakawa"),
            brand("neoclima", "Neoclima", "neoclima"),
            brand("o-general", "O General", "fujitsu-arrah2e", "fujitsu-arreb1e", "fujitsu-arrew4e", "fujitsu-arjw2"),
            oemBrand("onida", "Onida"),
            brand(
                "panasonic",
                "Panasonic",
                "panasonic-nke",
                "panasonic-dke",
                "panasonic-jke",
                "panasonic-lke",
                "panasonic-ckp",
                "panasonic-rkr",
                "panasonic32",
            ),
            oemBrand("polytron", "Polytron"),
            oemBrand("reetech", "Reetech"),
            brand("rhoss", "Rhoss", "rhoss"),
            brand("samsung", "Samsung", "samsung"),
            brand("sanyo", "Sanyo", "sanyo", "sanyo88"),
            brand("sharp", "Sharp", "sharp-a907", "sharp-a705", "sharp-a903", "kelvinator"),
            brand("soleus", "Soleus Air", "gree-yx1fsf", "neoclima"),
            oemBrand("sumikura", "Sumikura"),
            brand("tcl", "TCL", "tcl", "tcl-gz055be1"),
            brand("technibel", "Technibel", "technibel"),
            brand("teco", "Teco", "teco"),
            brand("tokio", "Tokio", "coolix"),
            brand("toshiba", "Toshiba", "toshiba", "coolix"),
            brand("transcold", "Transcold", "transcold"),
            brand("trotec", "Trotec", "trotec", "trotec3550", "midea"),
            brand("truma", "Truma", "truma"),
            brand("vestel", "Vestel", "vestel"),
            brand("voltas", "Voltas", "voltas", "voltas-full"),
            brand("whirlpool", "Whirlpool", "whirlpool-dg11j13a", "whirlpool-dg11j191"),
        )

    private val protocolModels: Map<String, RemoteModel> =
        SETS.entries.associate { (key, entry) ->
            entry.encoder.id to
                RemoteModel(key, entry.label, entry.examples, entry.encoder)
        }

    private val tableModels: Map<String, RemoteModel> by lazy {
        SmartIr.encoders.associate { it.id to RemoteModel(it.id, it.info.label, it.info.examples, it) }
    }

    /**
     * Every brand, alphabetical: [documentedBrands] plus SmartIR captures (see [SmartIr]).
     * A documented brand tries its own code sets first and the captures after them; a brand
     * with only common OEM guesses tries its captures first, since they come from its own remotes.
     */
    val brands: List<Brand> by lazy { mergeBrands(documentedBrands, SmartIr.index.brands) }

    private fun mergeBrands(
        documented: List<Brand>,
        links: List<BrandLink>,
    ): List<Brand> {
        val byId = documented.associateBy { it.id }.toMutableMap()
        links.forEach { link ->
            val linked = link.codeSets.map { id -> protocolModels[id] ?: tableModels.getValue(id) }
            val existing = byId[link.brandId]
            byId[link.brandId] =
                when {
                    existing == null -> {
                        Brand(link.brandId, link.brandName, linked)
                    }

                    existing.basis == BrandBasis.COMMON_OEM -> {
                        Brand(existing.id, existing.name, (linked + existing.models).distinctBy { it.encoder.id })
                    }

                    else -> {
                        existing.copy(models = (existing.models + linked).distinctBy { it.encoder.id })
                    }
                }
        }
        return byId.values.sortedBy { it.name.lowercase() }
    }

    private val encoders: Map<String, AcEncoder> by lazy {
        protocolModels.mapValues { it.value.encoder } + tableModels.mapValues { it.value.encoder }
    }

    /** Protocol encoders only, without SmartIR tables. */
    val protocolEncoders: Collection<AcEncoder> get() = protocolModels.values.map { it.encoder }

    fun brand(id: String): Brand? = brands.firstOrNull { it.id == id }

    /** Every code set this library can encode. */
    val allEncoders: Collection<AcEncoder> get() = encoders.values

    /** Looks up a code set by the id stored with a saved air conditioner. */
    fun encoder(id: String): AcEncoder? = encoders[id]
}
