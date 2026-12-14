// WygOTA's page on Wyglaf.com: https://wyglaf.com/wygota/
//
// Shows docs/wygota.html (and the images, styles and pages it links to) from the WygTV website on GitHub Pages,
// so the WygOTA page lives at a wyglaf.com address while the page itself is edited in docs/ like the rest of
// the site. Downloads still come from GitHub Releases.
//
//   /wygota          -> redirect to /wygota/ (so the page's relative links resolve under /wygota/)
//   /wygota/         -> docs/wygota.html
//   /wygota/<file>   -> docs/<file>   (style.css, img/..., privacy-wygota.html, ...)

import { countHit } from "./hit-counter.js";

const ORIGIN = "https://wyglaf01.github.io/WygTV-AndroidTV/";

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    // Daily traffic report: count page views in the wyglaf-stats database.
    countHit(request, env, ctx, "wygota");
    if (request.method !== "GET" && request.method !== "HEAD") return new Response("Method not allowed", { status: 405 });
    if (url.pathname === "/wygota") return Response.redirect(url.origin + "/wygota/" + url.search, 301);

    let rest = url.pathname.slice("/wygota/".length);
    if (rest === "" || rest === "index.html") rest = "wygota.html";
    if (rest.includes("..")) return new Response("Not found", { status: 404 });

    const upstream = await fetch(ORIGIN + rest, { method: request.method, cf: { cacheTtl: 300, cacheEverything: true } });
    const headers = new Headers(upstream.headers);
    for (const h of ["x-github-request-id", "x-fastly-request-id", "x-served-by", "x-cache", "x-cache-hits", "x-timer", "via", "set-cookie"]) headers.delete(h);
    headers.set("x-content-type-options", "nosniff");
    headers.set("referrer-policy", "strict-origin-when-cross-origin");
    if (upstream.status === 404) {
      return new Response("Not found. The WygOTA page is at https://wyglaf.com/wygota/", { status: 404, headers: { "content-type": "text/plain; charset=utf-8" } });
    }
    return new Response(upstream.body, { status: upstream.status, headers });
  },
};
