package app.pakka.core.audio.dsp

import app.pakka.core.audio.BeepEvent
import app.pakka.core.audio.BeepKind

/** Names a beep by the learned templates; null when none matches (for example LG's five beeps, "not supported"). */
class BeepClassifier(val templates: Map<BeepKind, BeepTemplate>) {
    fun classify(e: BeepEvent): BeepKind? =
        templates.entries.filter { it.value.matches(e) }.minByOrNull { it.value.distance(e) }?.key
}
