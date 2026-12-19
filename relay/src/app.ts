import { Hono, type Context } from 'hono';
import { bodyLimit } from 'hono/body-limit';
import { LINK_CODE_RE, TOKEN_RE, newId, newLinkCode, newToken, newTopic, safeEqual, sha256 } from './crypto.ts';
import { TG_HELP, TG_LINK_FAILED, tgWelcome } from './messages.ts';
import { coarseWhen, notFoundPage, renderPage } from './page.ts';
import { FAULT_TYPES, HOME_LABELS, type Alert, type Deps, type FaultType, type Home } from './types.ts';

const HOUR = 3_600_000;
export const LINK_TTL_MS = 24 * HOUR;
export const MAX_ALERTS_PER_HOUR = 10;
/** New homes per hour from everyone together. The release app carries the relay address, so this bounds what a stranger can fill. */
export const MAX_HOMES_PER_HOUR = 30;
const MAX_BODY = 4_096;
const KEY_RE = /^[A-Za-z0-9_-]{8,64}$/;

const PAGE_HEADERS = {
  'Cache-Control': 'no-store',
  'Referrer-Policy': 'no-referrer',
  'X-Robots-Tag': 'noindex',
  'X-Content-Type-Options': 'nosniff',
  'Content-Security-Policy':
    "default-src 'none'; style-src 'unsafe-inline'; script-src 'none'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'",
};

/**
 * The relay. The dock registers a home, sets which fault types the parent allowed, and posts alerts; the relay pushes
 * a fixed message to the child and serves a page of open faults. Bodies hold enums only and are never logged. The
 * relay never sends anything to the dock.
 */
