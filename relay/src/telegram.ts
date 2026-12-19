import { tgAlert, tgResolved } from './messages.ts';
import { PUSH_TIMEOUT_MS, type Fetch } from './notifier.ts';
import type { Alert, Home, Notifier } from './types.ts';

interface TgReply { ok: true; result: unknown }

/** Sends the fixed message to the linked chat (Telegram HTML); when the alert is closed deletes it, or, if Telegram won't (after 48 h), edits it to the struck-through headline and "Yeh khabar band ho gayi.". */
export class TelegramNotifier implements Notifier {
  private readonly api: string;
  private readonly fetch: Fetch;

  constructor(token: string, fetchFn: Fetch = (u, i) => fetch(u, i)) {
    this.api = `https://api.telegram.org/bot${token}`;
    this.fetch = fetchFn;
  }

  async send(home: Home, a: Alert): Promise<string | null> {
    if (home.tgChat === null) return null;
    const r = await this.call('sendMessage', {
      chat_id: home.tgChat,
      text: tgAlert(home.label, a.type, a.night),
      parse_mode: 'HTML',
      link_preview_options: { is_disabled: true },
    });
    const id = (r?.result as { message_id?: unknown } | undefined)?.message_id;
    if (typeof id !== 'number') throw new Error('telegram did not take the message');
    return `tg:${home.tgChat}:${id}`;
  }

  async remove(home: Home, a: Alert): Promise<void> {
    const m = /^tg:(-?\d+):(\d+)$/.exec(a.msgRef ?? '');
    if (!m) return;
    const target = { chat_id: Number(m[1]), message_id: Number(m[2]) };
    if (await this.call('deleteMessage', target)) return;
    await this.call('editMessageText', { ...target, text: tgResolved(home.label, a.type), parse_mode: 'HTML' });
  }

  /** Null on any failure. Never logs: the URL holds the bot token. */
  private async call(method: string, body: object): Promise<TgReply | null> {
    try {
      const res = await this.fetch(`${this.api}/${method}`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
        signal: AbortSignal.timeout(PUSH_TIMEOUT_MS),
      });
      const j = (await res.json().catch(() => null)) as { ok?: unknown; result?: unknown } | null;
      return res.ok && j?.ok === true ? { ok: true, result: j.result } : null;
    } catch {
      return null;
    }
  }
}
