import type Database from 'better-sqlite3';
import type { Sql } from './sql.ts';

/** [Sql] on better-sqlite3, for hall mode and the tests. */
export function nodeSql(db: Database.Database): Sql {
  return {
    run: async (sql, params = []) => db.prepare(sql).run(...params).changes,
    first: async <T>(sql: string, params: unknown[] = []) => (db.prepare(sql).get(...params) as T | undefined) ?? null,
    all: async <T>(sql: string, params: unknown[] = []) => db.prepare(sql).all(...params) as T[],
    batch: async (statements) => {
      db.transaction(() => {
        for (const [sql, params] of statements) db.prepare(sql).run(...params);
      })();
    },
  };
}
