package app.pakka.core.nlu

import java.util.Locale

/**
 * Hindi number words 1..30 in Latin (typed input, tests) and Devanagari (the recogniser), plus digits.
 * The first spelling of each list is the one [word] and [deva] return; the others are common variants.
 * Devanagari spellings must match the Vosk model's words.txt; plan 2 Task A7 checks them on the real file.
 */
object NumberWords {
    private val LATIN: List<List<String>> = listOf(
        listOf("ek"),
        listOf("do"),
        listOf("teen"),
        listOf("chaar", "char"),
        listOf("paanch", "panch"),
        listOf("chhah", "chhe", "che"),
        listOf("saat"),
        listOf("aath"),
        listOf("nau"),
        listOf("das"),
        listOf("gyarah", "gyaarah"),
        listOf("barah", "baarah"),
        listOf("terah"),
        listOf("chaudah"),
        listOf("pandrah"),
        listOf("solah"),
        listOf("satrah", "sattrah"),
        listOf("atharah", "attharah"),
        listOf("unnees", "unnis"),
        listOf("bees"),
        listOf("ikkees", "ikkis"),
        listOf("baees", "bais", "baais"),
        listOf("teis", "teees", "teyis"),
        listOf("chaubees", "chaubis", "chobis"),
        listOf("pachchees", "pachchis", "pachees", "pachis"),
        listOf("chhabbis", "chhabbees", "chabbis", "chabbees"),
        listOf("sattaees", "sattais", "sattayis"),
        listOf("atthaees", "atthais", "athais"),
        listOf("untees", "untis", "unatees"),
        listOf("tees"),
    )

    private val DEVA: List<List<String>> = listOf(
        listOf("एक"),
        listOf("दो"),
        listOf("तीन"),
        listOf("चार"),
        listOf("पांच"),
        listOf("छह", "छः", "छे"),
        listOf("सात"),
        listOf("आठ"),
        listOf("नौ"),
        listOf("दस"),
        listOf("ग्यारह"),
        listOf("बारह"),
        listOf("तेरह"),
        listOf("चौदह"),
        listOf("पंद्रह", "पन्द्रह"),
        listOf("सोलह"),
        listOf("सत्रह"),
        listOf("अठारह"),
        listOf("उन्नीस"),
        listOf("बीस"),
        listOf("इक्कीस"),
        listOf("बाईस"),
        listOf("तेईस"),
        listOf("चौबीस"),
        listOf("पच्चीस"),
        listOf("छब्बीस"),
        listOf("सत्ताईस"),
        listOf("अट्ठाईस", "अठाईस"),
        listOf("उनतीस", "उन्तीस"),
        listOf("तीस"),
    )

    // Declared before BY_KEY: object properties initialise in order, and BY_KEY calls key().
    private val FINAL_H = Regex("([aeiou])h$")

    /** Base letters of the precomposed nukta letters U+0958..U+095F. */
    private const val NUKTA_BASE = "कखगजडढफय"

    private val BY_KEY: Map<String, Int> = buildMap {
        for (n in 1..30) for (s in spellings(n)) {
            val prev = put(key(s), n)
            require(prev == null || prev == n) { "number spelling \"$s\" is both $prev and $n" }
        }
    }

    /** "chhabbis", "chabbis", "छब्बीस", "26" -> 26. Anything else, or outside 1..30, is null. */
    fun parse(token: String): Int? {
        val t = token.trim()
        if (t.isEmpty()) return null
        val ascii = t.map { if (it in '०'..'९') '0' + (it - '०') else it }.joinToString("")
        if (ascii.all { it in '0'..'9' }) return ascii.toIntOrNull()?.takeIf { it in 1..30 }
        return BY_KEY[key(t)]
    }

    /** Latin spelling of [n] (1..30), for tests and typed input. */
    fun word(n: Int): String = LATIN[index(n)].first()

    /** Devanagari spelling of [n] (1..30), the one put in the recogniser's vocabulary. */
    fun deva(n: Int): String = DEVA[index(n)].first()

    /** Every spelling of [n] the parser accepts, Latin then Devanagari. */
    fun spellings(n: Int): List<String> = LATIN[index(n)] + DEVA[index(n)]

    /**
     * The matching key for one token. Latin: lower case, "chh" -> "ch", "w" -> "v", "z" -> "j",
     * doubled vowels folded ("ee" -> "i", "oo" -> "u", "aa" -> "a"), a final "h" after a vowel dropped.
     * Devanagari: chandrabindu -> anusvara; nukta, visarga and joiners removed.
     */
    fun key(token: String): String =
        if (token.any { it in 'ऀ'..'ॿ' }) devaKey(token) else latinKey(token)

    private fun index(n: Int): Int {
        require(n in 1..30) { "number words cover 1..30, not $n" }
        return n - 1
    }

    private fun latinKey(token: String): String {
        var s = token.lowercase(Locale.ROOT).replace("chh", "ch").replace('w', 'v').replace('z', 'j')
        while (true) {
            val next = s.replace("aa", "a").replace("ee", "i").replace("ii", "i").replace("oo", "u").replace("uu", "u")
            if (next == s) break
            s = next
        }
        return FINAL_H.replace(s, "$1")
    }

    private fun devaKey(token: String): String = buildString {
        for (c in token) when (c) {
            'ँ' -> append('ं')
            '़', 'ः', '‌', '‍' -> Unit
            in 'क़'..'य़' -> append(NUKTA_BASE[c - 'क़'])
            else -> append(c)
        }
    }
}
