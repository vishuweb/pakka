package app.pakka.core.nlu

import app.pakka.core.model.CommandIntent
import app.pakka.core.model.CommandIntent.*

/** One phrase in both scripts. Slots are written {temp} (1..30), {level} (1..5), {hour} (1..12), {hours} (1..12), {slot} (1..5). */
data class PhraseEntry(val latin: String, val deva: String)

/**
 * The fixed-phrase table (spec Appendix A): the one place to edit phrases.
 * Devanagari spellings must match the Vosk model's words.txt; plan 2 Task A7 checks every word on the real file.
 * Matching is whole-utterance: extra words make it a no-match, never a guess.
 */
object Phrases {
    private fun p(latin: String, deva: String) = PhraseEntry(latin, deva)

    val DEFAULT: Map<CommandIntent, List<PhraseEntry>> = linkedMapOf(
        ROUTINE_SLEEP to listOf(
            p("so raha hoon", "सो रहा हूँ"),
            p("so rahi hoon", "सो रही हूँ"),
            p("sone ja raha hoon", "सोने जा रहा हूँ"),
            p("sone ja rahi hoon", "सोने जा रही हूँ"),
            p("good night", "गुड नाइट"),
            p("goodnight", "गुड नाइट"),
            p("sone wala ac", "सोने वाला एसी"),
            p("sone wala ac lagao", "सोने वाला एसी लगाओ"),
            p("sone wala ac laga do", "सोने वाला एसी लगा दो"),
        ),
        ROUTINE_WAKE to listOf(
            p("uth gaya", "उठ गया"),
            p("uth gayi", "उठ गई"),
            p("subah ho gayi", "सुबह हो गई"),
            p("good morning", "गुड मॉर्निंग"),
        ),
        AC_ON to listOf(
            p("ac chalao", "एसी चलाओ"),
            p("ac chala do", "एसी चला दो"),
            p("ac on karo", "एसी ऑन करो"),
            p("ac on kar do", "एसी ऑन कर दो"),
            p("ac on", "एसी ऑन"),
        ),
        AC_OFF to listOf(
            p("ac band karo", "एसी बंद करो"),
            p("ac band kar do", "एसी बंद कर दो"),
            p("ac band", "एसी बंद"),
            p("ac off karo", "एसी ऑफ करो"),
            p("ac off kar do", "एसी ऑफ कर दो"),
            p("ac off", "एसी ऑफ"),
        ),
        AC_SET_TEMP to listOf(
            p("ac {temp} pe", "एसी {temp} पे"),
            p("ac {temp} par", "एसी {temp} पर"),
            p("ac {temp} karo", "एसी {temp} करो"),
            p("ac {temp} pe karo", "एसी {temp} पे करो"),
            p("ac {temp} kar do", "एसी {temp} कर दो"),
            p("ac {temp} pe kar do", "एसी {temp} पे कर दो"),
            p("ac {temp} par kar do", "एसी {temp} पर कर दो"),
            p("ac {temp} degree kar do", "एसी {temp} डिग्री कर दो"),
            p("ac {temp} pe chalao", "एसी {temp} पे चलाओ"),
            p("ac {temp} degree", "एसी {temp} डिग्री"),
            p("{temp} degree karo", "{temp} डिग्री करो"),
            p("{temp} degree kar do", "{temp} डिग्री कर दो"),
        ),
        AC_COOLER to listOf(
            p("thoda thanda karo", "थोड़ा ठंडा करो"),
            p("thanda karo", "ठंडा करो"),
            p("thoda thanda kar do", "थोड़ा ठंडा कर दो"),
            p("thanda kar do", "ठंडा कर दो"),
            p("aur thanda kar do", "और ठंडा कर दो"),
            p("aur thanda", "और ठंडा"),
            p("aur thanda karo", "और ठंडा करो"),
        ),
        AC_WARMER to listOf(
            p("thoda garam karo", "थोड़ा गरम करो"),
            p("garam karo", "गरम करो"),
            p("thoda garam kar do", "थोड़ा गरम कर दो"),
            p("garam kar do", "गरम कर दो"),
            p("kam thanda kar do", "कम ठंडा कर दो"),
            p("aur garam", "और गरम"),
            p("kam thanda", "कम ठंडा"),
            p("kam thanda karo", "कम ठंडा करो"),
        ),
        AC_SLEEP_ON to listOf(
            p("sleep mode lagao", "स्लीप मोड लगाओ"),
            p("sleep mode laga do", "स्लीप मोड लगा दो"),
            p("sleep mode on karo", "स्लीप मोड ऑन करो"),
            p("ac sleep mode pe", "एसी स्लीप मोड पे"),
        ),
        AC_OFF_AT to listOf(
            p("{hour} baje band karna", "{hour} बजे बंद करना"),
            p("{hour} baje band karo", "{hour} बजे बंद करो"),
            p("{hour} baje band kar do", "{hour} बजे बंद कर दो"),
            p("ac {hour} baje band kar do", "एसी {hour} बजे बंद कर दो"),
            p("{hour} baje band", "{hour} बजे बंद"),
            p("ac {hour} baje band karna", "एसी {hour} बजे बंद करना"),
            p("ac {hour} baje band karo", "एसी {hour} बजे बंद करो"),
            p("{hours} ghante baad band", "{hours} घंटे बाद बंद"),
            p("{hours} ghante baad band karna", "{hours} घंटे बाद बंद करना"),
            p("{hours} ghante baad band karo", "{hours} घंटे बाद बंद करो"),
            p("{hours} ghante baad band kar do", "{hours} घंटे बाद बंद कर दो"),
            p("ac {hours} ghante baad band karo", "एसी {hours} घंटे बाद बंद करो"),
        ),
        AC_STATUS to listOf(
            p("ac kitne pe hai", "एसी कितने पे है"),
            p("ac kitne par hai", "एसी कितने पर है"),
        ),
        FAN_SPEED to listOf(
            p("pankha {level} pe", "पंखा {level} पे"),
            p("pankha {level} par", "पंखा {level} पर"),
            p("pankha {level} karo", "पंखा {level} करो"),
            p("pankha {level} kar do", "पंखा {level} कर दो"),
            p("pankha {level} pe kar do", "पंखा {level} पे कर दो"),
            p("fan {level}", "फैन {level}"),
            p("fan {level} pe", "फैन {level} पे"),
        ),
        FAN_OFF to listOf(
            p("pankha band karo", "पंखा बंद करो"),
            p("pankha band kar do", "पंखा बंद कर दो"),
            p("fan band kar do", "फैन बंद कर दो"),
            p("pankha band", "पंखा बंद"),
            p("fan band karo", "फैन बंद करो"),
            p("fan off", "फैन ऑफ"),
        ),
        FAN_ON to listOf(
            p("pankha chalao", "पंखा चलाओ"),
            p("pankha chala do", "पंखा चला दो"),
            p("fan chala do", "फैन चला दो"),
            p("pankha on karo", "पंखा ऑन करो"),
            p("fan chalao", "फैन चलाओ"),
            p("fan on", "फैन ऑन"),
        ),
        TV_OFF to listOf(
            p("tv band karo", "टीवी बंद करो"),
            p("tv band kar do", "टीवी बंद कर दो"),
            p("tv band", "टीवी बंद"),
            p("tv off", "टीवी ऑफ"),
        ),
        TV_ON to listOf(
            p("tv chalao", "टीवी चलाओ"),
            p("tv chala do", "टीवी चला दो"),
            p("tv on karo", "टीवी ऑन करो"),
            p("tv on", "टीवी ऑन"),
        ),
        TV_VOL_UP to listOf(
            p("awaaz badhao", "आवाज़ बढ़ाओ"),
            p("awaaz badha do", "आवाज़ बढ़ा दो"),
            p("awaaz tez kar do", "आवाज़ तेज़ कर दो"),
            p("tv ki awaaz badha do", "टीवी की आवाज़ बढ़ा दो"),
            p("awaaz tez karo", "आवाज़ तेज़ करो"),
            p("tv ki awaaz badhao", "टीवी की आवाज़ बढ़ाओ"),
        ),
        TV_VOL_DOWN to listOf(
            p("awaaz kam karo", "आवाज़ कम करो"),
            p("awaaz kam kar do", "आवाज़ कम कर दो"),
            p("awaaz dheemi kar do", "आवाज़ धीमी कर दो"),
            p("tv ki awaaz kam kar do", "टीवी की आवाज़ कम कर दो"),
            p("awaaz dheemi karo", "आवाज़ धीमी करो"),
            p("tv ki awaaz kam karo", "टीवी की आवाज़ कम करो"),
        ),
        TV_FAV to listOf(
            p("{slot} channel", "{slot} चैनल"),
            p("{slot} channel lagao", "{slot} चैनल लगाओ"),
            p("{slot} channel laga do", "{slot} चैनल लगा दो"),
        ),
        TV_FIX to listOf(
            p("tv theek karo", "टीवी ठीक करो"),
            p("tv theek kar do", "टीवी ठीक कर दो"),
            p("tv nahi chal raha", "टीवी नहीं चल रहा"),
        ),
        YES to listOf(
            p("haan", "हाँ"),
            p("ha", "हां"),
            p("haan ji", "हाँ जी"),
            p("ji haan", "जी हाँ"),
            p("theek hai", "ठीक है"),
        ),
        NO to listOf(
            p("nahi", "नहीं"),
            p("nahin", "नहीं"),
            p("ruko", "रुको"),
            p("mat karo", "मत करो"),
            p("rehne do", "रहने दो"),
            p("nahi chahiye", "नहीं चाहिए"),
        ),
        REPEAT to listOf(
            p("kya kaha", "क्या कहा"),
            p("phir se bolo", "फिर से बोलो"),
            p("dobara bolo", "दोबारा बोलो"),
        ),
        HELP to listOf(
            p("madad", "मदद"),
            p("kya kar sakte ho", "क्या कर सकते हो"),
            p("help", "हेल्प"),
        ),
    )

    /** Favourite-channel ordinals for the {slot} slot; the Devanagari spelling goes in the vocabulary. */
    val ORDINALS: Map<Int, PhraseEntry> = linkedMapOf(
        1 to p("pehla", "पहला"),
        2 to p("doosra", "दूसरा"),
        3 to p("teesra", "तीसरा"),
        4 to p("chautha", "चौथा"),
        5 to p("paanchva", "पांचवां"),
    )

    private val ORDINAL_VARIANTS: Map<Int, List<String>> = mapOf(
        1 to listOf("pahla"),
        4 to listOf("chotha"),
        5 to listOf("paanchvan", "panchvan", "पांचवा"),
    )

    private val ORDINAL_BY_KEY: Map<String, Int> = buildMap {
        for ((n, e) in ORDINALS) for (s in listOf(e.latin, e.deva) + ORDINAL_VARIANTS[n].orEmpty()) put(NumberWords.key(s), n)
    }

    /** "pehla" -> 1 ... "paanchva" -> 5; anything else is null. */
    fun ordinal(token: String): Int? = ORDINAL_BY_KEY[NumberWords.key(token)]
}
