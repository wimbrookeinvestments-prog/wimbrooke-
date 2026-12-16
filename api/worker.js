const JSON_HEADERS = { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" };

function response(body, status = 200, headers = {}) {
  return new Response(JSON.stringify(body), { status, headers: { ...JSON_HEADERS, ...headers } });
}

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
  headers.set("access-control-allow-origin", origin);
  headers.set("vary", "Origin");
  headers.set("access-control-allow-methods", "GET, POST, OPTIONS");
  headers.set("access-control-allow-headers", "Authorization, Content-Type, Idempotency-Key");
  return new Response(result.body, { status: result.status, statusText: result.statusText, headers });
}

async function readiness(env) {
  if (!env.DB || typeof env.DB.prepare !== "function") {
    return response({ ok: false, service: "wimbrooke-next-api-dev", database: "not_configured" }, 503);
  }
  try {
    await env.DB.prepare("SELECT 1 AS ok").first();
    return response({ ok: true, service: "wimbrooke-next-api-dev", database: "connected" });
  } catch {
    return response({ ok: false, service: "wimbrooke-next-api-dev", database: "unavailable" }, 503);
  }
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
    if (url.pathname === "/health" && request.method === "GET") {
      return withCors(request, env, response({ ok: true, service: "wimbrooke-next-api-dev" }));
    }
    if (url.pathname === "/ready" && request.method === "GET") {
      return withCors(request, env, await readiness(env));
    }
    if (url.pathname.startsWith("/api/")) {
      return withCors(request, env, response({ ok: false, error: "This development API route is not implemented yet." }, 501));
    }
    return withCors(request, env, response({ ok: false, error: "Not found." }, 404));
  }
};
