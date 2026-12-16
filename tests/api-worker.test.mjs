import test from "node:test";
import assert from "node:assert/strict";
import api from "../api/worker.js";

function makeDb() {
  const statements = [];
  const db = {
    statements,
    prepare(sql) {
      return {
        sql, values: [],
        bind(...values) { this.values = values; return this; },
        async first() {
          if (sql.includes("SELECT 1 AS ok")) return { ok: 1 };
          if (sql.includes("SELECT id FROM staff LIMIT 1")) return null;
          if (sql.includes("COUNT(*) AS count")) return { count: 0 };
          if (sql.includes("SELECT id, username, email, name, role, branch, active FROM staff")) return null;
          if (sql.includes("SELECT id, username, email, name, role, branch, password_hash")) return null;
          return null;
        },
        async run() { statements.push({ sql, values: this.values }); return { success: true, meta: { changes: 1 } }; }
      };
    }
  };
  return db;
}

test("health endpoint identifies the isolated development API", async () => {
  const result = await api.fetch(new Request("https://api.example.test/health"), {});
  assert.equal(result.status, 200);
  assert.deepEqual(await result.json(), { ok: true, service: "wimbrooke-next-api-dev" });
});
test("readiness fails closed until a development D1 binding is configured", async () => {
  const result = await api.fetch(new Request("https://api.example.test/ready"), {});
  assert.equal(result.status, 503);
  assert.equal((await result.json()).database, "not_configured");
});
test("login rejects when no account exists and never returns a mock session", async () => {
  const result = await api.fetch(new Request("https://api.example.test/api/auth/login", {
    method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ identifier: "admin", password: "not-a-real-password" })
  }), { DB: makeDb() });
  assert.equal(result.status, 401);
  assert.equal((await result.json()).ok, false);
});
test("administrator setup requires an out-of-band secret", async () => {
  const result = await api.fetch(new Request("https://api.example.test/api/setup/admin", {
    method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ username: "admin", name: "Development Admin", password: "not-a-real-password" })
  }), { DB: makeDb() });
  assert.equal(result.status, 403);
});
test("cross-origin requests require an exact configured development origin", async () => {
  const request = new Request("https://api.example.test/health", { headers: { Origin: "https://untrusted.example" } });
  const result = await api.fetch(request, { ALLOWED_ORIGINS: "https://preview.example" });
  assert.equal(result.status, 403);
});
