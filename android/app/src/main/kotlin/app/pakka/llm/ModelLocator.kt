package app.pakka.llm

import android.content.Context
import androidx.core.content.edit
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** One pinned model file (D-16): the Hugging Face revision, its size and SHA-256 (research 01 §3). */
data class ModelPin(val revision: String, val bytes: Long, val sha256: String)

object ModelPins {
    const val FILE = "gemma-4-E2B-it.litertlm"

    val ALL = listOf(
        ModelPin("7fa1d78473894f7e736a21d920c3aa80f950c0db", 2_583_085_056L, "ab7838cdfc8f77e54d8ca45eadceb20452d9f01e4bfade03e5dce27911b27e42"),
        ModelPin("ee5aff3ceb300961612fa38b314dd4ff8dfabea0", 2_481_831_936L, "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415"),
    )

    fun url(p: ModelPin) = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/${p.revision}/$FILE"
}

/** Remembers a file's SHA-256 by path, size and time, so a 2.5 GB file is hashed once, not at every start. */
interface CheckedStore {
    fun get(key: String): String?
    fun put(key: String, sha256: String)
}

class PrefsCheckedStore(context: Context) : CheckedStore {
    private val prefs = context.getSharedPreferences("pakka_model", Context.MODE_PRIVATE)
    override fun get(key: String) = prefs.getString("sha:$key", null)
    override fun put(key: String, sha256: String) = prefs.edit { putString("sha:$key", sha256) }
}

/**
 * A12 Step 2: the model file, looked for in [dirs] in order (the app's own `files/models/`, then `/data/local/tmp/llm/`
 * for `adb push`), kept only if its size and SHA-256 match a pinned revision. [import] copies a file the child picked
 * (hashing while copying) and [adopt] takes a finished download; both keep the file only if it matches a pin.
 */
class ModelLocator(
    val dirs: List<File>,
    private val pins: List<ModelPin> = ModelPins.ALL,
    private val checked: CheckedStore,
    private val hash: (File) -> String = ::sha256Of,
) {
    sealed interface Result {
        data class Found(val file: File, val pin: ModelPin) : Result
        data class Missing(val looked: List<File>) : Result
        data class Rejected(val file: File, val why: String) : Result
    }

    fun find(): Result {
        val looked = dirs.map { File(it, ModelPins.FILE) }
        var rejected: Result.Rejected? = null
        for (f in looked) {
            if (!f.isFile) continue
            when (val r = check(f)) {
                is Result.Found -> return r
                is Result.Rejected -> if (rejected == null) rejected = r
                is Result.Missing -> Unit
            }
        }
        return rejected ?: Result.Missing(looked)
    }

    /** A finished download: kept as the model if it matches a pin, otherwise deleted. */
    fun adopt(part: File): Result {
        val r = check(part)
        if (r !is Result.Found) {
            part.delete()
            return r
        }
        return keep(part, r.pin)
    }

    /** Copies [input] into the first folder while hashing it; kept only if it matches a pin. */
    fun import(input: InputStream, progress: (Long) -> Unit): Result {
        val dir = dirs.first().apply { mkdirs() }
        val part = File(dir, ModelPins.FILE + ".part")
        val md = MessageDigest.getInstance("SHA-256")
        var n = 0L
        try {
            input.use { inp ->
                part.outputStream().use { out ->
                    val buf = ByteArray(1 shl 20)
                    while (true) {
                        val k = inp.read(buf)
                        if (k < 0) break
                        md.update(buf, 0, k)
                        out.write(buf, 0, k)
                        n += k
                        progress(n)
                    }
                }
            }
        } catch (e: IOException) {
            part.delete()
            return Result.Rejected(part, "copy failed (${e.javaClass.simpleName})")
        }
        val sha = hex(md.digest())
        val pin = pins.firstOrNull { it.bytes == n }
        if (pin == null || !sha.equals(pin.sha256, ignoreCase = true)) {
            part.delete()
            return Result.Rejected(part, if (pin == null) "size $n bytes is not a pinned revision" else "SHA-256 doesn't match revision ${pin.revision.take(7)}")
        }
        return keep(part, pin)
    }

    private fun keep(part: File, pin: ModelPin): Result {
        val dest = File(dirs.first().apply { mkdirs() }, ModelPins.FILE)
        if (part != dest) {
            dest.delete()
            if (!part.renameTo(dest)) {
                part.copyTo(dest, overwrite = true)
                part.delete()
            }
        }
        checked.put(key(dest), pin.sha256)
        return Result.Found(dest, pin)
    }

    private fun check(f: File): Result {
        val size = f.length()
        val pin = pins.firstOrNull { it.bytes == size } ?: return Result.Rejected(f, "size $size bytes is not a pinned revision")
        val k = key(f)
        val sha = checked.get(k) ?: hash(f).also { checked.put(k, it) }
        return if (sha.equals(pin.sha256, ignoreCase = true)) Result.Found(f, pin)
        else Result.Rejected(f, "SHA-256 doesn't match revision ${pin.revision.take(7)}")
    }

    private fun key(f: File) = "${f.absolutePath}|${f.length()}|${f.lastModified()}"

    companion object {
        fun sha256Of(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { inp ->
                val buf = ByteArray(1 shl 20)
                while (true) {
                    val k = inp.read(buf)
                    if (k < 0) break
                    md.update(buf, 0, k)
                }
            }
            return hex(md.digest())
        }

        private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    }
}
