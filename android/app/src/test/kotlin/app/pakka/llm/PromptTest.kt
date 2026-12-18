package app.pakka.llm

import app.pakka.core.nlu.ToolSchema
import com.google.gson.JsonParser
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PromptTest {
    @Test
    fun theWavHeaderDescribes16kMonoPcm16() {
        val pcm = ByteArray(32_000) { (it % 7).toByte() }   // one second
        val wav = Prompt.wav(pcm)
        val b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals(36 + pcm.size, b.getInt(4))
        assertEquals("WAVEfmt ", String(wav, 8, 8))
        assertEquals(16, b.getInt(16))
        assertEquals(1, b.getShort(20).toInt(), "PCM")
        assertEquals(1, b.getShort(22).toInt(), "mono")
        assertEquals(16_000, b.getInt(24))
        assertEquals(32_000, b.getInt(28), "byte rate")
        assertEquals(2, b.getShort(32).toInt(), "block align")
        assertEquals(16, b.getShort(34).toInt(), "bits")
        assertEquals("data", String(wav, 36, 4))
        assertEquals(pcm.size, b.getInt(40))
        assertEquals(pcm.toList(), wav.copyOfRange(44, wav.size).toList())
    }

    @Test
    fun audioIsCappedAt30SecondsAndKeptToWholeSamples() {
        assertEquals(44 + 960_000, Prompt.wav(ByteArray(1_200_000)).size, "the model takes at most 30 s")
        assertEquals(44 + 100, Prompt.wav(ByteArray(101)).size, "an odd byte is dropped")
    }

    @Test
    fun everyToolIsDeclaredWithTheCoreSchema() {
        val decl = Prompt.declarations()
        assertEquals(ToolSchema.tools.map { it.name }, decl.map { JsonParser.parseString(it).asJsonObject["name"].asString })
        for ((spec, json) in ToolSchema.tools.zip(decl)) {
            val o = JsonParser.parseString(json).asJsonObject
            assertTrue(o["description"].asString.isNotBlank(), spec.name)
            assertEquals(JsonParser.parseString(ToolSchema.jsonSchemaFor(spec.name)), o["parameters"], spec.name)
        }
    }

    @Test
    fun theSystemPromptStatesTheRules() {
        val s = Prompt.SYSTEM
        for (rule in listOf("ask_clarify", "18", "30", "STATE", "at most 5")) assertTrue(rule in s, rule)
    }

    @Test
    fun theUserTurnCarriesTheStateAndTheTypedWords() {
        val audio = Prompt.userTurn("ac=on COOL 26; time=22:40; night=true", typed = null)
        assertTrue(audio.startsWith("STATE: ac=on COOL 26; time=22:40; night=true"), audio)
        assertTrue("audio" in audio, audio)
        val typed = Prompt.userTurn("ac=unknown", typed = "  thoda thanda kar do ")
        assertTrue(typed.startsWith("STATE: ac=unknown"), typed)
        assertTrue(typed.endsWith("\"thoda thanda kar do\""), typed)
    }
}
