// Hall mode: the relay on the laptop, for a venue with no SIM. The dock posts to http://<laptop-ip>:8787 and the
// child's phone opens the status page on the same Wi-Fi. ntfy is used only if the internet is reachable.
// Run with `npm run hall`. PORT, PAKKA_DB and PAKKA_OFFLINE=1 change the defaults.
import { serve } from '@hono/node-server';
import { readFileSync } from 'node:fs';
import { networkInterfaces } from 'node:os';
import { DatabaseSync } from 'node:sqlite';
import { createApp } from './app.ts';
import { NullNotifier } from './notifier.ts';
import { NTFY_BASE, NtfyNotifier } from './ntfy.ts';
import { nodeSql } from './sqlite-node.ts';
import { SqlStore } from './store-sql.ts';

const port = Number(process.env.PORT ?? 8787);
const db = new DatabaseSync(process.env.PAKKA_DB ?? 'hall.db');
db.exec('PRAGMA journal_mode = WAL');
db.exec(readFileSync(new URL('../schema.sql', import.meta.url), 'utf8'));

async function internet(): Promise<boolean> {
  if (process.env.PAKKA_OFFLINE === '1') return false;
  try {
    return (await fetch(`${NTFY_BASE}/v1/health`, { signal: AbortSignal.timeout(3_000) })).ok;
  } catch {
    return false;
  }
}

/** The laptop's IPv4 addresses on its networks, for the dock's relay URL. */
function lanAddresses(): string[] {
  return Object.values(networkInterfaces()).flat()
    .filter((a) => a !== undefined && a.family === 'IPv4' && !a.internal)
    .map((a) => a!.address);
}

const online = await internet();
const app = createApp({
  store: new SqlStore(nodeSql(db)),
  notifier: online ? new NtfyNotifier() : new NullNotifier(),
  now: Date.now,
  randomBytes: (n) => crypto.getRandomValues(new Uint8Array(n)),
  tgSecret: '',
  lanMode: true,
  ntfyBase: online ? NTFY_BASE : null,
});

// No request logging: the status page's path holds the child's token.
const server = serve({ fetch: app.fetch, port, hostname: '0.0.0.0' }, () => {
  console.log(`Pakka relay in LAN mode on port ${port}. ${online ? 'Internet found: ntfy fallback on.' : 'No internet: alerts show on the status page only.'}`);
  for (const ip of lanAddresses()) console.log(`  Relay URL for the dock: http://${ip}:${port}`);
  console.log('Not an emergency service: call 112.');
});

const stop = () => {
  server.close();
  db.close();
  process.exit(0);
};
process.on('SIGINT', stop);
process.on('SIGTERM', stop);
