package app.pakka.testset

import app.pakka.audio.AudioClip
import app.pakka.camera.CropCalibration
import app.pakka.camera.DisplayShot
import app.pakka.camera.GreyPatch
import app.pakka.camera.ShotFrame
import app.pakka.core.audio.BeepEvent
import app.pakka.core.model.DisplayRead
import app.pakka.core.vision.digits.Pt
import com.google.gson.JsonParser
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A18 Step 3: the eval build's test-set writer, on a temporary folder. */
class TestSetWriterTest {
    private val dir: File = Files.createTempDirectory("testset").toFile()
    private var agreed: Long? = null
    private val consent = object : ConsentFlag {
        override fun agreedAtMs() = agreed
        override fun set(ms: Long?) { agreed = ms }
    }
    private val writer = TestSetWriter(dir, consent, clock = { 1_797_582_600_000L })

    @AfterTest
    fun clean() {
        dir.deleteRecursively()
    }

    private val cal = CropCalibration(
        4000, 3000, 90, listOf(Pt(110f, 210f), Pt(190f, 212f), Pt(188f, 250f), Pt(112f, 248f)),
        41.5f, 88f, 2f, 20_000_000L, 200, 0.5f, listOf(0f, 0f, 9.81f), 25, 0L,
    )

    private fun patch(w: Int, h: Int, seed: Int) = GreyPatch(100, 200, w, h, ByteArray(w * h) { ((it * 7 + seed) and 0xFF).toByte() })

    private fun index() = File(dir, "index.jsonl").readLines().map { JsonParser.parseString(it).asJsonObject }

    @Test
    fun nothingIsSavedWithoutTheOwnersOk() = runTest {
        assertFalse(writer.on())
        val shot = DisplayShot(500, DisplayRead.Invalid, listOf(ShotFrame(600, DisplayRead.Invalid, patch(4, 3, 1))), cal)
        assertEquals(0, writer.save(shot))
        writer.save(AudioClip(0, 16_000, ShortArray(10), 0, 500, emptyList()))
        assertTrue(dir.listFiles().isNullOrEmpty(), "no files")
        writer.switchOn()
        assertTrue(writer.on())
        assertEquals(1_797_582_600_000L, agreed, "the owner's OK is kept with its time")
        writer.switchOff()
        assertFalse(writer.on())
        assertEquals(null, agreed)
    }

    @Test
    fun aDisplayReadIsSavedAsGreyImagesWithOneIndexLineEach() = runTest {
        writer.switchOn()
        val a = patch(100, 60, 1)
        val b = patch(100, 60, 2)
        val shot = DisplayShot(
            notBeforeNs = 5_000_000_000L,
            decision = DisplayRead.Value(26, 0.8f),
            frames = listOf(ShotFrame(5_100_000_000L, DisplayRead.Value(26, 0.62f), a), ShotFrame(5_200_000_000L, DisplayRead.Dark, b)),
            cal = cal,
        )
        assertEquals(2, writer.save(shot))
        val lines = index()
        assertEquals(2, lines.size)
        val first = lines[0]
        assertEquals("display", first["kind"].asString)
        assertEquals("26 (0.62)", first["frame_read"].asString)
        assertEquals("26 (0.80)", first["decision"].asString)
        assertEquals("dark", lines[1]["frame_read"].asString)
        assertTrue(first["truth"].isJsonNull, "the true value is for a person to fill in")
        assertEquals(5_100_000_000L, first["frame_ts_ns"].asLong)
        assertEquals(5_000_000_000L, first["not_before_ns"].asLong)
        assertEquals(10f, first["quad"].asJsonArray[0].asJsonArray[0].asFloat, "corners relative to the image")
        assertEquals(10f, first["quad"].asJsonArray[0].asJsonArray[1].asFloat)
        assertEquals(41.5f, first["off_ref"].asFloat)
        assertEquals(88f, first["contrast"].asFloat)
        assertEquals(200, first["iso"].asInt)
        assertEquals(2f, first["zoom"].asFloat)
        val img = File(dir, first["file"].asString).readBytes()
        val header = "P5\n100 60\n255\n".toByteArray(Charsets.US_ASCII)
        assertContentEquals(header, img.copyOfRange(0, header.size))
        assertContentEquals(a.pixels, img.copyOfRange(header.size, img.size))
        assertTrue(File(dir, lines[1]["file"].asString).isFile)
        assertTrue(first["file"].asString != lines[1]["file"].asString)
    }

    @Test
    fun aVerifyWindowsSoundIsSavedAsWavWithItsBeeps() = runTest {
        writer.switchOn()
        val pcm = ShortArray(1_600) { (it * 3).toShort() }
        val clip = AudioClip(
            startNs = 1_000_000_000L, sampleRate = 16_000, pcm = pcm, afterNs = 1_650_000_000L, windowMs = 1_200,
            beeps = listOf(BeepEvent(onsetNs = 1_950_000_000L, durationMs = 120, freqHz = 2_700, count = 1)),
        )
        writer.save(clip)
        val line = index().single()
        assertEquals("audio", line["kind"].asString)
        assertEquals(650L, line["after_ms"].asLong, "the send's end, from the start of the sound")
        assertEquals(1_200L, line["window_ms"].asLong)
        assertEquals(950L, line["beeps_ms"].asJsonArray[0].asLong, "beep onsets from the start of the sound")
        val wav = File(dir, line["file"].asString).readBytes()
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        val le = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(16_000, le.getInt(24))
        assertEquals(pcm.size * 2, le.getInt(40))
        assertEquals(pcm[100], le.getShort(44 + 200))
    }

    @Test
    fun theStatusSaysWhereAndHowMuch() = runTest {
        assertTrue("off" in writer.status())
        writer.switchOn()
        writer.save(DisplayShot(0, DisplayRead.Invalid, listOf(ShotFrame(1, DisplayRead.Invalid, patch(4, 3, 1))), cal))
        writer.save(AudioClip(0, 16_000, ShortArray(10), 0, 500, emptyList()))
        val s = writer.status()
        assertTrue("1 crop" in s && "1 sound" in s && dir.path in s, s)
    }
}
