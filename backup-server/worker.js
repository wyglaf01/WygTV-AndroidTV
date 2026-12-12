// WygTV online backup service: https://wyglaf.com/tvbackup/<id>
//
// The app encrypts every backup on the TV with the backup code (AES-256-GCM, key made from the code with PBKDF2)
// and stores it under <id> = SHA-256 of the code. The code itself never reaches this server, so whoever runs it
// (or reads the KV store) only sees scrambled bytes. Anyone with the code can restore and back up again.
//
//   GET    /tvbackup/<id>   the encrypted backup (404 when none)
//   PUT    /tvbackup/<id>   save or replace it (JSON {"v":1,"iv":"…","data":"…"}, at most 4 MB)
//   DELETE /tvbackup/<id>   remove it
//
// Owner page: https://wyglaf.com/tvbackup/admin lists every backup (name, size, last saved) with Delete. Its API
// needs the ADMIN_KEY worker secret (set from the BACKUP_ADMIN_KEY repo secret by the deploy workflow):
//   GET    /tvbackup/admin/list        all backups          (header Authorization: Bearer <key>)
//   DELETE /tvbackup/admin/<id>        remove one
// The only readable things the server keeps are the backup's name, its size and when it was saved.
//
// Also: GET /wyglaf.m3u returns Eddie's channel list, fetched from the website copy (docs/wyglaf.m3u), cached 5 min,
// so editing that file is all it takes to update it.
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

const PLAYLIST = "https://wyglaf01.github.io/WygTV-AndroidTV/wyglaf.m3u";

async function playlist() {
  const res = await fetch(PLAYLIST, { cf: { cacheTtl: 300, cacheEverything: true } });
  if (!res.ok) return reply(502, "Playlist not available right now.", "text/plain");
  return new Response(res.body, {
    headers: { "content-type": "audio/x-mpegurl; charset=utf-8", "cache-control": "public, max-age=300", "access-control-allow-origin": "*" },
  });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, "");
    if (path === "/wyglaf.m3u") return playlist();
    if (path === "/tvbackup" || path === "") {
      return reply(200, "WygTV online backup. Use Settings > Manage app > Online backup in WygTV.", "text/plain");
    }
    if (path === "/tvbackup/admin") return new Response(ADMIN_PAGE, { headers: PAGE_HEADERS });
    if (path.startsWith("/tvbackup/admin/")) return admin(request, env, path.slice("/tvbackup/admin/".length));

    const m = path.match(/^\/tvbackup\/([^/]+)$/);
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
      const value = JSON.stringify({ v: 1, iv: body.iv, data: body.data });
      const name = typeof body.name === "string" ? body.name.slice(0, 60) : "";
      await env.BACKUPS.put(key, value, { expirationTtl: KEEP, metadata: { saved, size: value.length, name } });
      return reply(200, { ok: true, saved });
    }

    if (request.method === "DELETE") {
      await env.BACKUPS.delete(key);
      return reply(200, { ok: true });
    }

    return reply(405, { error: "method not allowed" });
  },
};

// ------------------------------------------------------------------ owner page

async function sameText(a, b) {
  const enc = new TextEncoder();
  const [x, y] = await Promise.all([crypto.subtle.digest("SHA-256", enc.encode(a)), crypto.subtle.digest("SHA-256", enc.encode(b))]);
  const p = new Uint8Array(x), q = new Uint8Array(y);
  let diff = 0;
  for (let i = 0; i < p.length; i++) diff |= p[i] ^ q[i];
  return diff === 0;
}

async function admin(request, env, rest) {
  if (!env.ADMIN_KEY) return reply(503, { error: "The owner key isn't set up yet (repo secret BACKUP_ADMIN_KEY)." });
  const auth = request.headers.get("authorization") || "";
  const given = auth.startsWith("Bearer ") ? auth.slice(7) : "";
  if (!given || !(await sameText(given, env.ADMIN_KEY))) return reply(401, { error: "wrong owner key" });

  if (rest === "list" && request.method === "GET") {
    const items = [];
    let cursor;
    do {
      const page = await env.BACKUPS.list({ prefix: "b:", cursor });
      for (const k of page.keys) {
        const md = k.metadata || {};
        items.push({ id: k.name.slice(2), name: md.name || "", size: md.size || 0, saved: md.saved || 0, expires: k.expiration ? k.expiration * 1000 : 0 });
      }
      cursor = page.list_complete ? undefined : page.cursor;
    } while (cursor);
    items.sort((a, b) => b.saved - a.saved);
    return reply(200, { backups: items });
  }
  if (ID.test(rest) && request.method === "DELETE") {
    await env.BACKUPS.delete("b:" + rest);
    return reply(200, { ok: true });
  }
  return reply(404, { error: "not found" });
}

