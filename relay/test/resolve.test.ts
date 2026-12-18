import { describe, expect, it } from 'vitest';
import { createApp } from '../src/app.ts';
import { coarseWhen } from '../src/page.ts';
import { auth, homeWith } from './helpers.ts';

const HOUR = 3_600_000;
const post = async (app: ReturnType<typeof createApp>, token: string, key: string, night = false, type = 'AC_NOT_RESPONDING') =>
  (await (await app.request('/v1/alerts', auth(token, { type, key, night }))).json()) as { id: string };

describe('resolve, list and the status page', () => {
  it('resolve deletes the row and the message, twice is harmless (review focus 5)', async () => {
    const { app, d, token, childToken } = await homeWith(['AC_NOT_RESPONDING']);
    const { id } = await post(app, token, 'key-res-1', true);
    expect(await (await app.request(`/c/${childToken}`)).text()).toContain('AC jawab nahi de raha');
    expect((await app.request(`/v1/alerts/${id}/resolve`, auth(token))).status).toBe(204);
    expect((await app.request(`/v1/alerts/${id}/resolve`, auth(token))).status).toBe(204);
    expect(d.notifier.removed).toEqual([id]);
    const page = await (await app.request(`/c/${childToken}`)).text();
    expect(page).not.toContain('AC jawab nahi');
    expect(page).toContain('112');
  });

  it("resolve needs the device token, and a home can't resolve another's alert", async () => {
    const a = await homeWith(['AC_NOT_RESPONDING']);
    const { id } = await post(a.app, a.token, 'key-res-2');
    expect((await a.app.request(`/v1/alerts/${id}/resolve`, { method: 'POST' })).status).toBe(401);
    expect((await a.app.request(`/v1/alerts/${id}/resolve`, auth(a.childToken))).status).toBe(401);
    const b = await homeWith(['AC_NOT_RESPONDING']);
    await a.d.store.createHome((await b.d.store.homeById(b.homeId))!);
    expect((await a.app.request(`/v1/alerts/${id}/resolve`, auth(b.token))).status).toBe(204);
    expect(await a.d.store.openAlerts(a.homeId)).toHaveLength(1);
    expect(a.d.notifier.removed).toEqual([]);
  });

  it('lists open alerts for the child token only, coarse times only', async () => {
    const { app, d, token, childToken } = await homeWith(['AC_NOT_RESPONDING', 'DOCK_UNPLUGGED']);
    await post(app, token, 'key-list-1', true);
    d.clock.t += 2 * HOUR;
    await post(app, token, 'key-list-2', false, 'DOCK_UNPLUGGED');
    expect((await app.request('/v1/alerts', { headers: { Authorization: `Bearer ${token}` } })).status).toBe(401);
    const res = await app.request('/v1/alerts', { headers: { Authorization: `Bearer ${childToken}` } });
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({
      open: [
        { type: 'AC_NOT_RESPONDING', label: 'MAA', when: 'raat mein' },
        { type: 'DOCK_UNPLUGGED', label: 'MAA', when: 'abhi' },
      ],
    });
  });

  it('status page headers', async () => {
    const { app, childToken } = await homeWith(['AC_NOT_RESPONDING']);
    for (const path of [`/c/${childToken}`, `/c/${'x'.repeat(43)}`]) {
      const res = await app.request(path);
      expect(res.headers.get('Cache-Control')).toBe('no-store');
      expect(res.headers.get('Referrer-Policy')).toBe('no-referrer');
      expect(res.headers.get('X-Robots-Tag')).toBe('noindex');
      expect(res.headers.get('Content-Security-Policy')).toContain("script-src 'none'");
      expect((await res.text()).toLowerCase()).not.toContain('<script');
    }
    expect((await app.request(`/c/${'x'.repeat(43)}`)).status).toBe(404);
  });

  it('the page names the label, never shows the link code, and says why it is empty', async () => {
    const { app, childToken } = await homeWith(['AC_NOT_RESPONDING']);
    const page = await (await app.request(`/c/${childToken}`)).text();
    expect(page).toContain('Maa');
    expect(page).toContain('Koi kharabi nahi batayi gayi');
    expect(page).not.toContain('ABCDEFGH');
    expect(page).toContain('Not an emergency service: call 112. Elderline 14567 (8 am–8 pm).');
    expect(page).toContain('href="tel:112"');
    expect(page).not.toMatch(/all ok|sab theek/i);
  });

  it("the child's Ho gaya deletes the fault and returns to the page", async () => {
    const { app, d, token, childToken, homeId } = await homeWith(['AC_NOT_RESPONDING']);
    const { id } = await post(app, token, 'key-done-1');
    expect(await (await app.request(`/c/${childToken}`)).text()).toContain(`action="/c/${childToken}/handled/${id}"`);
    const res = await app.request(`/c/${childToken}/handled/${id}`, { method: 'POST' });
    expect(res.status).toBe(303);
    expect(res.headers.get('Location')).toBe(`/c/${childToken}`);
    expect(await d.store.openAlerts(homeId)).toHaveLength(0);
    expect(d.notifier.removed).toEqual([id]);
    expect((await app.request(`/c/${'x'.repeat(43)}/handled/${id}`, { method: 'POST' })).status).toBe(404);
  });

  it('hall mode labels the page and refreshes it every 10 s', async () => {
    const { d, childToken } = await homeWith([]);
    const page = await (await createApp({ ...d, lanMode: true }).request(`/c/${childToken}`)).text();
    expect(page).toContain('LAN mode');
    expect(page).toContain('<meta http-equiv="refresh" content="10">');
    const normal = await (await createApp(d).request(`/c/${childToken}`)).text();
    expect(normal).not.toContain('LAN mode');
    expect(normal).not.toContain('http-equiv="refresh"');
  });

  it('coarse times only', () => {
    // 0 ms is 05:30 IST on day 0; IST days start at 18:30 UTC.
    expect(coarseWhen(0, HOUR, false)).toBe('aaj');
    expect(coarseWhen(0, HOUR - 1, false)).toBe('abhi');
    expect(coarseWhen(0, HOUR, true)).toBe('raat mein');
    const nextDay = 18.5 * HOUR + 1;   // 00:00 IST on day 1
    expect(coarseWhen(0, nextDay, false)).toBe('kal');
    expect(coarseWhen(0, nextDay, true)).toBe('kal');
    expect(coarseWhen(0, nextDay + 24 * HOUR, false)).toBe('pehle');
  });
});
