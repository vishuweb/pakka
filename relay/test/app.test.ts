import { describe, expect, it } from 'vitest';
import { createApp } from '../src/app.ts';
import { deps } from './helpers.ts';

describe('scaffold', () => {
  it('answers health with no body echo', async () => {
    const res = await createApp(deps()).request('/v1/health');
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({ ok: true });
  });

  it('refuses a body over 4 KB', async () => {
    const res = await createApp(deps()).request('/v1/homes', { method: 'POST', body: JSON.stringify({ label: 'MAA', x: 'y'.repeat(5000) }) });
    expect(res.status).toBe(413);
  });
});
