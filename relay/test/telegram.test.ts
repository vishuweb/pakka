import { describe, expect, it } from 'vitest';
import { FallbackNotifier, NullNotifier, type Fetch } from '../src/notifier.ts';
import { NtfyNotifier } from '../src/ntfy.ts';
import { TelegramNotifier } from '../src/telegram.ts';
import { TG_HELP, tgAlert, tgResolved, tgWelcome } from '../src/messages.ts';
import type { Alert, Home } from '../src/types.ts';
import { homeWith } from './helpers.ts';

const update = (text: string, chat = 4242) => ({ update_id: 1, message: { message_id: 7, chat: { id: chat, type: 'private' }, text } });
const hook = (secretPath: string, header: string | null, body: object) => ({
  method: 'POST',
  headers: { 'Content-Type': 'application/json', ...(header === null ? {} : { 'X-Telegram-Bot-Api-Secret-Token': header }) },
  body: JSON.stringify(body),
});

/** A fake fetch that records each call and answers from [reply]. */
function fakeFetch(reply: (url: string, body: unknown) => { status?: number; json: unknown }) {
  const calls: { url: string; body: unknown; headers: Record<string, string> }[] = [];
  const f: Fetch = async (url, init) => {
    const body = typeof init?.body === 'string' ? (init.headers as Record<string, string>)?.['Content-Type'] === 'application/json' ? JSON.parse(init.body) : init.body : null;
    calls.push({ url: String(url), body, headers: (init?.headers ?? {}) as Record<string, string> });
    const r = reply(String(url), body);
    return new Response(JSON.stringify(r.json), { status: r.status ?? 200 });
  };
  return { f, calls };
}

const home = (over: Partial<Home> = {}): Home => ({
  id: 'h1', label: 'MAA', deviceHash: 'd', childHash: 'c', linkCode: null, linkExpires: null, tgChat: 4242,
  ntfyTopic: 'pakka-topic-1', allowed: ['AC_NOT_RESPONDING'], created: 0, ...over,
});
const alert: Alert = { id: 'a1', homeId: 'h1', type: 'AC_NOT_RESPONDING', key: 'key-0001', night: false, created: 0, msgRef: null };

describe('Telegram linking', () => {
  it('links a chat once; reuse and expiry are refused (review focus 4)', async () => {
    const { app, d, homeId } = await homeWith([]);
    const res = await app.request('/tg/s3cret', hook('s3cret', 's3cret', update('/start ABCDEFGH')));
    expect(res.status).toBe(200);
    const reply = await res.json() as { method: string; chat_id: number; text: string; parse_mode: string };
    expect(reply.method).toBe('sendMessage');
    expect(reply.chat_id).toBe(4242);
    expect(reply.parse_mode).toBe('HTML');
    expect(reply.text).toBe(tgWelcome('MAA'));
    expect((await d.store.homeById(homeId))?.tgChat).toBe(4242);

    const again = await app.request('/tg/s3cret', hook('s3cret', 's3cret', update('/start ABCDEFGH', 999)));
    expect(again.status).toBe(200);
    expect((await d.store.homeById(homeId))?.tgChat).toBe(4242);

    const late = await homeWith([]);
    late.d.clock.t += 24 * 3_600_000;
    await late.app.request('/tg/s3cret', hook('s3cret', 's3cret', update('/start ABCDEFGH', 555)));
    expect((await late.d.store.homeById(late.homeId))?.tgChat).toBeNull();
  });

  it('rejects a webhook without the secret header or with the wrong path', async () => {
    const { app, d, homeId } = await homeWith([]);
    expect((await app.request('/tg/s3cret', hook('s3cret', null, update('/start ABCDEFGH')))).status).toBe(403);
    expect((await app.request('/tg/s3cret', hook('s3cret', 'wrong', update('/start ABCDEFGH')))).status).toBe(403);
    expect((await app.request('/tg/wrong', hook('wrong', 's3cret', update('/start ABCDEFGH')))).status).toBe(403);
    expect((await d.store.homeById(homeId))?.tgChat).toBeNull();
  });

  it('answers other messages without linking anything', async () => {
    const { app, d, homeId } = await homeWith([]);
    const res = await app.request('/tg/s3cret', hook('s3cret', 's3cret', update('hello')));
    expect(res.status).toBe(200);
    expect(await res.json()).toMatchObject({ method: 'sendMessage', chat_id: 4242, text: TG_HELP, parse_mode: 'HTML' });
    expect((await d.store.homeById(homeId))?.tgChat).toBeNull();
  });
});

