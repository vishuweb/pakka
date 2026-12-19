import { describe, expect, it } from 'vitest';
import { createApp } from '../src/app.ts';
import { sha256 } from '../src/crypto.ts';
import { auth, deps, homeWith, json } from './helpers.ts';

describe('homes', () => {
  it('creates a home and stores only hashes', async () => {
    const d = deps();
    const app = createApp(d);
    const res = await app.request('http://relay.test/v1/homes', json({ label: 'MAA' }));
    expect(res.status).toBe(201);
    const b = await res.json() as Record<string, string>;
    expect(b.deviceToken).toMatch(/^[A-Za-z0-9_-]{43}$/);
    expect(b.linkCode).toMatch(/^[A-HJ-NP-Z2-9]{8}$/);
    expect(b.childUrl).toMatch(/^http:\/\/relay\.test\/c\/[A-Za-z0-9_-]{43}$/);
    const home = await d.store.homeByDeviceHash(await sha256(b.deviceToken!));
    expect(home?.label).toBe('MAA');
    expect(home?.id).toBe(b.homeId);
    expect(home?.allowed).toEqual([]);
    expect(home?.linkExpires).toBe(d.now() + 24 * 3_600_000);
    const stored = JSON.stringify(home);
    expect(stored).not.toContain(b.deviceToken);
    expect(stored).not.toContain(b.childUrl!.split('/c/')[1]);
  });

  it('caps new homes at 30 an hour across all callers', async () => {
    const d = deps();
    const app = createApp(d);
    const post = () => app.request('/v1/homes', json({ label: 'GHAR' }));
    for (let i = 0; i < 30; i++) expect((await post()).status).toBe(201);
    const over = await post();
    expect(over.status).toBe(429);
    expect(await over.json()).toEqual({ error: 'too many' });
    d.clock.t += 3_600_000 + 1;
    expect((await post()).status).toBe(201);
  });

  it('rejects a free-text label', async () => {
    const res = await createApp(deps()).request('/v1/homes', json({ label: 'Sunita Sharma' }));
    expect(res.status).toBe(400);
  });

  it('rejects extra fields and bad JSON', async () => {
    const app = createApp(deps());
    expect((await app.request('/v1/homes', json({ label: 'MAA', phone: '98xxxxxx' }))).status).toBe(400);
    expect((await app.request('/v1/homes', { method: 'POST', body: '{"label":' })).status).toBe(400);
    expect((await app.request('/v1/homes', { method: 'POST', body: '["MAA"]' })).status).toBe(400);
  });

  it('consent needs the device token and enum types only', async () => {
    const { app, d, token, homeId } = await homeWith([]);
    const put = (t: string | null, allowed: unknown) =>
      app.request(`/v1/homes/${homeId}/consent`, t ? auth(t, { allowed }, 'PUT') : json({ allowed }, 'PUT'));
    expect((await put(null, ['AC_NOT_RESPONDING'])).status).toBe(401);
    expect((await put('x'.repeat(43), ['AC_NOT_RESPONDING'])).status).toBe(401);
    expect((await put(token, ['ANYTHING'])).status).toBe(400);
    expect((await put(token, 'AC_NOT_RESPONDING')).status).toBe(400);
    expect((await put(token, ['AC_NOT_RESPONDING', 'AC_NOT_RESPONDING'])).status).toBe(400);
    expect((await put(token, ['AC_NOT_RESPONDING'])).status).toBe(204);
    expect((await d.store.homeById(homeId))?.allowed).toEqual(['AC_NOT_RESPONDING']);
  });

  it("one home's token can't touch another home", async () => {
    const a = await homeWith([]);
    const other = await homeWith([]);
    await a.d.store.createHome((await other.d.store.homeById(other.homeId))!);
    const res = await a.app.request(`/v1/homes/${other.homeId}/consent`, auth(a.token, { allowed: [] }, 'PUT'));
    expect(res.status).toBe(404);
  });

  it('narrowing consent removes open alerts of the types no longer allowed', async () => {
    const { app, d, token, homeId } = await homeWith(['AC_NOT_RESPONDING', 'DOCK_UNPLUGGED']);
    const post = (type: string, key: string) => app.request('/v1/alerts', auth(token, { type, key, night: false }));
    const { id: ac } = await (await post('AC_NOT_RESPONDING', 'key-ac-1')).json() as { id: string };
    const { id: dock } = await (await post('DOCK_UNPLUGGED', 'key-dock-1')).json() as { id: string };
    expect((await app.request(`/v1/homes/${homeId}/consent`, auth(token, { allowed: ['AC_NOT_RESPONDING'] }, 'PUT'))).status).toBe(204);
    expect((await d.store.openAlerts(homeId)).map((a) => a.id)).toEqual([ac]);
    expect(d.notifier.removed).toEqual([dock]);
  });

  it('delete wipes the home, its alerts and their messages', async () => {
    const { app, d, token, homeId } = await homeWith(['AC_NOT_RESPONDING']);
    const { id } = await (await app.request('/v1/alerts', auth(token, { type: 'AC_NOT_RESPONDING', key: 'key-del-1', night: false }))).json() as { id: string };
    expect((await app.request(`/v1/homes/${homeId}`, auth(token, undefined, 'DELETE'))).status).toBe(204);
    expect(d.notifier.removed).toEqual([id]);
    expect(await d.store.homeById(homeId)).toBeNull();
    expect(await d.store.openAlerts(homeId)).toEqual([]);
    expect((await app.request(`/v1/homes/${homeId}`, auth(token, undefined, 'DELETE'))).status).toBe(401);
  });
});
