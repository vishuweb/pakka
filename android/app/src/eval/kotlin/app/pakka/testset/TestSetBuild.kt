package app.pakka.testset

import android.content.Context
import java.io.File

/** The eval build: the test set goes to the app's own folder, `Android/data/app.pakka.eval/files/testset/` (adb pull). */
object TestSetBuild {
    fun create(context: Context): TestSet? {
        val dir = context.getExternalFilesDir("testset") ?: File(context.filesDir, "testset")
        return TestSetWriter(dir, PrefsConsentFlag(context), System::currentTimeMillis)
    }
}
