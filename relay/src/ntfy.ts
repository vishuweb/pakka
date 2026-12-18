import { messageFor } from './messages.ts';
import { PUSH_TIMEOUT_MS, type Fetch } from './notifier.ts';
import type { Alert, Home, Notifier } from './types.ts';

export const NTFY_BASE = 'https://ntfy.sh';

/**
 * The fallback for families without Telegram: the same fixed message to the home's random ntfy topic. ntfy can't
 * take a message back, so [remove] does nothing; the server drops it from its cache within 12 h.
 */
export class NtfyNotifier implements Notifier {
  private readonly fetch: Fetch;
  private readonly base: string;

  constructor(fetchFn: Fetch = (u, i) => fetch(u, i), base: string = NTFY_BASE) {
    this.fetch = fetchFn;
    this.base = base.replace(/\/+$/, '');
  }

  async send(home: Home, a: Alert): Promise<string | null> {
    const res = await this.fetch(`${this.base}/${home.ntfyTopic}`, {
      method: 'POST',
      headers: { 'Content-Type': 'text/plain; charset=utf-8', Title: 'Pakka', Priority: 'high' },
      body: messageFor(home.label, a.type, a.night),
      signal: AbortSignal.timeout(PUSH_TIMEOUT_MS),
    });
    if (!res.ok) throw new Error(`ntfy refused (${res.status})`);
    const j = (await res.json().catch(() => null)) as { id?: unknown } | null;
    return `ntfy:${typeof j?.id === 'string' ? j.id : ''}`;
  }

  async remove(_home: Home, _a: Alert): Promise<void> {}
}
