const JSON_HEADERS = { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" };
const SESSION_TTL_MS = 12 * 60 * 60 * 1000;
const PASSWORD_ITERATIONS = 210000;
const ROLES = new Set(["admin", "manager", "accountant", "worker"]);
function response(body, status = 200, headers = {}) { return new Response(JSON.stringify(body), { status, headers: { ...JSON_HEADERS, ...headers } }); }
function allowedOrigin(request, env) {
  const origin = request.headers.get("Origin");
  if (!origin) return null;
  const allowed = String(env.ALLOWED_ORIGINS || "").split(",").map(value => value.trim()).filter(Boolean);
  return allowed.includes(origin) ? origin : false;
}
function withCors(request, env, result) {
  const origin = allowedOrigin(request, env);
  if (origin === false) return response({ ok: false, error: "Origin is not allowed." }, 403);
  if (!origin) return result;
  const headers = new Headers(result.headers);
  headers.set("access-control-allow-origin", origin); headers.set("vary", "Origin");
  headers.set("access-control-allow-methods", "GET, POST, OPTIONS");
  headers.set("access-control-allow-headers", "Authorization, Content-Type, Idempotency-Key, X-Setup-Token");
  return new Response(result.body, { status: result.status, statusText: result.statusText, headers });
}
async function readiness(env) {
  if (!env.DB || typeof env.DB.prepare !== "function") return response({ ok: false, service: "wimbrooke-next-api-dev", database: "not_configured" }, 503);
  try { await env.DB.prepare("SELECT 1 AS ok").first(); return response({ ok: true, service: "wimbrooke-next-api-dev", database: "connected" }); }
  catch { return response({ ok: false, service: "wimbrooke-next-api-dev", database: "unavailable" }, 503); }
}
function bytesToHex(bytes) { return Array.from(new Uint8Array(bytes), value => value.toString(16).padStart(2, "0")).join(""); }
function randomHex(length = 32) { const bytes = new Uint8Array(length); crypto.getRandomValues(bytes); return bytesToHex(bytes); }
async function sha256(value) { return bytesToHex(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value))); }
async function passwordHash(password, saltHex) {
  const salt = Uint8Array.from(saltHex.match(/.{2}/g), part => parseInt(part, 16));
  const material = await crypto.subtle.importKey("raw", new TextEncoder().encode(password), "PBKDF2", false, ["deriveBits"]);
  return bytesToHex(await crypto.subtle.deriveBits({ name: "PBKDF2", hash: "SHA-256", salt, iterations: PASSWORD_ITERATIONS }, material, 256));
}
function safeUser(row) { return { id: row.id, username: row.username, email: row.email || "", name: row.name, role: row.role, branch: row.branch || "" }; }
async function readJson(request) { try { return await request.json(); } catch { return null; } }
async function createSession(env, user) {
  const token = randomHex(32), tokenHash = await sha256(token), now = Date.now();
  const expiresAt = new Date(now + SESSION_TTL_MS).toISOString();
  await env.DB.prepare("INSERT INTO sessions (id, staff_id, token_hash, created_at, expires_at) VALUES (?, ?, ?, ?, ?)")
    .bind(randomHex(16), user.id, tokenHash, new Date(now).toISOString(), expiresAt).run();
  return { token, user: safeUser(user), expiresAt };
}
async function authenticate(request, env) {
  const match = /^Bearer ([a-f0-9]{64})$/i.exec(request.headers.get("Authorization") || "");
  if (!match) return null;
  return env.DB.prepare("SELECT s.id AS session_id, s.expires_at, u.id, u.username, u.email, u.name, u.role, u.branch, u.active FROM sessions s JOIN staff u ON u.id = s.staff_id WHERE s.token_hash = ? AND s.expires_at > ? LIMIT 1")
    .bind(await sha256(match[1].toLowerCase()), new Date().toISOString()).first();
}
async function setupAdmin(request, env) {
  if (!env.SETUP_TOKEN || request.headers.get("X-Setup-Token") !== env.SETUP_TOKEN) return response({ ok: false, error: "Administrator setup is not enabled or the setup token is invalid." }, 403);
  const body = await readJson(request);
  if (!body || typeof body !== "object") return response({ ok: false, error: "A valid JSON body is required." }, 400);
  const username = String(body.username || "").trim().toLowerCase(), email = String(body.email || "").trim().toLowerCase();
  const name = String(body.name || "").trim(), password = String(body.password || "");
  if (!/^[a-z0-9._-]{3,40}$/.test(username) || !name || name.length > 100 || (email && (email.length > 254 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email))) || password.length < 12 || password.length > 256)
    return response({ ok: false, error: "Enter a valid username, name, optional email, and password of at least 12 characters." }, 400);
  const completed = await env.DB.prepare("SELECT id FROM app_setup_state WHERE id = 1").first();
  const existing = await env.DB.prepare("SELECT id FROM staff LIMIT 1").first();
  if (completed || existing) return response({ ok: false, error: "Administrator setup has already been completed." }, 409);
  const salt = randomHex(16), hash = await passwordHash(password, salt), user = { id: randomHex(16), username, email, name, role: "admin", branch: "", active: 1 };
  const stamp = new Date().toISOString();
  try {
    const result = await env.DB.batch([
      env.DB.prepare("INSERT OR IGNORE INTO app_setup_state (id, completed_at) VALUES (1, ?)").bind(stamp),
      env.DB.prepare("INSERT INTO staff (id, username, email, name, role, branch, password_hash, password_salt, active, created_at) SELECT ?, ?, ?, ?, 'admin', '', ?, ?, 1, ? WHERE EXISTS (SELECT 1 FROM app_setup_state WHERE id = 1 AND completed_at = ?)")
        .bind(user.id, username, email || null, name, hash, salt, stamp, stamp)
    ]);
    if (!result?.[1]?.meta?.changes) return response({ ok: false, error: "Administrator setup has already been completed." }, 409);
  } catch { return response({ ok: false, error: "Administrator setup could not be completed. Check that the development migration is applied." }, 503); }
  const created = await env.DB.prepare("SELECT id, username, email, name, role, branch, active FROM staff WHERE id = ?").bind(user.id).first();
  if (!created) return response({ ok: false, error: "Administrator setup was not committed. Check setup status before retrying." }, 503);
  return response({ ok: true, ...await createSession(env, created) }, 201);
}
async function login(request, env) {
  const body = await readJson(request), identifier = String(body?.identifier || "").trim().toLowerCase(), password = String(body?.password || "");
  if (!identifier || !password || identifier.length > 254 || password.length > 256) return response({ ok: false, error: "Enter your username/email and password." }, 400);
  const since = new Date(Date.now() - 15 * 60 * 1000).toISOString();
  const attempts = await env.DB.prepare("SELECT COUNT(*) AS count FROM login_attempts WHERE identifier = ? AND attempted_at > ? AND success = 0").bind(identifier, since).first();
  if (Number(attempts?.count || 0) >= 5) return response({ ok: false, error: "Too many sign-in attempts. Try again in 15 minutes." }, 429);
  const user = await env.DB.prepare("SELECT id, username, email, name, role, branch, password_hash, password_salt, active FROM staff WHERE username = ? OR email = ? LIMIT 1").bind(identifier, identifier).first();
  let valid = false;
  if (user && user.active === 1 && ROLES.has(user.role)) valid = (await passwordHash(password, user.password_salt)) === user.password_hash;
  await env.DB.prepare("INSERT INTO login_attempts (id, identifier, attempted_at, success) VALUES (?, ?, ?, ?)").bind(randomHex(16), identifier, new Date().toISOString(), valid ? 1 : 0).run();
  if (!valid) return response({ ok: false, error: "Sign-in failed. Check your details and try again." }, 401);
  return response({ ok: true, ...await createSession(env, user) });
}
async function routeApi(request, env, url) {
  if (!env.DB || typeof env.DB.prepare !== "function") return response({ ok: false, error: "Development database is not configured." }, 503);
  if (url.pathname === "/api/setup/status" && request.method === "GET") {
    const row = await env.DB.prepare("SELECT id FROM app_setup_state WHERE id = 1").first();
    const staff = row || await env.DB.prepare("SELECT id FROM staff LIMIT 1").first();
    return response({ ok: true, setupRequired: !staff });
  }
  if (url.pathname === "/api/setup/admin" && request.method === "POST") return setupAdmin(request, env);
  if (url.pathname === "/api/auth/login" && request.method === "POST") return login(request, env);
  const session = await authenticate(request, env);
  if (!session || session.active !== 1 || !ROLES.has(session.role)) return response({ ok: false, error: "Authentication required." }, 401);
  if (url.pathname === "/api/auth/me" && request.method === "GET") return response({ ok: true, user: safeUser(session) });
  if (url.pathname === "/api/auth/logout" && request.method === "POST") {
    await env.DB.prepare("DELETE FROM sessions WHERE id = ?").bind(session.session_id).run();
    return response({ ok: true });
  }
  return response({ ok: false, error: "This development API route is not implemented yet." }, 501);
}
export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "OPTIONS") {
      const origin = allowedOrigin(request, env);
      if (origin === false) return response({ ok: false, error: "Origin is not allowed." }, 403);
      if (!origin) return response({ ok: false, error: "A configured development origin is required." }, 403);
      return withCors(request, env, new Response(null, { status: 204 }));
    }
    if (url.pathname === "/health" && request.method === "GET") return withCors(request, env, response({ ok: true, service: "wimbrooke-next-api-dev" }));
    if (url.pathname === "/ready" && request.method === "GET") return withCors(request, env, await readiness(env));
    if (url.pathname.startsWith("/api/")) return withCors(request, env, await routeApi(request, env, url));
    return withCors(request, env, response({ ok: false, error: "Not found." }, 404));
  }
};
