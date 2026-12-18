import { describe, expect, it } from 'vitest';
import { messageFor } from '../src/messages.ts';
import { ALL_TYPES, auth, homeWith } from './helpers.ts';
import { HOME_LABELS } from '../src/types.ts';

const alert = (type: string, key: string, night = false) => ({ type, key, night });

describe('alerts', () => {
  it('is idempotent on key (review focus 1)', async () => {
    const { app, d, token } = await homeWith(['AC_NOT_RESPONDING']);
    const post = () => app.request('/v1/alerts', auth(token, alert('AC_NOT_RESPONDING', 'key-0001')));
    const ra = await post(), rb = await post();
    expect(ra.status).toBe(202);
    expect(rb.status).toBe(202);
    const a = await ra.json() as { id: string }, b = await rb.json() as { id: string };
    expect(a.id).toBe(b.id);
    expect(d.notifier.sent).toHaveLength(1);
  });

  it('stores the message reference the push returned', async () => {
    const { app, d, token, homeId } = await homeWith(['AC_NOT_RESPONDING']);
    const { id } = await (await app.request('/v1/alerts', auth(token, alert('AC_NOT_RESPONDING', 'key-0002')))).json() as { id: string };
    expect((await d.store.openAlerts(homeId))[0]?.msgRef).toBe('m' + id);
  });

  it('refuses a type the parent did not allow (review focus 2)', async () => {
    const { app, d, token, homeId } = await homeWith(['AC_NOT_RESPONDING']);
    const res = await app.request('/v1/alerts', auth(token, alert('DOCK_UNPLUGGED', 'key-0003')));
    expect(res.status).toBe(403);
    expect(d.notifier.sent).toHaveLength(0);
    expect(await d.store.openAlerts(homeId)).toHaveLength(0);
  });

  it('rejects extra fields (review focus 3)', async () => {
    const { app, d, token, homeId } = await homeWith(['AC_NOT_RESPONDING']);
    const res = await app.request('/v1/alerts', auth(token, { ...alert('AC_NOT_RESPONDING', 'key-0004'), note: 'Maa fell' }));
    expect(res.status).toBe(400);
    expect(await d.store.openAlerts(homeId)).toHaveLength(0);
    expect(d.notifier.sent).toHaveLength(0);
  });

  it('rejects a bad key, an unknown type and a non-boolean night', async () => {
    const { app, token } = await homeWith(['AC_NOT_RESPONDING']);
    for (const body of [
      alert('AC_NOT_RESPONDING', 'short'), alert('AC_NOT_RESPONDING', 'has space in it'), alert('AC_NOT_RESPONDING', 'k'.repeat(65)),
      alert('FIRE', 'key-0005'), { type: 'AC_NOT_RESPONDING', key: 'key-0005', night: 'yes' }, { type: 'AC_NOT_RESPONDING', key: 'key-0005' },
    ]) expect((await app.request('/v1/alerts', auth(token, body))).status, JSON.stringify(body)).toBe(400);
  });

  it('needs the device token', async () => {
    const { app, childToken } = await homeWith(['AC_NOT_RESPONDING']);
    expect((await app.request('/v1/alerts', { method: 'POST', body: JSON.stringify(alert('AC_NOT_RESPONDING', 'key-0006')) })).status).toBe(401);
    expect((await app.request('/v1/alerts', auth(childToken, alert('AC_NOT_RESPONDING', 'key-0006')))).status).toBe(401);
  });

  it('caps at 10 per hour; a retry of a key already taken still gets its id', async () => {
    const { app, d, token } = await homeWith(['AC_NOT_RESPONDING']);
    const post = (i: number) => app.request('/v1/alerts', auth(token, alert('AC_NOT_RESPONDING', `key-cap-${i}`)));
    const ids: string[] = [];
    for (let i = 0; i < 10; i++) {
      const r = await post(i);
      expect(r.status).toBe(202);
      ids.push((await r.json() as { id: string }).id);
    }
    expect((await post(10)).status).toBe(429);
    expect(d.notifier.sent).toHaveLength(10);
    const again = await post(3);
    expect(again.status).toBe(202);
    expect((await again.json() as { id: string }).id).toBe(ids[3]);
    d.clock.t += 3_600_001;
    expect((await post(11)).status).toBe(202);
  });

  it('when the push fails nothing is kept, so the dock retries', async () => {
    const { app, d, token, homeId } = await homeWith(['AC_NOT_RESPONDING']);
    d.notifier.fail = true;
    expect((await app.request('/v1/alerts', auth(token, alert('AC_NOT_RESPONDING', 'key-0007')))).status).toBe(502);
    expect(await d.store.openAlerts(homeId)).toHaveLength(0);
    d.notifier.fail = false;
    expect((await app.request('/v1/alerts', auth(token, alert('AC_NOT_RESPONDING', 'key-0007')))).status).toBe(202);
    expect(d.notifier.sent).toHaveLength(1);
  });

  it('every message names 112 and Elderline hours', () => {
    for (const l of HOME_LABELS) for (const t of ALL_TYPES) for (const n of [true, false]) {
      const m = messageFor(l, t, n);
      expect(m).toContain('Not an emergency service: call 112');
      expect(m).toContain('14567 (8 am–8 pm)');
      expect(m.includes('raat mein')).toBe(n);
    }
    expect(messageFor('MAA', 'AC_NOT_RESPONDING', true)).toBe(
      'Pakka: AC jawab nahi de raha (raat mein). Maa ko call karein. Not an emergency service: call 112. Elderline 14567 (8 am–8 pm).',
    );
    expect(messageFor('GHAR', 'DOCK_UNPLUGGED', false)).toContain('Ghar pe call karein');
  });
});
