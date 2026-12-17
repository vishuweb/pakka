package app.pakka.speech

import android.content.Context
import kotlinx.coroutines.suspendCancellableCoroutine
import org.vosk.Model
import org.vosk.android.StorageService
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The Vosk model packed in the APK (assets/vosk-hi, from scripts/fetch_models.py), unpacked once on first run. */
object ModelFiles {
    suspend fun vosk(context: Context): Model = suspendCancellableCoroutine { cont ->
        StorageService.unpack(
            context, "vosk-hi", "model",
            { model -> cont.resume(model) },
            { e -> cont.resumeWithException(e) },
        )
    }
}
