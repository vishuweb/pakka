package app.pakka.testset

import android.content.Context

/** This build keeps no test set: only the eval build does (A18 Step 3). */
object TestSetBuild {
    @Suppress("UNUSED_PARAMETER")
    fun create(context: Context): TestSet? = null
}
