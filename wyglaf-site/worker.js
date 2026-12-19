// wyglaf.com: runs first for every request (run_worker_first) so page views can be counted, then serves
// the static pages from public/ unless the path is one of the WygFreeTv routes below.
//
// WygFreeTv's downloads and in-app update check live under wyglaf.com/wygfreetv/ but the files
// themselves come from the newest GitHub release of wyglaf01/WygFreeTv:
//   /wygfreetv/wygfreetv.apk  -> redirect to the newest wygfreetv.apk
//   /wygfreetv/version.json   -> the newest release's version.json (versionCode, versionName, sha256)

import { countHit } from "./hit-counter.js";
import { handleXtreamCheck } from "./xtream-check.js";

const LATEST = "https://github.com/wyglaf01/WygFreeTv/releases/latest/download/";

export default {
  async fetch(request, env, ctx) {
    const path = new URL(request.url).pathname;
    // Live Xtream account check for the web verifier (POST only, see xtream-check.js).
    if (path === "/api/xtream-check") return handleXtreamCheck(request, ctx);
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
    // Seasonal home-page portrait (see SEASONAL below). Outside every window the page shows
    // img/wyglaf.png as usual. Safe to delete this block after the last window ends.
    const season = (path === "/" || path === "/index.html") && SEASONAL.find((s) => Date.now() >= s.from && Date.now() < s.until);
    if (season) {
      const res = await env.ASSETS.fetch(request);
      if (!(res.headers.get("content-type") || "").includes("text/html")) return res;
      const out = new HTMLRewriter()
        .on(".portrait img", { element(el) { el.setAttribute("src", season.img); el.setAttribute("alt", season.alt); } })
        .transform(res);
      const headers = new Headers(out.headers);
      headers.set("cache-control", "no-cache");
      return new Response(out.body, { status: out.status, headers });
    }
    return env.ASSETS.fetch(request);
  },
};

// Times are midnight in Chicago (CST, UTC-6 = 06:00 UTC).
const SEASONAL = [
  // Christmas: now through Dec 25, 2026.
  { from: 0, until: Date.parse("2026-12-26T06:00:00Z"), img: "img/wyglaf-christmas.webp", alt: "Wyglaf, Christmas 2026" },
  // New Year: Dec 26, 2026 through Jan 1, 2027; back to the regular picture on Jan 2.
  { from: Date.parse("2026-12-26T06:00:00Z"), until: Date.parse("2027-01-02T06:00:00Z"), img: "img/wyglaf-newyear-2027.webp", alt: "Wyglaf, New Year 2027" },
];
