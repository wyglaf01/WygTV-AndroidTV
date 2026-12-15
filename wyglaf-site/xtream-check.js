// WygVerify relay: POST /api/xtream-check  {server, username, password}
// Lets the web verifier (wyglaf.com/base64/verifier) do a live Xtream account check from the browser,
// which can't call provider servers directly (CORS / mixed content).
//
// Deliberately NOT an open proxy:
//   - POST + JSON only, Origin must be wyglaf.com / www.wyglaf.com, body <= 2 KB
//   - only ever requests  <server origin>/player_api.php?username=..&password=..  (GET, no redirects)
//   - http/https only; private, loopback, link-local, reserved and Cloudflare-internal hosts are refused
//   - 8 s timeout, 256 KB response cap, 60 requests/min per IP
//   - answers with only the account fields the verifier shows; credentials are never logged or stored
//     (no console output, no database writes, not echoed back).

const ALLOWED_ORIGINS = ["https://wyglaf.com", "https://www.wyglaf.com"];
const MAX_BODY = 2048;
const MAX_RESPONSE = 256 * 1024;
const TIMEOUT_MS = 8000;
const RATE_LIMIT = 60; // per IP per minute
const BLOCKED_PORTS = new Set([22, 23, 25, 53, 110, 143, 445, 465, 587, 993, 995, 3306, 5432, 6379, 11211]);
const BLOCKED_SUFFIXES = [
  "localhost", "local", "internal", "intranet", "lan", "home", "corp", "private", "arpa", "invalid", "test", "example",
  "wyglaf.com", "workers.dev", "pages.dev", "cloudflare.com", "cloudflare-dns.com", "cloudflare.net", "cloudflareinsights.com",
  "trycloudflare.com", "cloudflareworkers.com",
];

function corsHeaders(origin) {
  const h = {
    "vary": "Origin",
    "cache-control": "no-store",
    "x-content-type-options": "nosniff",
  };
  if (origin && ALLOWED_ORIGINS.includes(origin)) {
    h["access-control-allow-origin"] = origin;
    h["access-control-allow-methods"] = "POST, OPTIONS";
    h["access-control-allow-headers"] = "content-type";
    h["access-control-max-age"] = "600";
  }
  return h;
}

function reply(status, body, origin) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", ...corsHeaders(origin) },
  });
}

function ipv4Blocked(host) {
  const m = host.match(/^(\d+)\.(\d+)\.(\d+)\.(\d+)$/);
  if (!m) return false;
  const [a, b, c] = [Number(m[1]), Number(m[2]), Number(m[3])];
  return (
    a === 0 || a === 10 || a === 127 ||
    (a === 100 && b >= 64 && b <= 127) ||        // CGNAT
    (a === 169 && b === 254) ||                   // link-local / metadata
    (a === 172 && b >= 16 && b <= 31) ||
    (a === 192 && b === 0 && (c === 0 || c === 2)) ||
    (a === 192 && b === 168) ||
    (a === 198 && (b === 18 || b === 19)) ||
    (a === 198 && b === 51 && c === 100) ||
    (a === 203 && b === 0 && c === 113) ||
    a >= 224                                      // multicast, reserved, broadcast
  );
}

// Returns an error string if the hostname must not be contacted, otherwise "".
function hostProblem(hostname) {
  const host = hostname.toLowerCase().replace(/\.$/, "");
  if (!host) return "bad_server";
  if (host.startsWith("[")) return "private_host"; // IPv6 literals: refused outright (no public Xtream panel needs one)
  if (/^[0-9.]+$/.test(host)) {
    if (!/^\d+\.\d+\.\d+\.\d+$/.test(host)) return "bad_server";
    return ipv4Blocked(host) ? "private_host" : "";
  }
  if (!host.includes(".")) return "private_host"; // single-label names resolve on internal networks
  if (!/^[a-z0-9.-]+$/.test(host)) return "bad_server"; // punycode only
  for (const s of BLOCKED_SUFFIXES) if (host === s || host.endsWith("." + s)) return "private_host";
  return "";
}

async function rateLimited(request, ctx) {
  try {
    const ip = request.headers.get("cf-connecting-ip") || "unknown";
    const minute = Math.floor(Date.now() / 60000);
    const key = new Request("https://wyglaf.com/__ratelimit/xtream/" + encodeURIComponent(ip) + "/" + minute);
    const cache = caches.default;
    const hit = await cache.match(key);
    const count = hit ? Number(await hit.text()) || 0 : 0;
    if (count >= RATE_LIMIT) return true;
    ctx.waitUntil(cache.put(key, new Response(String(count + 1), { headers: { "cache-control": "max-age=70" } })));
  } catch (_) {}
  return false;
}

