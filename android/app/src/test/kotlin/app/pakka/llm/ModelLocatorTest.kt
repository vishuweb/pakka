package app.pakka.llm

import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ModelLocatorTest {
    private val good = "pakka model bytes".toByteArray()
    private val other = "other model bytes".toByteArray()   // same length, different hash
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private val pin = ModelPin("abc123", good.size.toLong(), sha(good))
    private val bigPin = ModelPin("def456", 1000, "0".repeat(64))

    private class MemoryChecked : CheckedStore {
        val map = HashMap<String, String>()
        override fun get(key: String) = map[key]
        override fun put(key: String, sha256: String) { map[key] = sha256 }
    }

    private inner class Rig {
        val root: File = Files.createTempDirectory("models").toFile()
        val first = File(root, "app").apply { mkdirs() }
        val second = File(root, "tmp").apply { mkdirs() }
        val checked = MemoryChecked()
        var hashes = 0
        val locator = ModelLocator(listOf(first, second), listOf(pin, bigPin), checked) { f -> hashes++; ModelLocator.sha256Of(f) }
        fun put(dir: File, bytes: ByteArray) = File(dir, ModelPins.FILE).apply { writeBytes(bytes) }
    }

    @Test
    fun noFileIsMissingAndNamesWhereItLooked() {
        val r = Rig()
        val m = assertIs<ModelLocator.Result.Missing>(r.locator.find())
        assertEquals(listOf(File(r.first, ModelPins.FILE), File(r.second, ModelPins.FILE)), m.looked)
    }

    @Test
    fun aFileOfAnUnpinnedSizeIsRejectedWithoutHashing() {
        val r = Rig()
        r.put(r.first, "short".toByteArray())
        val x = assertIs<ModelLocator.Result.Rejected>(r.locator.find())
        assertTrue("size" in x.why, x.why)
        assertEquals(0, r.hashes)
    }

    @Test
    fun aPinnedSizeWithTheWrongHashIsRejected() {
        val r = Rig()
        r.put(r.first, other)
        val x = assertIs<ModelLocator.Result.Rejected>(r.locator.find())
        assertTrue("SHA-256" in x.why, x.why)
    }

    @Test
    fun theRightFileIsFoundAndHashedOnlyOnce() {
        val r = Rig()
        val f = r.put(r.first, good)
        assertEquals(ModelLocator.Result.Found(f, pin), r.locator.find())
        assertEquals(ModelLocator.Result.Found(f, pin), r.locator.find())
        assertEquals(1, r.hashes, "the check is remembered for this file, size and time")
    }

    @Test
    fun aChangedFileIsHashedAgain() {
        val r = Rig()
        val f = r.put(r.first, good)
        r.locator.find()
        f.writeBytes(other)
        f.setLastModified(f.lastModified() + 10_000)
        assertIs<ModelLocator.Result.Rejected>(r.locator.find())
        assertEquals(2, r.hashes)
    }

    @Test
    fun theSecondPlaceIsUsedWhenTheFirstHasNoGoodFile() {
        val r = Rig()
        r.put(r.first, other)
        val f = r.put(r.second, good)
        assertEquals(ModelLocator.Result.Found(f, pin), r.locator.find())
    }

    @Test
    fun anImportedCopyIsCheckedBeforeItIsKept() {
        val r = Rig()
        var copied = 0L
        val ok = r.locator.import(ByteArrayInputStream(good)) { copied = it }
        assertEquals(ModelLocator.Result.Found(File(r.first, ModelPins.FILE), pin), ok)
        assertEquals(good.size.toLong(), copied)
        assertEquals(ok, r.locator.find())
        assertEquals(0, r.hashes, "hashed while copying, and that check is remembered")

        val r2 = Rig()
        val bad = r2.locator.import(ByteArrayInputStream(other)) {}
        assertIs<ModelLocator.Result.Rejected>(bad)
        assertFalse(File(r2.first, ModelPins.FILE).exists(), "a bad copy is not kept")
        assertTrue(r2.first.listFiles()!!.isEmpty(), "and no part file is left")
    }

    @Test
    fun aFinishedDownloadIsAdoptedOnlyIfItMatchesAPin() {
        val r = Rig()
        val part = File(r.first, "x.download").apply { writeBytes(good) }
        assertEquals(ModelLocator.Result.Found(File(r.first, ModelPins.FILE), pin), r.locator.adopt(part))
        assertFalse(part.exists())
        val part2 = File(r.first, "y.download").apply { writeBytes("nope".toByteArray()) }
        assertIs<ModelLocator.Result.Rejected>(r.locator.adopt(part2))
        assertFalse(part2.exists(), "a wrong download is deleted")
    }

    @Test
    fun thePinsAreTheTwoResearchedRevisions() {
        assertEquals(listOf(2_583_085_056L, 2_481_831_936L), ModelPins.ALL.map { it.bytes })
        assertTrue(ModelPins.ALL.all { it.sha256.length == 64 && it.revision.length == 40 })
        assertEquals(
            "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/ee5aff3ceb300961612fa38b314dd4ff8dfabea0/gemma-4-E2B-it.litertlm",
            ModelPins.url(ModelPins.ALL[1]),
        )
    }
}
