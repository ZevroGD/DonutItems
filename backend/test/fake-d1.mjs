// Minimal D1 stand-in on top of node:sqlite, so the real Worker code can run against real SQL in tests.
import { DatabaseSync } from "node:sqlite";
import { readFileSync, readdirSync } from "node:fs";

export function makeDb() {
  const db = new DatabaseSync(":memory:");
  const dir = new URL("../migrations/", import.meta.url);
  for (const file of readdirSync(dir).sort()) db.exec(readFileSync(new URL(file, dir), "utf8"));

  class Stmt {
    constructor(sql) { this.sql = sql; this.params = []; }
    bind(...params) { this.params = params.map((p) => (p === undefined ? null : p)); return this; }
    exec() {
      const stmt = db.prepare(this.sql);
      if (/^\s*(select|with)/i.test(this.sql)) {
        const results = stmt.all(...this.params);
        return { results, meta: { changes: 0 } };
      }
      const info = stmt.run(...this.params);
      return { results: [], meta: { changes: Number(info.changes) } };
    }
    async run() { return this.exec(); }
    async all() { return this.exec(); }
    async first() { return this.exec().results[0] ?? null; }
  }
  const DB = {
    prepare: (sql) => new Stmt(sql),
    batch: async (stmts) => stmts.map((s) => s.exec())
  };
  return { DB, raw: db };
}
