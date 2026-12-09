const ALLOWED_ORIGINS = new Set([
  "https://zevrogd.github.io"
]);

function json(data, status = 200, origin = "") {
  const headers = {
    "content-type": "application/json; charset=utf-8",
    "cache-control": "no-store"
  };
  if (origin && ALLOWED_ORIGINS.has(origin)) {
    headers["access-control-allow-origin"] = origin;
    headers["vary"] = "Origin";
  }
  return new Response(JSON.stringify(data), { status, headers });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const origin = request.headers.get("Origin") || "";

    if (request.method === "OPTIONS") {
      if (!ALLOWED_ORIGINS.has(origin)) {
        return new Response(null, { status: 403 });
      }
      return new Response(null, {
        status: 204,
        headers: {
          "access-control-allow-origin": origin,
          "access-control-allow-methods": "GET, POST, OPTIONS",
          "access-control-allow-headers": "content-type",
          "access-control-max-age": "86400",
          "vary": "Origin"
        }
      });
    }

    try {
      if (url.pathname === "/" && request.method === "GET") {
        return json({
          name: "DonutItems API",
          status: "online",
          endpoints: ["/api/health", "/api/test"]
        }, 200, origin);
      }

      if (url.pathname === "/api/health" && request.method === "GET") {
        await env.DB.prepare("SELECT 1 AS ok").first();
        return json({
          status: "ok",
          database: "connected",
          timestamp: new Date().toISOString()
        }, 200, origin);
      }

      if (url.pathname === "/api/test" && request.method === "GET") {
        const row = await env.DB.prepare(
          "SELECT value, updated_at FROM app_meta WHERE key = 'connection_test'"
        ).first();

        return json({
          stored: Boolean(row),
          value: row?.value ?? null,
          updated_at: row?.updated_at ?? null
        }, 200, origin);
      }

      if (url.pathname === "/api/test" && request.method === "POST") {
        const value = "D1 read/write verified";
        const updatedAt = new Date().toISOString();

        await env.DB.prepare(
          "INSERT INTO app_meta (key, value, updated_at) VALUES ('connection_test', ?, ?) " +
          "ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at"
        ).bind(value, updatedAt).run();

        const row = await env.DB.prepare(
          "SELECT value, updated_at FROM app_meta WHERE key = 'connection_test'"
        ).first();

        return json({
          stored: Boolean(row),
          value: row?.value ?? null,
          updated_at: row?.updated_at ?? null
        }, 200, origin);
      }

      if (url.pathname.startsWith("/api/")) {
        return json({ error: "Not found" }, 404, origin);
      }

      return json({ error: "Not found" }, 404, origin);
    } catch (error) {
      return json({
        error: "Backend operation failed",
        request_id: request.headers.get("cf-ray") || null
      }, 500, origin);
    }
  }
};