describe('push', () => {
  it('Telegram sends the fixed message and keeps the message reference', async () => {
    const { f, calls } = fakeFetch(() => ({ json: { ok: true, result: { message_id: 77 } } }));
    const ref = await new TelegramNotifier('T0KEN', f).send(home(), alert);
    expect(ref).toBe('tg:4242:77');
    expect(calls[0]?.url).toBe('https://api.telegram.org/botT0KEN/sendMessage');
    expect(calls[0]?.body).toMatchObject({ chat_id: 4242, text: tgAlert('MAA', 'AC_NOT_RESPONDING', false), parse_mode: 'HTML' });
  });

  it('edits instead of deleting when delete fails', async () => {
    const { f, calls } = fakeFetch((url) => url.endsWith('/deleteMessage') ? { status: 400, json: { ok: false } } : { json: { ok: true, result: true } });
    await new TelegramNotifier('T0KEN', f).remove(home(), { ...alert, msgRef: 'tg:4242:77' });
    expect(calls.map((c) => c.url.split('/').pop())).toEqual(['deleteMessage', 'editMessageText']);
    expect(calls[1]?.body).toMatchObject({ chat_id: 4242, message_id: 77, text: tgResolved('MAA', 'AC_NOT_RESPONDING'), parse_mode: 'HTML' });
  });

  it('falls back to ntfy when no chat is linked', async () => {
    const tg = fakeFetch(() => ({ json: { ok: true, result: { message_id: 1 } } }));
    const nt = fakeFetch(() => ({ json: { id: 'n42' } }));
    const n = new FallbackNotifier(new TelegramNotifier('T0KEN', tg.f), new NtfyNotifier(nt.f));
    expect(await n.send(home({ tgChat: null }), alert)).toBe('ntfy:n42');
    expect(tg.calls).toHaveLength(0);
    expect(nt.calls[0]?.url).toBe('https://ntfy.sh/pakka-topic-1');
    expect(nt.calls[0]?.body).toContain('AC jawab nahi de raha');
    expect(nt.calls[0]?.headers['Title']).toBe('Pakka');
  });

  it('uses Telegram, not ntfy, when a chat is linked and Telegram takes it', async () => {
    const tg = fakeFetch(() => ({ json: { ok: true, result: { message_id: 77 } } }));
    const nt = fakeFetch(() => ({ json: { id: 'n1' } }));
    expect(await new FallbackNotifier(new TelegramNotifier('T0KEN', tg.f), new NtfyNotifier(nt.f)).send(home(), alert)).toBe('tg:4242:77');
    expect(nt.calls).toHaveLength(0);
  });

  it('falls back to ntfy when Telegram fails, and throws when both fail', async () => {
    const tg = fakeFetch(() => ({ status: 502, json: { ok: false } }));
    const nt = fakeFetch(() => ({ json: { id: 'n43' } }));
    expect(await new FallbackNotifier(new TelegramNotifier('T0KEN', tg.f), new NtfyNotifier(nt.f)).send(home(), alert)).toBe('ntfy:n43');
    const down = fakeFetch(() => ({ status: 500, json: {} }));
    await expect(new FallbackNotifier(new TelegramNotifier('T0KEN', tg.f), new NtfyNotifier(down.f)).send(home(), alert)).rejects.toThrow();
  });

  it('removes through whichever service sent it', async () => {
    const tg = fakeFetch(() => ({ json: { ok: true, result: true } }));
    const nt = fakeFetch(() => ({ json: {} }));
    const n = new FallbackNotifier(new TelegramNotifier('T0KEN', tg.f), new NtfyNotifier(nt.f));
    await n.remove(home(), { ...alert, msgRef: 'ntfy:n42' });
    expect(tg.calls).toHaveLength(0);
    await n.remove(home(), { ...alert, msgRef: 'tg:4242:77' });
    expect(tg.calls.map((c) => c.url.split('/').pop())).toEqual(['deleteMessage']);
  });

  it('the null notifier (hall mode with no internet) sends nothing and succeeds', async () => {
    expect(await new NullNotifier().send(home(), alert)).toBeNull();
  });
});
