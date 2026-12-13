// wyglaf.com: static pages from public/ are served first; this only runs for paths that have no file.
//
// WygFreeTv's downloads and in-app update check live under wyglaf.com/wygfreetv/ but the files
// themselves come from the newest GitHub release of wyglaf01/WygFreeTv:
//   /wygfreetv/wygfreetv.apk  -> redirect to the newest wygfreetv.apk
//   /wygfreetv/version.json   -> the newest release's version.json (versionCode, versionName, sha256)

const LATEST = "https://github.com/wyglaf01/WygFreeTv/releases/latest/download/";

export default {
  async fetch(request, env) {
    const path = new URL(request.url).pathname;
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
    return env.ASSETS.fetch(request);
  },
};
