import { describe, expect, it } from 'vitest';
import { createApp } from '../src/app.ts';
import { d1Sql } from '../src/d1.ts';
import { nodeSql } from '../src/sqlite-node.ts';
import { MemStore } from '../src/store-mem.ts';
import { SqlStore } from '../src/store-sql.ts';
import type { Alert, Home, Store } from '../src/types.ts';
import worker from '../src/worker.ts';
import { auth, deps, json } from './helpers.ts';
import { fakeD1, memoryDb } from './sqlite.ts';

const stores: [string, () => Store][] = [
  ['MemStore', () => new MemStore()],
  ['SqlStore on SQLite', () => new SqlStore(nodeSql(memoryDb()))],
  ['SqlStore through the D1 adapter', () => new SqlStore(d1Sql(fakeD1(memoryDb())))],
];

const home = (id: string, over: Partial<Home> = {}): Home => ({
  id, label: 'NANI', deviceHash: 'dev-' + id, childHash: 'child-' + id, linkCode: 'CODE' + id.toUpperCase().padEnd(4, 'X').slice(0, 4),
  linkExpires: 5_000, tgChat: null, ntfyTopic: 'pakka-' + id, allowed: ['AC_NOT_RESPONDING', 'DOCK_UNPLUGGED'], created: 1_000, ...over,
});
const alert = (id: string, homeId: string, key: string, created: number, over: Partial<Alert> = {}): Alert =>
  ({ id, homeId, type: 'AC_NOT_RESPONDING', key, night: false, created, msgRef: null, ...over });

describe.each(stores)('%s', (_name, make) => {
  it('finds a home by id and by either hash, and nothing else', async () => {
    const s = make();
    await s.createHome(home('h1'));
    const h = await s.homeById('h1');
    expect(h).toEqual(home('h1'));
    expect(await s.homeByDeviceHash('dev-h1')).toEqual(h);
    expect(await s.homeByChildHash('child-h1')).toEqual(h);
    expect(await s.homeById('nope')).toBeNull();
    expect(await s.homeByDeviceHash('child-h1')).toBeNull();
    expect(await s.homeByChildHash('dev-h1')).toBeNull();
  });

  it('counts homes made at or after a time', async () => {
    const s = make();
    await s.createHome(home('h1', { created: 1_000 }));
    await s.createHome(home('h2', { created: 2_000 }));
    await s.createHome(home('h3', { created: 3_000 }));
    expect(await s.homesSince(2_000)).toBe(2);
    expect(await s.homesSince(3_001)).toBe(0);
    expect(await s.homesSince(0)).toBe(3);
  });

  it('a link code works once, before it expires', async () => {
    const s = make();
    await s.createHome(home('h1', { linkCode: 'AAAA2222', linkExpires: 5_000 }));
    await s.createHome(home('h2', { linkCode: 'BBBB3333', linkExpires: 5_000 }));
    expect((await s.consumeLinkCode('AAAA2222', 4_999))?.id).toBe('h1');
    expect(await s.consumeLinkCode('AAAA2222', 4_999)).toBeNull();
    expect(await s.consumeLinkCode('BBBB3333', 5_000)).toBeNull();
    expect((await s.homeById('h2'))?.linkCode).toBeNull();
    expect(await s.consumeLinkCode('ZZZZ9999', 0)).toBeNull();
  });

  it('keeps the chat (a group id is negative and large) and the allowed types', async () => {
    const s = make();
    await s.createHome(home('h1'));
    await s.setChat('h1', -1001234567890);
    await s.setAllowed('h1', ['TV_NOT_RESPONDING']);
    const h = await s.homeById('h1');
    expect(h?.tgChat).toBe(-1001234567890);
    expect(h?.allowed).toEqual(['TV_NOT_RESPONDING']);
  });

  it('alerts: idempotent on key per home, counted, listed oldest first, deleted per home', async () => {
    const s = make();
    await s.createHome(home('h1'));
    await s.createHome(home('h2'));
    expect((await s.insertAlert(alert('a2', 'h1', 'key-b', 200, { night: true }))).created).toBe(true);
    expect((await s.insertAlert(alert('a1', 'h1', 'key-a', 100))).created).toBe(true);
    const again = await s.insertAlert(alert('a9', 'h1', 'key-a', 300));
    expect(again).toEqual({ alert: alert('a1', 'h1', 'key-a', 100), created: false });
    expect((await s.insertAlert(alert('a3', 'h2', 'key-a', 150))).created).toBe(true);
    await s.setMsgRef('a1', 'tg:1:2');
    expect(await s.alertByKey('h1', 'key-a')).toEqual(alert('a1', 'h1', 'key-a', 100, { msgRef: 'tg:1:2' }));
    expect(await s.alertByKey('h1', 'key-z')).toBeNull();
    expect((await s.openAlerts('h1')).map((a) => [a.id, a.night])).toEqual([['a1', false], ['a2', true]]);
    expect(await s.countSince('h1', 100)).toBe(2);
    expect(await s.countSince('h1', 101)).toBe(1);
    expect(await s.deleteAlert('h2', 'a1')).toBeNull();
    expect((await s.deleteAlert('h1', 'a1'))?.id).toBe('a1');
    expect(await s.deleteAlert('h1', 'a1')).toBeNull();
    expect((await s.openAlerts('h1')).map((a) => a.id)).toEqual(['a2']);
  });

  it('deleting a home deletes its alerts and nothing of another home', async () => {
    const s = make();
    await s.createHome(home('h1'));
    await s.createHome(home('h2'));
    await s.insertAlert(alert('a1', 'h1', 'key-a', 100));
    await s.insertAlert(alert('a2', 'h2', 'key-a', 100));
    await s.deleteHome('h1');
    expect(await s.homeById('h1')).toBeNull();
    expect(await s.openAlerts('h1')).toEqual([]);
    expect(await s.alertByKey('h1', 'key-a')).toBeNull();
    expect((await s.openAlerts('h2')).map((a) => a.id)).toEqual(['a2']);
    expect(await s.homeById('h2')).not.toBeNull();
  });
});

