import { createApp } from './app.ts';
import { d1Sql, type D1Database } from './d1.ts';
import { FallbackNotifier, NullNotifier } from './notifier.ts';
import { NtfyNotifier } from './ntfy.ts';
import { SqlStore } from './store-sql.ts';
import { TelegramNotifier } from './telegram.ts';
import type { Notifier } from './types.ts';

export interface Env {
  DB: D1Database;
  /** Bot token from BotFather (a Worker secret). Unset turns Telegram off. */
  TG_TOKEN?: string;
  /** Webhook secret (a Worker secret): the path and the X-Telegram-Bot-Api-Secret-Token header. */
  TG_SECRET?: string;
  /** ntfy server for the fallback, e.g. "https://ntfy.sh". Empty turns it off. */
  NTFY?: string;
}

/** Telegram when the home has a chat; ntfy when it has none or Telegram fails. With only one of them, its failure fails the POST, so the dock retries. */
export function notifierFor(env: Env): Notifier {
  const tg = env.TG_TOKEN ? new TelegramNotifier(env.TG_TOKEN) : null;
  const ntfy = env.NTFY ? new NtfyNotifier(undefined, env.NTFY) : null;
  if (tg && ntfy) return new FallbackNotifier(tg, ntfy);
  return tg ?? ntfy ?? new NullNotifier();
}

export default {
  fetch(request: Request, env: Env): Response | Promise<Response> {
    const app = createApp({
      store: new SqlStore(d1Sql(env.DB)),
      notifier: notifierFor(env),
      now: Date.now,
      randomBytes: (n) => crypto.getRandomValues(new Uint8Array(n)),
      tgSecret: env.TG_SECRET ?? '',
      ntfyBase: env.NTFY || null,
    });
    return app.fetch(request);
  },
};
