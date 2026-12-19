package app.pakka.core.nlu

import app.pakka.core.model.CommandIntent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class IntentGrammarTest {
    private val grammar = IntentGrammar(Phrases.DEFAULT)

    private fun matched(u: String): Understood.Matched {
        val r = grammar.match(u)
        assertIs<Understood.Matched>(r, "expected a match for \"$u\"")
        return r
    }

    @Test fun `bedtime phrases`() = listOf("so raha hoon", "sone ja raha hoon", "good night")
        .forEach { assertEquals(CommandIntent.ROUTINE_SLEEP, matched(it).intent) }

    @Test fun `temperature slot from Hindi words and digits`() {
        assertEquals(mapOf("temp" to 26), matched("ac chhabbis pe").slots)
        assertEquals(mapOf("temp" to 24), matched("ac 24 karo").slots)
        assertEquals(CommandIntent.AC_SET_TEMP, matched("AC chabbis pe").intent)
    }

    /** People say "kar do" more than "karo": "AC 22 kar do" went to the slow model on the realme (19 Dec). */
    @Test fun `kar do and other do forms match like karo`() {
        assertEquals(mapOf("temp" to 22), matched("AC 22 kar do").slots)
        assertEquals(mapOf("temp" to 22), matched("एसी बाईस कर दो").slots)
        assertEquals(CommandIntent.AC_SET_TEMP, matched("ac chaubis pe kar do").intent)
        assertEquals(mapOf("temp" to 24), matched("24 degree kar do").slots)
        mapOf(
            "ac on kar do" to CommandIntent.AC_ON,
            "ac off kar do" to CommandIntent.AC_OFF,
            "thoda thanda kar do" to CommandIntent.AC_COOLER,
            "thanda kar do" to CommandIntent.AC_COOLER,
            "garam kar do" to CommandIntent.AC_WARMER,
            "sleep mode laga do" to CommandIntent.AC_SLEEP_ON,
            "sone wala ac laga do" to CommandIntent.ROUTINE_SLEEP,
            "4 baje band kar do" to CommandIntent.AC_OFF_AT,
            "2 ghante baad band kar do" to CommandIntent.AC_OFF_AT,
            "pankha 3 kar do" to CommandIntent.FAN_SPEED,
            "pankha band kar do" to CommandIntent.FAN_OFF,
            "pankha chala do" to CommandIntent.FAN_ON,
            "tv band kar do" to CommandIntent.TV_OFF,
            "tv chala do" to CommandIntent.TV_ON,
            "awaaz badha do" to CommandIntent.TV_VOL_UP,
            "awaaz kam kar do" to CommandIntent.TV_VOL_DOWN,
            "doosra channel laga do" to CommandIntent.TV_FAV,
            "tv theek kar do" to CommandIntent.TV_FIX,
        ).forEach { (u, intent) -> assertEquals(intent, matched(u).intent, u) }
        // "mat karo" (no) has no "kar do" form: "mat kar do" stays a no-match rather than a guess.
        assertEquals(Understood.NoMatch, grammar.match("mat kar do"))
    }

    @Test fun `fan level`() = assertEquals(mapOf("level" to 2), matched("pankha do pe").slots)

    @Test fun `fan level above 5 is not a fan command`() = assertEquals(Understood.NoMatch, grammar.match("pankha saat pe"))

    @Test fun `relative commands carry no number`() {
        val m = matched("thoda thanda karo")
        assertEquals(CommandIntent.AC_COOLER, m.intent)
        assertEquals(emptyMap(), m.slots)
    }

    @Test fun `Devanagari from the recogniser`() {
        assertEquals(CommandIntent.ROUTINE_SLEEP, matched("सो रहा हूँ").intent)
        assertEquals(26, NumberWords.parse("छब्बीस"))
        assertEquals(mapOf("temp" to 26), matched("एसी छब्बीस पे").slots)
    }

    @Test fun `chandrabindu and anusvara spellings match each other`() =
        assertEquals(CommandIntent.ROUTINE_SLEEP, matched("सो रहा हूं").intent)

    @Test fun `unknown is NoMatch, never a guess`() = assertEquals(Understood.NoMatch, grammar.match("kal raat jaisa kar do"))

    @Test fun `extra words around a phrase are NoMatch`() = assertEquals(Understood.NoMatch, grammar.match("ac chhabbis pe nahi"))

    @Test fun `empty and punctuation-only input is NoMatch`() {
        assertEquals(Understood.NoMatch, grammar.match(""))
        assertEquals(Understood.NoMatch, grammar.match(" ?! "))
    }

    @Test fun `case, punctuation and spaces are ignored`() =
        assertEquals(CommandIntent.AC_OFF, matched("  AC band karo! ").intent)

    @Test fun `off-time by clock hour and by hours from now`() {
        val a = matched("4 baje band karna")
        assertEquals(CommandIntent.AC_OFF_AT, a.intent)
        assertEquals(mapOf("hour" to 4), a.slots)
        val b = matched("do ghante baad band")
        assertEquals(CommandIntent.AC_OFF_AT, b.intent)
        assertEquals(mapOf("hours" to 2), b.slots)
    }

    @Test fun `favourite channel ordinals`() {
        assertEquals(mapOf("slot" to 1), matched("pehla channel").slots)
        assertEquals(mapOf("slot" to 5), matched("paanchva channel").slots)
    }

    @Test fun `yes and no`() {
        assertEquals(CommandIntent.YES, matched("haan").intent)
        assertEquals(CommandIntent.NO, matched("nahi").intent)
    }

    @Test fun `the parent's own phrasing comes in through extra`() {
        val g = IntentGrammar(Phrases.DEFAULT, mapOf(CommandIntent.ROUTINE_SLEEP to listOf(PhraseEntry("ab sona hai", "अब सोना है"))))
        assertEquals(CommandIntent.ROUTINE_SLEEP, (g.match("ab sona hai") as Understood.Matched).intent)
        assertEquals(CommandIntent.ROUTINE_SLEEP, (g.match("अब सोना है") as Understood.Matched).intent)
    }

    @Test fun `every intent in the spec table has at least one phrase`() {
        val withPhrases = Phrases.DEFAULT.filterValues { it.isNotEmpty() }.keys
        assertEquals(CommandIntent.entries.toSet(), withPhrases)
    }

    @Test fun `no phrase belongs to two intents`() {
        val owners = HashMap<String, CommandIntent>()
        for ((intent, list) in Phrases.DEFAULT) for (p in list) for (s in listOf(p.latin, p.deva)) {
            val key = IntentGrammar.normalise(s).joinToString(" ")
            val prev = owners.put(key, intent)
            assertTrue(prev == null || prev == intent, "\"$s\" is listed under $prev and $intent")
        }
    }

    @Test fun `every Latin phrase and its Devanagari twin mean the same`() {
        for ((intent, list) in Phrases.DEFAULT) for (p in list) {
            for (s in listOf(p.latin, p.deva)) {
                val example = s.replace("{temp}", "26").replace("{level}", "2").replace("{hour}", "4")
                    .replace("{hours}", "2").replace("{slot}", "3")
                assertEquals(intent, (grammar.match(example) as? Understood.Matched)?.intent, "\"$example\"")
            }
        }
    }

    @Test fun `number words 1 to 30 round-trip`() = (1..30).forEach { assertEquals(it, NumberWords.parse(NumberWords.word(it))) }

    @Test fun `number words in Devanagari 1 to 30 round-trip`() =
        (1..30).forEach { assertEquals(it, NumberWords.parse(NumberWords.deva(it))) }

    @Test fun `numbers outside 1 to 30 and non-numbers are null`() {
        listOf("0", "31", "100", "-5", "kal", "", "चालीस").forEach { assertEquals(null, NumberWords.parse(it), it) }
    }

    @Test fun `no two numbers share a spelling`() {
        val seen = HashMap<String, Int>()
        for (n in 1..30) for (s in NumberWords.spellings(n)) {
            val prev = seen.put(NumberWords.key(s), n)
            assertTrue(prev == null || prev == n, "\"$s\" is both $prev and $n")
        }
    }

    @Test fun `vocabulary covers every phrase word`() {
        val vocab = grammar.vocabulary().toSet()
        for (list in Phrases.DEFAULT.values) for (p in list) {
            for (t in p.deva.split(' ').filter { it.isNotBlank() }) {
                if (t.startsWith("{")) continue
                assertTrue(t in vocab, "\"$t\" from \"${p.deva}\" is missing from vocabulary()")
            }
        }
        // the number words a slot can take
        (1..30).forEach { assertTrue(NumberWords.deva(it) in vocab, NumberWords.deva(it)) }
        Phrases.ORDINALS.values.forEach { assertTrue(it.deva in vocab, it.deva) }
    }

    @Test fun `vocabulary is Devanagari only`() =
        grammar.vocabulary().forEach { w -> assertTrue(w.all { it in 'ऀ'..'ॿ' }, "\"$w\" is not Devanagari") }

    // ---- D3: the live words on the dock, in Latin script ----

    @Test fun `every recogniser word has a Latin spelling`() =
        grammar.vocabulary().forEach { w ->
            val latin = grammar.latinLine(w)
            assertTrue(latin.isNotEmpty() && latin.all { it.code < 128 }, "\"$w\" reads as \"$latin\"")
        }

    @Test fun `live words read in Latin script`() {
        assertEquals("AC 24 kar do", grammar.latinLine("एसी चौबीस कर दो"))
        assertEquals("TV band", grammar.latinLine("टीवी बंद"))
        assertEquals("Doosra channel", grammar.latinLine("दूसरा चैनल"))
        assertEquals("", grammar.latinLine(""))
        assertEquals("AC band", grammar.latinLine("एसी कल बंद"))   // a word outside the table is dropped
    }

    /** "दो" is both the number 2 and the "do" of "kar do": the phrase word wins, so "kar do" never reads "kar 2". */
    @Test fun `phrase words win over number words`() {
        assertEquals("AC 24 kar do", grammar.latinLine("एसी चौबीस कर दो"))
        assertEquals("Pankha do pe", grammar.latinLine("पंखा दो पे"))
        assertEquals("Pankha 3 pe", grammar.latinLine("पंखा तीन पे"))
    }

    @Test fun `no Devanagari is ever shown`() {
        for (s in listOf("कल", "एसी कल", "नमस्ते दुनिया", "सो रहा हूँ अभी")) {
            val latin = grammar.latinLine(s)
            assertTrue(latin.none { it in 'ऀ'..'ॿ' }, "\"$s\" reads as \"$latin\"")
        }
        assertEquals("", grammar.latinLine("कल"))
        assertEquals("So raha hoon", grammar.latinLine("सो रहा हूँ अभी"))
    }
}
