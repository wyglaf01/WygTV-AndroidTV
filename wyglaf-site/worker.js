// wyglaf.com: runs first for every request (run_worker_first) so page views can be counted, then serves
// the static pages from public/ unless the path is one of the WygFreeTv routes below.
//
// WygFreeTv's downloads and in-app update check live under wyglaf.com/wygfreetv/ but the files
// themselves come from the newest GitHub release of wyglaf01/WygFreeTv:
//   /wygfreetv/wygfreetv.apk  -> redirect to the newest wygfreetv.apk
//   /wygfreetv/version.json   -> the newest release's version.json (versionCode, versionName, sha256)

import { countHit } from "./hit-counter.js";

const LATEST = "https://github.com/wyglaf01/WygFreeTv/releases/latest/download/";

export default {
  async fetch(request, env, ctx) {
    const path = new URL(request.url).pathname;
    // Daily traffic report: count page views and APK download clicks in the wyglaf-stats database.
    countHit(request, env, ctx, path.startsWith("/wygfreetv/") ? "wygfreetv" : "wyglaf");
    if (path === "/wygfreetv/wygfreetv.apk" || path === "/wygfreetv/wygiptv.apk") {
      return Response.redirect(LATEST + "wygfreetv.apk", 302);
    }
    if (path === "/wygfreetv/version.json") {
      const upstream = await fetch(LATEST + "version.json", { redirect: "follow", cf: { cacheTtl: 0, cacheEverything: false } });
      if (!upstream.ok) return new Response("Not found", { status: 404 });
      return new Response(upstream.body, {
        headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store, no-cache, must-revalidate", "access-control-allow-origin": "*" },
      });
    }
    // Seasonal home-page portrait: the Christmas picture shows through Dec 26, 2026 (Central time),
    // then the page goes back to img/wyglaf.png on its own. Safe to delete this block afterwards.
    if ((path === "/" || path === "/index.html") && Date.now() < SEASONAL_UNTIL) {
      const res = await env.ASSETS.fetch(request);
      if (!(res.headers.get("content-type") || "").includes("text/html")) return res;
      const out = new HTMLRewriter()
        .on(".portrait img", { element(el) { el.setAttribute("src", SEASONAL_IMG); el.setAttribute("alt", "Wyglaf, Christmas 2026"); } })
        .transform(res);
      const headers = new Headers(out.headers);
      headers.set("cache-control", "no-cache");
      return new Response(out.body, { status: out.status, headers });
    }
    return env.ASSETS.fetch(request);
  },
};

// Midnight starting Dec 27, 2026 in Chicago (CST, UTC-6).
const SEASONAL_UNTIL = Date.parse("2026-12-27T06:00:00Z");
const SEASONAL_IMG = "img/wyglaf-christmas.webp";
