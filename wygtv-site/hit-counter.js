// Wyglaf hit counter — drop into any Wyg site Worker.
// Counts page views and APK download clicks into the D1 database "wyglaf-stats".
//
// Never slows or breaks the page: it runs after the response and swallows errors.
// Stores no IP addresses or user data — only day, path, country and referrer host.

export function countHit(request, env, ctx, site, kind) {
  try {
    if (!env || !env.STATS || !ctx) return;
    if (request.method !== "GET") return;
    const url = new URL(request.url);
    const path = url.pathname;
    const k = kind || (/\.apk$/i.test(path) ? "apk" : "page");
    // Skip assets and bots so "page" means a real page view.
    if (k === "page") {
      if (/\.(css|js|mjs|map|png|jpe?g|gif|svg|webp|ico|woff2?|ttf|json|xml|txt)$/i.test(path)) return;
      const ua = request.headers.get("user-agent") || "";
      if (/bot|crawl|spider|slurp|preview|monitor|curl|wget|python|headless/i.test(ua)) return;
    }
    const day = new Date(Date.now() - 6 * 3600 * 1000).toISOString().slice(0, 10); // America/Chicago (CST)
    const country = (request.cf && request.cf.country) || "??";
    let referrer = "";
    try {
      const r = request.headers.get("referer");
      if (r) { const h = new URL(r).hostname; if (h !== url.hostname) referrer = h; }
    } catch (_) {}
    ctx.waitUntil(
      env.STATS.prepare(
        "INSERT INTO page_hits (day, site, path, kind, country, referrer, hits) VALUES (?1, ?2, ?3, ?4, ?5, ?6, 1) " +
        "ON CONFLICT (day, site, path, kind, country, referrer) DO UPDATE SET hits = hits + 1"
      ).bind(day, site, path.slice(0, 200), k, country, referrer).run().catch(() => {})
    );
  } catch (_) {}
}
