package app.pakka.testset

import android.content.Context
import app.pakka.AppContainer
import app.pakka.eval.EvalTools
import app.pakka.eval.PhoneEvalTools
import java.io.File

/** The eval build: the test set and the runners write to the app's own folder (`Android/data/app.pakka.eval/files/`, adb pull). */
object EvalBuild {
    fun testSet(context: Context): TestSet? {
        val dir = context.getExternalFilesDir("testset") ?: File(context.filesDir, "testset")
        return TestSetWriter(dir, PrefsConsentFlag(context), System::currentTimeMillis)
    }

    fun tools(c: AppContainer): EvalTools? = PhoneEvalTools(c)
}
