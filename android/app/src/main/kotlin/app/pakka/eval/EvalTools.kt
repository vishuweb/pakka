package app.pakka.eval

/** A18: the eval build's runners, as buttons in the debug overlay. Only the eval build has them ([app.pakka.testset.EvalBuild]). */
interface EvalTools {
    val actions: List<String>

    fun run(i: Int)

    fun status(): String
}
