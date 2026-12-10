// WygTV online backup service: https://wyglaf.com/wygtv-backup/<id>
//
// The app encrypts every backup on the TV with the backup code (AES-256-GCM, key made from the code with PBKDF2)
// and stores it under <id> = SHA-256 of the code. The code itself never reaches this server, so whoever runs it
// (or reads the KV store) only sees scrambled bytes. Anyone with the code can restore and back up again.
//
//   GET    /wygtv-backup/<id>   the encrypted backup (404 when none)
//   PUT    /wygtv-backup/<id>   save or replace it (JSON {"v":1,"iv":"…","data":"…"}, at most 4 MB)
//   DELETE /wygtv-backup/<id>   remove it
//
// Backups nobody touches for two years are dropped by KV on its own.

const ID = /^[0-9a-f]{64}$/;
const MAX = 4 * 1024 * 1024;
const KEEP = 2 * 365 * 24 * 3600;

function reply(status, body, type = "application/json") {
  return new Response(typeof body === "string" ? body : JSON.stringify(body), {
    status,
    headers: { "content-type": type + "; charset=utf-8", "cache-control": "no-store", "x-content-type-options": "nosniff" },
  });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, "");
    if (path === "/wygtv-backup" || path === "") {
      return reply(200, "WygTV online backup. Use Settings > Manage app > Online backup in WygTV.", "text/plain");
    }
    const m = path.match(/^\/wygtv-backup\/([^/]+)$/);
    if (!m || !ID.test(m[1])) return reply(404, { error: "not found" });
    const key = "b:" + m[1];

    if (request.method === "GET" || request.method === "HEAD") {
      const { value, metadata } = await env.BACKUPS.getWithMetadata(key);
      if (value === null) return reply(404, { error: "no backup with that code" });
      const res = reply(200, value);
      if (metadata && metadata.saved) res.headers.set("x-saved", String(metadata.saved));
      return res;
    }

    if (request.method === "PUT" || request.method === "POST") {
      const size = Number(request.headers.get("content-length") || 0);
      if (size > MAX) return reply(413, { error: "backup too big" });
      const text = await request.text();
      if (text.length > MAX) return reply(413, { error: "backup too big" });
      let body;
      try { body = JSON.parse(text); } catch { return reply(400, { error: "not JSON" }); }
      if (!body || body.v !== 1 || typeof body.iv !== "string" || typeof body.data !== "string") {
        return reply(400, { error: "not a WygTV backup" });
      }
      const saved = Date.now();
      await env.BACKUPS.put(key, JSON.stringify({ v: 1, iv: body.iv, data: body.data }), { expirationTtl: KEEP, metadata: { saved } });
      return reply(200, { ok: true, saved });
    }

    if (request.method === "DELETE") {
      await env.BACKUPS.delete(key);
      return reply(200, { ok: true });
    }

    return reply(405, { error: "method not allowed" });
  },
};
