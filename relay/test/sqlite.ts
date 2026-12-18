import Database from 'better-sqlite3';
import { readFileSync } from 'node:fs';
import type { D1Database, D1PreparedStatement } from '../src/d1.ts';

export const SCHEMA = readFileSync(new URL('../schema.sql', import.meta.url), 'utf8');

export function memoryDb(): Database.Database {
  const db = new Database(':memory:');
  db.exec(SCHEMA);
  return db;
}

/** D1's binding shape over SQLite, to run the D1 adapter and the Worker entry under Node. */
export function fakeD1(db: Database.Database): D1Database {
  type Stmt = D1PreparedStatement & { sql: string; params: unknown[] };
  const stmt = (sql: string, params: unknown[] = []): Stmt => ({
    sql, params,
    bind: (...v: unknown[]) => stmt(sql, v),
    run: async () => ({ results: [], meta: { changes: db.prepare(sql).run(...params).changes } }),
    first: async <T>() => (db.prepare(sql).get(...params) as T | undefined) ?? null,
    all: async <T>() => ({ results: db.prepare(sql).all(...params) as T[], meta: { changes: 0 } }),
  });
  return {
    prepare: (sql) => stmt(sql),
    batch: async (statements) => {
      db.transaction(() => { for (const s of statements as Stmt[]) db.prepare(s.sql).run(...s.params); })();
      return [];
    },
  };
}
