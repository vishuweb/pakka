package app.pakka.core.trace

/** One JSON object per line, fields in a fixed order; unknown values are null; a non-finite number is null. */
object TraceJson {
    fun encode(t: TapTrace): String {
        val w = Obj()
        w.num("tap_ts", t.tapTs); w.str("path", t.path); w.str("backend", t.backend)
        w.num("init_ms", t.initMs); w.num("audio_ms", t.audioMs); w.num("prefill_tokens", t.prefillTokens)
        w.num("ttft_ms", t.ttftMs); w.num("decode_tokens", t.decodeTokens); w.num("llm_ms", t.llmMs)
        w.str("raw_calls", t.rawCalls); w.bool("valid", t.valid); w.str("readback", t.readback)
        w.bool("confirm", t.confirm); w.num("ir_ms", t.irMs); w.str("verify", t.verify?.name); w.num("total_ms", t.totalMs)
        w.nums("tx_start_ms", t.txStartMs); w.nums("tx_end_ms", t.txEndMs); w.nums("beep_delay_ms", t.beepDelayMs)
        w.str("beep_kind", t.beepKind?.name); w.str("display", t.display); w.num("display_margin", t.displayMargin)
        w.num("retries", t.retries); w.num("thermal", t.thermalHeadroom)
        w.bool("simulated", t.simulated); w.bool("forced_family", t.forcedFamily)
        w.str("pairing", t.pairing); w.bool("rate_limited", t.rateLimited)
        return w.done()
    }

    private class Obj {
        private val b = StringBuilder("{")

        private fun key(k: String) {
            if (b.length > 1) b.append(',')
            b.append('"').append(k).append("\":")
        }

        fun num(k: String, v: Number?) {
            key(k)
            when {
                v == null -> b.append("null")
                v is Float && !v.isFinite() -> b.append("null")
                v is Double && !v.isFinite() -> b.append("null")
                else -> b.append(v.toString())
            }
        }

        fun nums(k: String, v: List<Number>) {
            key(k)
            b.append('[')
            v.forEachIndexed { i, n -> if (i > 0) b.append(','); b.append(n.toString()) }
            b.append(']')
        }

        fun bool(k: String, v: Boolean?) {
            key(k)
            b.append(v?.toString() ?: "null")
        }

        fun str(k: String, v: String?) {
            key(k)
            if (v == null) { b.append("null"); return }
            b.append('"')
            for (c in v) {
                when {
                    c == '"' -> b.append("\\\"")
                    c == '\\' -> b.append("\\\\")
                    c == '\n' -> b.append("\\n")
                    c == '\r' -> b.append("\\r")
                    c == '\t' -> b.append("\\t")
                    c < ' ' || c == ' ' || c == ' ' -> b.append("\\u").append(String.format("%04x", c.code))
                    else -> b.append(c)
                }
            }
            b.append('"')
        }

        fun done(): String = b.append('}').toString()
    }
}
