package app.pakka.testset

import android.content.Context
import app.pakka.AppContainer
import app.pakka.eval.EvalTools

/** This build has no test set and no eval runners: only the eval build does (A18). */
object EvalBuild {
    @Suppress("UNUSED_PARAMETER")
    fun testSet(context: Context): TestSet? = null

    @Suppress("UNUSED_PARAMETER")
    fun tools(c: AppContainer): EvalTools? = null
}
