package app.pakka.speech

import app.pakka.core.nlu.IntentGrammar
import app.pakka.core.nlu.Phrases
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Plan 2 A7 Step 1b: Vosk silently drops grammar words that aren't in the model's lexicon, so
 * every word of the phrase table must be spelled exactly as the model spells it. The word list
 * comes from `scripts/fetch_models.py` (read from the model's graph/Gr.fst symbol table).
 */
class VoskVocabularyTest {
    private val words: Set<String> by lazy {
        val f = File("../../models/vosk-hi-words.txt")
        check(f.exists()) { "missing ${f.absolutePath}: run python scripts/fetch_models.py" }
        f.readLines().toSet()
    }

    @Test
    fun everyGrammarWordIsInTheModel() {
        val vocab = IntentGrammar(Phrases.DEFAULT).vocabulary()
        assertTrue(vocab.size > 60, "vocabulary has ${vocab.size} words")
        assertTrue(words.size > 100_000, "word list has ${words.size} entries")
        assertTrue("सो" in vocab && "एसी" in vocab, "the bedtime and AC words are in the grammar")
        val missing = vocab.filter { it !in words }
        assertEquals(emptyList(), missing)
        println("vocabulary ${vocab.size} words, all in the model")
    }

    @Test
    fun theGrammarJsonListsEveryWordAndUnk() {
        val g = IntentGrammar(Phrases.DEFAULT)
        val json = Recogniser.grammarJson(g)
        assertTrue(json.startsWith("[") && json.endsWith("]"))
        assertTrue("\"[unk]\"" in json)
        for (w in g.vocabulary()) assertTrue("\"$w\"" in json, w)
    }
}