const PAGE_HEADERS = {
  "content-type": "text/html; charset=utf-8",
  "cache-control": "no-store",
  "x-content-type-options": "nosniff",
  "x-frame-options": "DENY",
  "referrer-policy": "no-referrer",
  "content-security-policy": "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'",
};

const ADMIN_PAGE = `<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex"><title>WygTV online backups</title>
<style>
body{font-family:system-ui,sans-serif;background:#14161b;color:#e8e6e1;margin:0;padding:24px;max-width:900px}
h1{font-size:22px;color:#d6a75c;margin:0 0 6px}p{color:#a9a69f}
input{font:inherit;padding:10px;border-radius:8px;border:1px solid #555;background:#1e2128;color:inherit;width:260px}
button{font:inherit;padding:9px 16px;border-radius:8px;border:0;background:#d6a75c;color:#14161b;font-weight:600;cursor:pointer}
button.del{background:#b84a3f;color:#fff;padding:6px 12px}
table{border-collapse:collapse;width:100%;margin-top:18px}td,th{padding:10px 8px;border-bottom:1px solid #2c3039;text-align:left}
th{color:#a9a69f;font-weight:500;font-size:14px}.id{font-family:monospace;color:#7d7a74;font-size:13px}#msg{margin-top:12px}
</style></head><body>
<h1>WygTV online backups</h1>
<p>Only for the owner of wyglaf.com. Backups stay locked with their codes; you see the name each TV gave, the size and when it was last saved.</p>
<form id="f"><input id="key" type="password" placeholder="Owner key" autocomplete="current-password"> <button>Show backups</button></form>
<div id="msg"></div>
<table id="t" hidden><thead><tr><th>Name</th><th>Last saved</th><th>Size</th><th>ID</th><th></th></tr></thead><tbody></tbody></table>
<script>
const $ = (s) => document.querySelector(s);
const key = () => localStorage.getItem("wygtv-owner-key") || "";
$("#key").value = key();
function say(t){ $("#msg").textContent = t; }
async function call(method, path){
  const r = await fetch("/tvbackup/admin/" + path, { method, headers: { authorization: "Bearer " + key() } });
  const j = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(j.error || ("error " + r.status));
  return j;
}
function size(n){ return n > 1048576 ? (n/1048576).toFixed(1) + " MB" : Math.max(1, Math.round(n/1024)) + " KB"; }
async function load(){
  say("Loading…");
  try {
    const { backups } = await call("GET", "list");
    const body = $("#t tbody"); body.textContent = "";
    for (const b of backups) {
      const tr = document.createElement("tr");
      const cells = [b.name || "(no name)", b.saved ? new Date(b.saved).toLocaleString() : "?", b.size ? size(b.size) : "?", b.id.slice(0, 10) + "…"];
      cells.forEach((v, i) => { const td = document.createElement("td"); td.textContent = v; if (i === 3) td.className = "id"; tr.appendChild(td); });
      const td = document.createElement("td"); const btn = document.createElement("button");
      btn.className = "del"; btn.textContent = "Delete";
      btn.onclick = async () => {
        if (!confirm("Delete the backup “" + (b.name || b.id.slice(0, 10)) + "”? Its code stops working for everyone. This can't be undone.")) return;
        try { await call("DELETE", b.id); load(); } catch (e) { say(e.message); }
      };
      td.appendChild(btn); tr.appendChild(td); body.appendChild(tr);
    }
    $("#t").hidden = backups.length === 0;
    say(backups.length + (backups.length === 1 ? " backup" : " backups"));
  } catch (e) { $("#t").hidden = true; say(e.message); }
}
$("#f").onsubmit = (e) => { e.preventDefault(); localStorage.setItem("wygtv-owner-key", $("#key").value.trim()); load(); };
if (key()) load();
</script></body></html>`;
