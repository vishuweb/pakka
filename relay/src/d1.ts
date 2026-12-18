import type { Sql } from './sql.ts';

/** The part of Cloudflare's D1 binding the relay uses. */
export interface D1Result<T> { results: T[]; meta: { changes: number } }
export interface D1PreparedStatement {
  bind(...values: unknown[]): D1PreparedStatement;
  run(): Promise<D1Result<unknown>>;
  first<T>(): Promise<T | null>;
  all<T>(): Promise<D1Result<T>>;
}
export interface D1Database {
  prepare(sql: string): D1PreparedStatement;
  batch(statements: D1PreparedStatement[]): Promise<unknown[]>;
}

/** [Sql] on D1. A D1 batch runs as one transaction. */
export function d1Sql(db: D1Database): Sql {
  const stmt = (sql: string, params: unknown[]) => db.prepare(sql).bind(...params);
  return {
    run: async (sql, params = []) => (await stmt(sql, params).run()).meta.changes,
    first: <T>(sql: string, params: unknown[] = []) => stmt(sql, params).first<T>(),
    all: async <T>(sql: string, params: unknown[] = []) => (await stmt(sql, params).all<T>()).results,
    batch: async (statements) => {
      await db.batch(statements.map(([sql, params]) => stmt(sql, params)));
    },
  };
}
