// Checks a running relay end to end: register a home, allow one fault type, post an alert twice, see it on the
// status page, resolve it, delete the home. Usage: node scripts/smoke.mjs <relay URL>
const base = (process.argv[2] ?? 'http://127.0.0.1:8787').replace(/\/+$/, '');
let failed = 0;
const check = (name, ok) => {
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${name}`);
  if (!ok) failed++;
};
const call = (method, path, body, token) =>
  fetch(base + path, {
    method,
    headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    body: body === undefined ? undefined : JSON.stringify(body),
  });

check('health', (await call('GET', '/v1/health')).status === 200);
const reg = await call('POST', '/v1/homes', { label: 'MAA' });
const home = reg.status === 201 ? await reg.json() : {};
check('register a home', reg.status === 201 && typeof home.deviceToken === 'string');
const t = home.deviceToken;
check('allow one fault type', (await call('PUT', `/v1/homes/${home.homeId}/consent`, { allowed: ['AC_NOT_RESPONDING'] }, t)).status === 204);
check('refuse a type not allowed', (await call('POST', '/v1/alerts', { type: 'TV_NOT_RESPONDING', key: 'smoke-tv-0001', night: false }, t)).status === 403);
const key = `smoke-${Date.now()}`;
const first = await call('POST', '/v1/alerts', { type: 'AC_NOT_RESPONDING', key, night: false }, t);
const second = await call('POST', '/v1/alerts', { type: 'AC_NOT_RESPONDING', key, night: false }, t);
const a = first.status === 202 ? await first.json() : {};
check('post an alert', first.status === 202 && typeof a.id === 'string');
check('a retry is the same alert', second.status === 202 && (await second.json()).id === a.id);
const page = new URL(home.childUrl ?? '/c/none', base).pathname;
check('the status page shows it', (await (await fetch(base + page)).text()).includes('AC jawab nahi de raha'));
check('resolve it', (await call('POST', `/v1/alerts/${a.id}/resolve`, undefined, t)).status === 204);
check('the status page no longer shows it', !(await (await fetch(base + page)).text()).includes('AC jawab nahi de raha'));
check('delete the home', (await call('DELETE', `/v1/homes/${home.homeId}`, undefined, t)).status === 204);
check('the status page is gone', (await fetch(base + page)).status === 404);
console.log(failed ? `${failed} failed` : 'All passed');
process.exit(failed ? 1 : 0);