async function readCapped(response) {
  const reader = response.body.getReader();
  const chunks = [];
  let size = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.byteLength;
    if (size > MAX_RESPONSE) { await reader.cancel(); return null; }
    chunks.push(value);
  }
  const all = new Uint8Array(size);
  let off = 0;
  for (const c of chunks) { all.set(c, off); off += c.byteLength; }
  return new TextDecoder().decode(all);
}

const str = (v, max = 64) => (typeof v === "string" || typeof v === "number" ? String(v).slice(0, max) : null);

export async function handleXtreamCheck(request, ctx) {
  const origin = request.headers.get("origin") || "";
  if (request.method === "OPTIONS") {
    return new Response(null, { status: ALLOWED_ORIGINS.includes(origin) ? 204 : 403, headers: corsHeaders(origin) });
  }
  if (request.method !== "POST") return reply(405, { ok: false, error: "method_not_allowed" }, origin);
  if (!ALLOWED_ORIGINS.includes(origin)) return reply(403, { ok: false, error: "forbidden_origin" }, origin);
  if (!(request.headers.get("content-type") || "").toLowerCase().includes("application/json")) {
    return reply(415, { ok: false, error: "json_required" }, origin);
  }
  if (Number(request.headers.get("content-length") || 0) > MAX_BODY) return reply(413, { ok: false, error: "too_large" }, origin);

  let body;
  try {
    const text = await request.text();
    if (text.length > MAX_BODY) return reply(413, { ok: false, error: "too_large" }, origin);
    body = JSON.parse(text);
  } catch (_) {
    return reply(400, { ok: false, error: "bad_json" }, origin);
  }
  const { server, username, password } = body || {};
  if (typeof server !== "string" || typeof username !== "string" || typeof password !== "string" ||
      !username || !password || username.length > 128 || password.length > 128 || server.length > 300) {
    return reply(400, { ok: false, error: "bad_request" }, origin);
  }

  let target;
  try {
    const u = new URL(server);
    if (u.protocol !== "http:" && u.protocol !== "https:") return reply(400, { ok: false, error: "bad_server" }, origin);
    const port = u.port ? Number(u.port) : (u.protocol === "https:" ? 443 : 80);
    if (BLOCKED_PORTS.has(port)) return reply(400, { ok: false, error: "private_host" }, origin);
    const problem = hostProblem(u.hostname);
    if (problem) return reply(400, { ok: false, error: problem }, origin);
    // Only the origin is used: any path, query or userinfo on the pasted link is dropped.
    target = u.origin + "/player_api.php?username=" + encodeURIComponent(username) + "&password=" + encodeURIComponent(password);
  } catch (_) {
    return reply(400, { ok: false, error: "bad_server" }, origin);
  }

  if (await rateLimited(request, ctx)) return reply(429, { ok: false, error: "rate_limited" }, origin);

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), TIMEOUT_MS);
  try {
    const res = await fetch(target, {
      method: "GET",
      redirect: "manual",
      signal: controller.signal,
      headers: { "user-agent": "WygVerify/1.5", "accept": "application/json" },
      cf: { cacheTtl: 0, cacheEverything: false },
    });
    if (res.status >= 300 && res.status < 400) return reply(200, { ok: false, error: "redirected" }, origin);
    if (res.status === 401 || res.status === 403) return reply(200, { ok: false, error: "server_refused", status: res.status }, origin);
    if (res.status >= 520 && res.status <= 530) return reply(200, { ok: false, error: "unreachable" }, origin); // Cloudflare could not reach the host (DNS failure, refused, etc.)
    if (!res.ok) return reply(200, { ok: false, error: "server_error", status: res.status }, origin);
    const text = await readCapped(res);
    if (text === null) return reply(200, { ok: false, error: "response_too_large" }, origin);
    let data;
    try { data = JSON.parse(text); } catch (_) { return reply(200, { ok: false, error: "not_xtream" }, origin); }
    const ui = data && data.user_info;
    if (!ui || typeof ui !== "object" || Array.isArray(ui)) return reply(200, { ok: false, error: "not_xtream" }, origin);
    const si = data.server_info && typeof data.server_info === "object" ? data.server_info : {};
    return reply(200, {
      ok: true,
      user_info: {
        auth: ui.auth === undefined ? null : ui.auth,
        status: str(ui.status, 32),
        exp_date: str(ui.exp_date, 20),
        is_trial: str(ui.is_trial, 4),
        active_cons: str(ui.active_cons, 8),
        max_connections: str(ui.max_connections, 8),
        created_at: str(ui.created_at, 20),
      },
      server_info: { time_now: str(si.time_now, 32), timezone: str(si.timezone, 64) },
    }, origin);
  } catch (e) {
    return reply(200, { ok: false, error: e && e.name === "AbortError" ? "timeout" : "unreachable" }, origin);
  } finally {
    clearTimeout(timer);
  }
}
