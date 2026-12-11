/*
 * WygTV web relay: a tiny Cloudflare Worker (free plan) that lets WygTV in a web browser reach playlists, guides
 * and streams that web pages can't read directly (no CORS permission, or http:// addresses on a secure page).
 *
 *   https://<your-relay>.workers.dev/<full address>   →   fetches <full address> and passes it on, with
 *                                                          Access-Control-Allow-Origin added
 *
 * HLS playlists (.m3u8) are rewritten so every segment and sub-playlist also goes through the relay.
 * Only GET and HEAD; only http(s) addresses; private network addresses are refused; only pages from ALLOWED_ORIGINS
 * may use it (so it is not an open relay for the whole internet).
 *
 * Set up: see WygWeb/README.md ("Web relay").
 */
const ALLOWED_ORIGINS = ['https://wyglaf01.github.io', 'http://localhost', 'http://127.0.0.1'];

function cors(origin) {
  return {
    'Access-Control-Allow-Origin': origin || '*',
    'Access-Control-Allow-Methods': 'GET, HEAD, OPTIONS',
    'Access-Control-Allow-Headers': 'Range, Content-Type',
    'Access-Control-Expose-Headers': 'Content-Length, Content-Range, Accept-Ranges, Content-Type',
    'Vary': 'Origin',
  };
}

const allowedOrigin = (o) => !o || ALLOWED_ORIGINS.some((a) => o === a || o.startsWith(a + ':'));
const privateHost = (h) => /^(localhost|127\.|10\.|192\.168\.|169\.254\.|172\.(1[6-9]|2\d|3[01])\.|\[?::1\]?$|0\.)/i.test(h);

/** Every address in an HLS playlist, made absolute and sent through the relay. */
export function rewriteM3u8(body, playlistUrl, relayBase) {
  const abs = (u) => relayBase + new URL(u, playlistUrl).href;
  return body.split(/\r?\n/).map((line) => {
    const t = line.trim();
    if (!t) return line;
    if (t.startsWith('#')) return line.replace(/URI="([^"]+)"/g, (_m, u) => 'URI="' + abs(u) + '"');
    return abs(t);
  }).join('\n');
}

export default {
  async fetch(request) {
    const origin = request.headers.get('Origin') || '';
    if (!allowedOrigin(origin)) return new Response('This relay only works for WygTV.', { status: 403 });
    if (request.method === 'OPTIONS') return new Response(null, { status: 204, headers: cors(origin) });
    if (request.method !== 'GET' && request.method !== 'HEAD') return new Response('Only GET', { status: 405, headers: cors(origin) });

    const self = new URL(request.url);
    // Everything after the first "/" is the address to fetch (the query string belongs to it).
    const raw = request.url.slice(self.origin.length + 1);
    let target;
    try { target = new URL(raw); } catch { return new Response('WygTV web relay. Use: ' + self.origin + '/https://example.com/playlist', { status: 400, headers: cors(origin) }); }
    if (!/^https?:$/.test(target.protocol) || (privateHost(target.hostname) && !globalThis.WYG_RELAY_ALLOW_LOCAL)) return new Response('Address not allowed', { status: 400, headers: cors(origin) });

    const headers = { 'User-Agent': 'WygTV/1.0', Accept: '*/*' };
    const range = request.headers.get('Range');
    if (range) headers.Range = range;
    let up;
    try { up = await fetch(target.href, { method: request.method, headers, redirect: 'follow' }); } catch (e) {
      return new Response('Could not reach ' + target.host, { status: 502, headers: cors(origin) });
    }
    const out = new Headers(cors(origin));
    for (const h of ['Content-Type', 'Content-Length', 'Content-Range', 'Accept-Ranges', 'Cache-Control', 'Last-Modified']) {
      const v = up.headers.get(h); if (v) out.set(h, v);
    }
    const type = up.headers.get('Content-Type') || '';
    const finalUrl = up.url || target.href;
    if (request.method === 'GET' && up.ok && (/mpegurl/i.test(type) || /\.m3u8(\?|$)/i.test(new URL(finalUrl).pathname))) {
      const body = await up.text();
      if (body.trimStart().startsWith('#EXTM3U') && /#EXT-X-/.test(body)) {
        out.delete('Content-Length');
        return new Response(rewriteM3u8(body, finalUrl, self.origin + '/'), { status: up.status, headers: out });
      }
      return new Response(body, { status: up.status, headers: out });
    }
    return new Response(up.body, { status: up.status, headers: out });
  },
};
