package app.pakka.core.trace

/** Where trace lines go: a JSON-lines file in the app, a list in tests. */
fun interface TraceWriter {
    fun write(line: String)
}
