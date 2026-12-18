import type { Alert, Home, Notifier } from './types.ts';

export type Fetch = (input: string, init?: RequestInit) => Promise<Response>;

export const PUSH_TIMEOUT_MS = 4_000;

/** Hall mode with no internet: alerts only show on the LAN status page. */
export class NullNotifier implements Notifier {
  async send(_home: Home, _a: Alert): Promise<string | null> { return null; }
  async remove(_home: Home, _a: Alert): Promise<void> {}
}

/** Telegram when the home has a linked chat and Telegram takes it; otherwise ntfy. */
export class FallbackNotifier implements Notifier {
  private readonly primary: Notifier;
  private readonly secondary: Notifier;

  constructor(primary: Notifier, secondary: Notifier) {
    this.primary = primary;
    this.secondary = secondary;
  }

  async send(home: Home, a: Alert): Promise<string | null> {
    if (home.tgChat !== null) {
      try {
        const ref = await this.primary.send(home, a);
        if (ref !== null) return ref;
      } catch {
        // Telegram is down or refused: fall through to ntfy.
      }
    }
    return this.secondary.send(home, a);
  }

  async remove(home: Home, a: Alert): Promise<void> {
    if (a.msgRef?.startsWith('tg:')) await this.primary.remove(home, a);
    else if (a.msgRef?.startsWith('ntfy:')) await this.secondary.remove(home, a);
  }
}
