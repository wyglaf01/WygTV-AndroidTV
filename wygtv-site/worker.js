// WygTV's website on Wyglaf.com: https://wyglaf.com/wygtv/
//
// Shows the WygTV website (docs/ in this repo, published on GitHub Pages) at a wyglaf.com address, so the page
// always matches GitHub, and counts page views for the daily Wyglaf traffic report. Downloads still come from
// GitHub Releases.
//
//   /wygtv          -> redirect to /wygtv/ (so the page's relative links resolve under /wygtv/)
//   /wygtv/         -> docs/index.html
//   /wygtv/<file>   -> docs/<file>   (style.css, img/..., builds.html, app/, ...)

import { countHit } from "./hit-counter.js";

const ORIGIN = "https://wyglaf01.github.io/WygTV-AndroidTV/";

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    if (request.method !== "GET" && request.method !== "HEAD") return new Response("Method not allowed", { status: 405 });
    if (url.pathname === "/wygtv") return Response.redirect(url.origin + "/wygtv/" + url.search, 301);

    let rest = url.pathname.slice("/wygtv/".length);
    if (rest.includes("..")) return new Response("Not found", { status: 404 });

    const upstream = await fetch(ORIGIN + rest + url.search, { method: request.method, redirect: "manual", cf: { cacheTtl: 300, cacheEverything: true } });
    // GitHub Pages redirects folders without a slash (e.g. /app -> /app/); keep those under /wygtv/.
    if (upstream.status >= 300 && upstream.status < 400) {
      const loc = upstream.headers.get("location") || "";
      const fixed = loc.replace(/^https?:\/\/wyglaf01\.github\.io\/WygTV-AndroidTV\//, url.origin + "/wygtv/");
      return Response.redirect(fixed, upstream.status === 301 ? 301 : 302);
    }
    if (upstream.ok) countHit(request, env, ctx, "wygtv"); // count real pages only (skips assets/bots)
    const headers = new Headers(upstream.headers);
    for (const h of ["x-github-request-id", "x-fastly-request-id", "x-served-by", "x-cache", "x-cache-hits", "x-timer", "via", "set-cookie"]) headers.delete(h);
    headers.set("x-content-type-options", "nosniff");
    headers.set("referrer-policy", "strict-origin-when-cross-origin");
    if (upstream.status === 404) {
      return new Response("Not found. The WygTV website is at https://wyglaf.com/wygtv/", { status: 404, headers: { "content-type": "text/plain; charset=utf-8" } });
    }
    return new Response(upstream.body, { status: upstream.status, headers });
  },
};
