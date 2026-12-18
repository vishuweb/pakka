/** The little SQL the store needs, so one store runs on D1 (Workers) and on SQLite (hall mode). Parameters only, never string-built SQL. */
export interface Sql {
  /** Returns the number of rows changed. */
  run(sql: string, params?: unknown[]): Promise<number>;
  first<T>(sql: string, params?: unknown[]): Promise<T | null>;
  all<T>(sql: string, params?: unknown[]): Promise<T[]>;
  /** Runs the statements in one transaction. */
  batch(statements: [string, unknown[]][]): Promise<void>;
}
