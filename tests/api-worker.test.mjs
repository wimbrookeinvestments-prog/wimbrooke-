import test from "node:test";
import assert from "node:assert/strict";
import api from "../api/worker.js";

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

test("unimplemented API routes never return mock authentication success", async () => {
  const result = await api.fetch(new Request("https://api.example.test/api/auth/login", { method: "POST" }), {});
  assert.equal(result.status, 501);
  assert.equal((await result.json()).ok, false);
});

test("cross-origin requests require an exact configured development origin", async () => {
  const request = new Request("https://api.example.test/health", { headers: { Origin: "https://untrusted.example" } });
  const result = await api.fetch(request, { ALLOWED_ORIGINS: "https://preview.example" });
  assert.equal(result.status, 403);
});