export function createApp(d: Deps): Hono {
  const app = new Hono();
  const limit = bodyLimit({ maxSize: MAX_BODY, onError: (c) => c.json({ error: 'too large' }, 413) });
  app.use('/v1/*', limit);
  app.use('/tg/*', limit);
  app.use('/v1/*', async (c, next) => {
    await next();
    c.header('Cache-Control', 'no-store');
  });
  app.onError((_e, c) => c.json({ error: 'internal' }, 500));
  app.notFound((c) => c.json({ error: 'not found' }, 404));

  const deviceHome = async (c: Context) => {
    const t = bearer(c);
    return t ? d.store.homeByDeviceHash(await sha256(t)) : null;
  };
  const childHome = async (token: string | null | undefined) =>
    token && TOKEN_RE.test(token) ? d.store.homeByChildHash(await sha256(token)) : null;
  const unpush = async (home: Home, a: Alert) => {
    try {
      await d.notifier.remove(home, a);
    } catch {
      // Best effort: the row is already gone.
    }
  };
  const drop = async (home: Home, id: string) => {
    const a = await d.store.deleteAlert(home.id, id);
    if (a) await unpush(home, a);
  };

  app.get('/v1/health', (c) => c.json({ ok: true }));

  app.post('/v1/homes', async (c) => {
    const b = await readStrict(c, ['label']);
    if (!b || !isOneOf(HOME_LABELS, b.label)) return bad(c);
    if ((await d.store.homesSince(d.now() - HOUR)) >= MAX_HOMES_PER_HOUR) return c.json({ error: 'too many' }, 429);
    const deviceToken = newToken(d.randomBytes);
    const childToken = newToken(d.randomBytes);
    const now = d.now();
    const home: Home = {
      id: newId(d.randomBytes), label: b.label, deviceHash: await sha256(deviceToken), childHash: await sha256(childToken),
      linkCode: newLinkCode(d.randomBytes), linkExpires: now + LINK_TTL_MS, tgChat: null, ntfyTopic: newTopic(d.randomBytes),
      allowed: [], created: now,
    };
    await d.store.createHome(home);
    const childUrl = `${new URL(c.req.url).origin}/c/${childToken}`;
    return c.json({ homeId: home.id, deviceToken, linkCode: home.linkCode, childUrl }, 201);
  });

  app.put('/v1/homes/:id/consent', async (c) => {
    const home = await deviceHome(c);
    if (!home) return unauthorized(c);
    if (home.id !== c.req.param('id')) return notFound(c);
    const b = await readStrict(c, ['allowed']);
    const allowed = b && parseTypes(b.allowed);
    if (!allowed) return bad(c);
    await d.store.setAllowed(home.id, allowed);
    // A type the parent no longer allows leaves the child's view at once.
    for (const a of await d.store.openAlerts(home.id)) if (!allowed.includes(a.type)) await drop(home, a.id);
    return c.body(null, 204);
  });

  app.delete('/v1/homes/:id', async (c) => {
    const home = await deviceHome(c);
    if (!home) return unauthorized(c);
    if (home.id !== c.req.param('id')) return notFound(c);
    const open = await d.store.openAlerts(home.id);
    await d.store.deleteHome(home.id);
    for (const a of open) await unpush(home, a);
    return c.body(null, 204);
  });

  app.post('/v1/alerts', async (c) => {
    const home = await deviceHome(c);
    if (!home) return unauthorized(c);
    const b = await readStrict(c, ['type', 'key', 'night']);
    if (!b || !isOneOf(FAULT_TYPES, b.type) || typeof b.key !== 'string' || !KEY_RE.test(b.key) || typeof b.night !== 'boolean') {
      return bad(c);
    }
    if (!home.allowed.includes(b.type)) return c.json({ error: 'type not allowed' }, 403);
    // A retry of an alert already taken gets the same id, even over the hourly cap.
    const old = await d.store.alertByKey(home.id, b.key);
    if (old) return c.json({ id: old.id }, 202);
    const now = d.now();
    if ((await d.store.countSince(home.id, now - HOUR)) >= MAX_ALERTS_PER_HOUR) return c.json({ error: 'too many' }, 429);
    const { alert, created } = await d.store.insertAlert({
      id: newId(d.randomBytes), homeId: home.id, type: b.type, key: b.key, night: b.night, created: now, msgRef: null,
    });
    if (!created) return c.json({ id: alert.id }, 202);
    let ref: string | null;
    try {
      ref = await d.notifier.send(home, alert);
    } catch {
      // Keep nothing, so the dock's retry sends it again.
      await d.store.deleteAlert(home.id, alert.id);
      return c.json({ error: 'push failed' }, 502);
    }
    if (ref) await d.store.setMsgRef(alert.id, ref);
    return c.json({ id: alert.id }, 202);
  });

  app.post('/v1/alerts/:id/resolve', async (c) => {
    const home = await deviceHome(c);
    if (!home) return unauthorized(c);
    await drop(home, c.req.param('id'));
    return c.body(null, 204);
  });

  app.get('/v1/alerts', async (c) => {
    const home = await childHome(bearer(c));
    if (!home) return unauthorized(c);
    const now = d.now();
    const open = (await d.store.openAlerts(home.id)).map((a) => ({ type: a.type, label: home.label, when: coarseWhen(a.created, now, a.night) }));
    return c.json({ open });
  });

  app.get('/c/:token', async (c) => {
    const token = c.req.param('token');
    const home = await childHome(token);
    const lanMode = d.lanMode === true;
    if (!home) return c.html(notFoundPage(lanMode), 404, PAGE_HEADERS);
    const ntfyUrl = d.ntfyBase ? `${d.ntfyBase.replace(/\/+$/, '')}/${home.ntfyTopic}` : null;
    const page = renderPage({ label: home.label, open: await d.store.openAlerts(home.id), now: d.now(), token, lanMode, ntfyUrl });
    return c.html(page, 200, PAGE_HEADERS);
  });

  app.post('/c/:token/handled/:id', async (c) => {
    const token = c.req.param('token');
    const home = await childHome(token);
    if (!home) return c.html(notFoundPage(d.lanMode === true), 404, PAGE_HEADERS);
    await drop(home, c.req.param('id'));
    return c.body(null, 303, { ...PAGE_HEADERS, Location: `/c/${token}` });
  });

  app.post('/tg/:secret', async (c) => {
    const header = c.req.header('X-Telegram-Bot-Api-Secret-Token') ?? '';
    if (!d.tgSecret || !safeEqual(c.req.param('secret'), d.tgSecret) || !safeEqual(header, d.tgSecret)) {
      return c.json({ error: 'forbidden' }, 403);
    }
    let update: unknown;
    try {
      update = JSON.parse(await c.req.text());
    } catch {
      return c.body(null, 200);
    }
    const msg = (update as { message?: { chat?: { id?: unknown }; text?: unknown } } | null)?.message;
    const chat = msg?.chat?.id;
    if (typeof chat !== 'number' || typeof msg?.text !== 'string') return c.body(null, 200);
    // Answering in the webhook response saves a call to Telegram.
    const reply = (text: string) =>
      c.json({ method: 'sendMessage', chat_id: chat, text, parse_mode: 'HTML', link_preview_options: { is_disabled: true } });
    const m = /^\/start(?:@\w+)?(?:\s+(\S+))?$/.exec(msg.text.trim());
    if (!m?.[1]) return reply(TG_HELP);
    const home = LINK_CODE_RE.test(m[1]) ? await d.store.consumeLinkCode(m[1], d.now()) : null;
    if (!home) return reply(TG_LINK_FAILED);
    await d.store.setChat(home.id, chat);
    return reply(tgWelcome(home.label));
  });

  return app;
}

function bearer(c: Context): string | null {
  const m = /^Bearer ([A-Za-z0-9_-]{43})$/.exec(c.req.header('Authorization') ?? '');
  return m?.[1] ?? null;
}

/** A JSON object with exactly [keys]: a missing or extra field is a 400, so no free text can ride along. */
async function readStrict<K extends string>(c: Context, keys: readonly K[]): Promise<Record<K, unknown> | null> {
  const text = await c.req.text();
  let v: unknown;
  try {
    v = JSON.parse(text);
  } catch {
    return null;
  }
  if (typeof v !== 'object' || v === null || Array.isArray(v)) return null;
  const got = Object.keys(v);
  if (got.length !== keys.length || !got.every((k) => (keys as readonly string[]).includes(k))) return null;
  return v as Record<K, unknown>;
}

function isOneOf<T extends string>(list: readonly T[], v: unknown): v is T {
  return typeof v === 'string' && (list as readonly string[]).includes(v);
}

/** A list of distinct fault types, in the canonical order; null if anything else. */
function parseTypes(v: unknown): FaultType[] | null {
  if (!Array.isArray(v) || !v.every((t) => isOneOf(FAULT_TYPES, t)) || new Set(v).size !== v.length) return null;
  return FAULT_TYPES.filter((t) => v.includes(t));
}

const bad = (c: Context) => c.json({ error: 'bad request' }, 400);
const unauthorized = (c: Context) => c.json({ error: 'unauthorized' }, 401);
const notFound = (c: Context) => c.json({ error: 'not found' }, 404);
