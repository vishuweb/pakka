package app.pakka.pairing

import android.content.Context
import androidx.core.content.edit
import app.pakka.core.audio.BeepKind
import app.pakka.core.audio.dsp.BeepTemplate

/**
 * The AC family the phone sends to, and the beeps it learned (FR-PAIR-7). [forced] marks a family picked by hand in
 * the debug overlay (A13 Step 3b): it never counts as a pairing result, and every trace line says so. [copies]: how
 * many times each frame is sent, 2 after a 3–4/5 placement check (FR-PAIR-9).
 */
data class PairedAc(val id: String, val forced: Boolean, val templates: Map<BeepKind, BeepTemplate>, val copies: Int = 1) {
    /** One line: `id|0 or 1|copies|KIND:freq:ms:count;…`. */
    fun encode(): String =
        "$id|${if (forced) 1 else 0}|$copies|" + templates.entries.sortedBy { it.key }.joinToString(";") { (k, t) -> "${k.name}:${t.freqHz}:${t.durationMs}:${t.count}" }

    companion object {
        /** Null for anything that isn't a whole record, so a damaged one reads as "not paired". */
        fun decode(s: String): PairedAc? {
            val parts = s.split('|')
            if (parts.size != 4 || parts[0].isEmpty()) return null
            val forced = when (parts[1]) {
                "0" -> false
                "1" -> true
                else -> return null
            }
            val copies = parts[2].toIntOrNull()?.takeIf { it in 1..2 } ?: return null
            val templates = HashMap<BeepKind, BeepTemplate>()
            if (parts[3].isNotEmpty()) for (t in parts[3].split(';')) {
                val f = t.split(':')
                if (f.size != 4) return null
                val kind = BeepKind.entries.firstOrNull { it.name == f[0] } ?: return null
                val n = f.drop(1).map { it.toIntOrNull() ?: return null }
                templates[kind] = BeepTemplate(n[0], n[1], n[2])
            }
            return PairedAc(parts[0], forced, templates, copies)
        }
    }
}

interface PairedAcStore {
    fun load(): PairedAc?
    fun save(p: PairedAc)
    fun clear()
}

class PrefsPairedAcStore(context: Context) : PairedAcStore {
    private val prefs = context.getSharedPreferences("pakka", Context.MODE_PRIVATE)

    override fun load(): PairedAc? = prefs.getString(KEY, null)?.let { PairedAc.decode(it) }

    override fun save(p: PairedAc) = prefs.edit { putString(KEY, p.encode()) }

    override fun clear() = prefs.edit { remove(KEY) }

    private companion object {
        const val KEY = "paired_ac"
    }
}
