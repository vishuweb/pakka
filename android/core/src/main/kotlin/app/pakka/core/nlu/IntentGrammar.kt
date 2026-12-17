package app.pakka.core.nlu

import app.pakka.core.model.CommandIntent
import java.util.Locale

sealed interface Understood {
    data class Matched(val intent: CommandIntent, val slots: Map<String, Int>) : Understood
    data object NoMatch : Understood
}

/**
 * Maps one utterance to an intent by whole-utterance match against the phrase table.
 * Input is Devanagari from the recogniser or Latin from typed input and tests; both are normalised
 * (case, punctuation, spelling variants: see [NumberWords.key]) before matching.
 * The parent's own phrasings arrive through [extra] and are tried after the defaults.
 */
class IntentGrammar(
    phrases: Map<CommandIntent, List<PhraseEntry>>,
    extra: Map<CommandIntent, List<PhraseEntry>> = emptyMap(),
) {
    private class Template(val intent: CommandIntent, val tokens: List<String>)

    private val entries: List<Pair<CommandIntent, PhraseEntry>> =
        (phrases.entries + extra.entries).flatMap { (intent, list) -> list.map { intent to it } }

    private val templates: List<Template> = entries.flatMap { (intent, e) ->
        listOf(e.latin, e.deva).map { s ->
            val tokens = normalise(s)
            require(tokens.isNotEmpty()) { "empty phrase for $intent" }
            tokens.filter { isSlot(it) }.forEach { require(slotName(it) in SLOT_RANGES) { "unknown slot $it in \"$s\"" } }
            Template(intent, tokens)
        }
    }

    private val vocab: List<String> = buildSet {
        for ((_, e) in entries) for (t in e.deva.split(' ')) if (t.isNotBlank() && !isSlot(t)) add(t)
        for (n in 1..30) add(NumberWords.deva(n))
        for (e in Phrases.ORDINALS.values) add(e.deva)
    }.sorted()

    fun match(utterance: String): Understood {
        val tokens = normalise(utterance)
        if (tokens.isEmpty()) return Understood.NoMatch
        for (t in templates) {
            val slots = matchTemplate(t.tokens, tokens) ?: continue
            return Understood.Matched(t.intent, slots)
        }
        return Understood.NoMatch
    }

    /** Devanagari words as written in the phrase table, for the recogniser's grammar (plan 2 A7 checks them against words.txt). */
    fun vocabulary(): List<String> = vocab

    private fun matchTemplate(template: List<String>, tokens: List<String>): Map<String, Int>? {
        if (template.size != tokens.size) return null
        val slots = LinkedHashMap<String, Int>()
        for (i in template.indices) {
            val want = template[i]
            if (isSlot(want)) {
                val name = slotName(want)
                val v = slotValue(name, tokens[i]) ?: return null
                if (v !in SLOT_RANGES.getValue(name)) return null
                slots[name] = v
            } else if (want != tokens[i]) {
                return null
            }
        }
        return slots
    }

    private fun slotValue(name: String, token: String): Int? =
        if (name == "slot") Phrases.ordinal(token) ?: NumberWords.parse(token) else NumberWords.parse(token)

    companion object {
        /** Values a slot accepts. A temperature outside 18..30 still matches, so the safety check can refuse it with a spoken reason. */
        val SLOT_RANGES: Map<String, IntRange> = mapOf(
            "temp" to 1..30, "level" to 1..5, "hour" to 1..12, "hours" to 1..12, "slot" to 1..5,
        )

        private fun isSlot(t: String) = t.length > 2 && t.startsWith("{") && t.endsWith("}")
        private fun slotName(t: String) = t.substring(1, t.length - 1)

        /**
         * Splits [s] into matching keys: joiners and dots removed ("A.C." -> "ac"), other punctuation is a space,
         * then each word goes through [NumberWords.key]. Slot placeholders like {temp} are kept as they are.
         */
        fun normalise(s: String): List<String> {
            val cleaned = buildString {
                for (c in s.lowercase(Locale.ROOT)) when {
                    c == '.' || c == '‌' || c == '‍' -> Unit
                    c.isLetterOrDigit() || c == '{' || c == '}' || isMark(c) -> append(c)
                    else -> append(' ')
                }
            }
            return cleaned.split(' ').filter { it.isNotEmpty() }.map { if (isSlot(it)) it else NumberWords.key(it) }
        }

        private fun isMark(c: Char): Boolean = when (Character.getType(c).toByte()) {
            Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
            else -> false
        }
    }
}