describe('the API on SQLite', () => {
  it('register, consent, alert twice, page, resolve, delete', async () => {
    const d = { ...deps(), store: new SqlStore(nodeSql(memoryDb())) };
    const app = createApp(d);
    const reg = await (await app.request('/v1/homes', json({ label: 'DADA' }))).json() as Record<string, string>;
    const token = reg.deviceToken!;
    expect((await app.request(`/v1/homes/${reg.homeId}/consent`, auth(token, { allowed: ['POWER_RESTORE_FAILED'] }, 'PUT'))).status).toBe(204);
    const post = () => app.request('/v1/alerts', auth(token, { type: 'POWER_RESTORE_FAILED', key: 'key-sql-1', night: true }));
    const a = await (await post()).json() as { id: string };
    expect((await (await post()).json() as { id: string }).id).toBe(a.id);
    const path = new URL(reg.childUrl!).pathname;
    expect(await (await app.request(path)).text()).toContain('Bijli ke baad AC nahi chala');
    expect((await app.request(`/v1/alerts/${a.id}/resolve`, auth(token))).status).toBe(204);
    expect(await (await app.request(path)).text()).toContain('Koi kharabi nahi batayi gayi');
    expect((await app.request(`/v1/homes/${reg.homeId}`, auth(token, undefined, 'DELETE'))).status).toBe(204);
    expect((await app.request(path)).status).toBe(404);
  });
});

describe('the Worker entry', () => {
  it('serves the API on D1, with no Telegram or ntfy configured', async () => {
    const env = { DB: fakeD1(memoryDb()) };
    expect((await worker.fetch(new Request('https://relay.test/v1/health'), env)).status).toBe(200);
    const res = await worker.fetch(new Request('https://relay.test/v1/homes', json({ label: 'MAA' })), env);
    expect(res.status).toBe(201);
    const reg = await res.json() as Record<string, string>;
    expect(reg.childUrl).toMatch(/^https:\/\/relay\.test\/c\//);
    const page = await worker.fetch(new Request(reg.childUrl!), env);
    expect(page.status).toBe(200);
    expect(await page.text()).not.toContain('ntfy');
    const hook = await worker.fetch(new Request('https://relay.test/tg/x', { method: 'POST', headers: { 'X-Telegram-Bot-Api-Secret-Token': 'x' }, body: '{}' }), env);
    expect(hook.status).toBe(403);
  });

  it('shows the ntfy topic on the page when ntfy is on', async () => {
    const env = { DB: fakeD1(memoryDb()), NTFY: 'https://ntfy.sh' };
    const reg = await (await worker.fetch(new Request('https://relay.test/v1/homes', json({ label: 'MAA' })), env)).json() as Record<string, string>;
    expect(await (await worker.fetch(new Request(reg.childUrl!), env)).text()).toMatch(/https:\/\/ntfy\.sh\/pakka-[A-Za-z0-9_-]{22}/);
  });
});
