package app.pakka.llm

import android.app.DownloadManager
import android.content.Context
import androidx.core.content.edit
import androidx.core.net.toUri
import java.io.File
import java.util.Locale

/**
 * A12 Step 2b (NFR-11): the model from its pinned Hugging Face revision through the system `DownloadManager`, on
 * Wi-Fi only (not metered, not roaming); it resumes by itself. When it finishes, [poll] hands the file to the
 * [ModelLocator], which keeps it only if its size and SHA-256 match the pin. Nothing else is downloaded.
 */
class ModelDownloader(private val context: Context, private val locator: ModelLocator) {
    private val dm = context.getSystemService(DownloadManager::class.java)
    private val prefs = context.getSharedPreferences("pakka_model", Context.MODE_PRIVATE)

    sealed interface State {
        data object None : State
        data class Running(val text: String) : State
        data class Done(val result: ModelLocator.Result) : State
        data class Failed(val text: String) : State
    }

    fun start(pin: ModelPin): String {
        val dm = dm ?: return "no download service on this phone"
        cancel()
        val dir = locator.dirs.first().apply { mkdirs() }
        File(dir, PART).delete()
        val req = DownloadManager.Request(ModelPins.url(pin).toUri())
            .setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI)
            .setAllowedOverMetered(false)
            .setAllowedOverRoaming(false)
            .setTitle("Pakka voice model")
            .setDescription("Gemma 4 E2B, revision ${pin.revision.take(7)}, Wi-Fi only")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationUri(File(dir, PART).toUri())
        val id = dm.enqueue(req)
        prefs.edit { putLong(KEY, id) }
        return "downloading revision ${pin.revision.take(7)} on Wi-Fi"
    }

    fun cancel() {
        val id = prefs.getLong(KEY, -1L)
        if (id >= 0) dm?.remove(id)
        prefs.edit { remove(KEY) }
    }

    /** The download's state; a finished file is checked here (this hashes 2.5 GB: call it off the main thread). */
    fun poll(): State {
        val dm = dm ?: return State.None
        val id = prefs.getLong(KEY, -1L)
        if (id < 0) return State.None
        dm.query(DownloadManager.Query().setFilterById(id))?.use { c ->
            if (!c.moveToFirst()) {
                prefs.edit { remove(KEY) }
                return State.Failed("the download was removed")
            }
            val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val got = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            val reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            return when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    prefs.edit { remove(KEY) }
                    State.Done(locator.adopt(File(locator.dirs.first(), PART)))
                }
                DownloadManager.STATUS_FAILED -> {
                    prefs.edit { remove(KEY) }
                    dm.remove(id)
                    State.Failed("download failed (reason $reason)")
                }
                DownloadManager.STATUS_PAUSED -> State.Running("paused (${mb(got)} of ${mb(total)}; waiting for Wi-Fi, reason $reason)")
                else -> State.Running("${mb(got)} of ${mb(total)}")
            }
        }
        return State.None
    }

    private fun mb(b: Long) = if (b < 0) "?" else String.format(Locale.ROOT, "%.0f MB", b / 1e6)

    private companion object {
        const val KEY = "download_id"
        const val PART = ModelPins.FILE + ".download"
    }
}
