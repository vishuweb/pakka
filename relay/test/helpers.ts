import { createApp } from '../src/app.ts';
import { newId, newToken, sha256 } from '../src/crypto.ts';
import { MemStore } from '../src/store-mem.ts';
import { FAULT_TYPES, type Alert, type Deps, type FaultType, type Home, type Notifier } from '../src/types.ts';

export const ALL_TYPES: FaultType[] = [...FAULT_TYPES];

export interface FakeNotifier extends Notifier { sent: string[]; removed: string[]; fail: boolean }

export const fakeNotifier = (): FakeNotifier => {
  const n: FakeNotifier = {
    sent: [], removed: [], fail: false,
    send: async (_h: Home, a: Alert) => {
      if (n.fail) throw new Error('push down');
      n.sent.push(a.id);
      return 'm' + a.id;
    },
    remove: async (_h: Home, a: Alert) => { n.removed.push(a.id); },
  };
  return n;
};

export type TestDeps = Deps & { store: MemStore; notifier: FakeNotifier; clock: { t: number } };

export const deps = (over: Partial<Deps> = {}): TestDeps => {
  const clock = { t: 1_000_000 };
  return {
    store: new MemStore(), notifier: fakeNotifier(), now: () => clock.t, clock,
    randomBytes: (n: number) => crypto.getRandomValues(new Uint8Array(n)), tgSecret: 's3cret', ...over,
  } as TestDeps;
};

/** A home made straight in the store, with hashed tokens. */
export async function homeWith(allowed: FaultType[], over: Partial<Home> = {}) {
  const d = deps();
  const app = createApp(d);
  const token = newToken(d.randomBytes), childToken = newToken(d.randomBytes);
  const homeId = newId(d.randomBytes);
  await d.store.createHome({
    id: homeId, label: 'MAA', deviceHash: await sha256(token), childHash: await sha256(childToken),
    linkCode: 'ABCDEFGH', linkExpires: d.now() + 86_400_000, tgChat: null, ntfyTopic: 'topic' + homeId,
    allowed, created: d.now(), ...over,
  });
  return { app, d, token, childToken, homeId };
}

export function auth(token: string, body?: object, method = 'POST'): RequestInit {
  return {
    method,
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    ...(body === undefined ? {} : { body: JSON.stringify(body) }),
  };
}

export const json = (body: object, method = 'POST'): RequestInit =>
  ({ method, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
