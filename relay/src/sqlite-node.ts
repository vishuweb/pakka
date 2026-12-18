import type { DatabaseSync, SQLInputValue } from 'node:sqlite';
import type { Sql } from './sql.ts';

/** [Sql] on Node's built-in SQLite (Node 22.13+), for hall mode and the tests. No native package to build. */
export function nodeSql(db: DatabaseSync): Sql {
  const values = (params: unknown[]) => params as SQLInputValue[];
  return {
    run: async (sql, params = []) => Number(db.prepare(sql).run(...values(params)).changes),
    first: async <T>(sql: string, params: unknown[] = []) => (db.prepare(sql).get(...values(params)) as T | undefined) ?? null,
    all: async <T>(sql: string, params: unknown[] = []) => db.prepare(sql).all(...values(params)) as T[],
    batch: async (statements) => {
      db.exec('BEGIN');
      try {
        for (const [sql, params] of statements) db.prepare(sql).run(...values(params));
        db.exec('COMMIT');
      } catch (e) {
        db.exec('ROLLBACK');
        throw e;
      }
    },
  };
}
