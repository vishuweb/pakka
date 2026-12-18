package app.pakka.core.trace

import app.pakka.core.audio.BeepKind
import app.pakka.core.verify.OutcomeLevel

/**
 * One tap, start to finish (FR-TRACE-1; research 01 §2.8 field names, plus the transmit, beep and display timings
 * the demo callouts need). Times in ms are after the tap. No audio, frames or transcripts: [readback] is the phrase
 * IDs read back, [rawCalls] the model's tool calls.
 */
data class TapTrace(
    val tapTs: Long, val path: String, val backend: String?, val initMs: Long?, val audioMs: Long?,
    val prefillTokens: Int?, val ttftMs: Long?, val decodeTokens: Int?, val llmMs: Long?, val rawCalls: String?,
    val valid: Boolean, val readback: String, val confirm: Boolean?, val irMs: Long?, val verify: OutcomeLevel?, val totalMs: Long,
    val txStartMs: List<Long> = emptyList(), val txEndMs: List<Long> = emptyList(),   // per frame
    val beepDelayMs: List<Int> = emptyList(), val beepKind: BeepKind? = null,         // onset minus transmit end, per beep heard
    val display: String? = null, val displayMargin: Float? = null,                    // "26", "dark" or "invalid"
    val retries: Int = 0, val thermalHeadroom: Float? = null, val simulated: Boolean = false, val forcedFamily: Boolean = false,
    val pairing: String? = null,   // a pairing's result: "paired LG p=0.996 probes=3 placement=5/5 copies=1", "unsupported probes=15"
    val rateLimited: Boolean = false,   // the send limit (FR-SAFE-3) refused at least one frame of this tap
)
