# WygTV Web

WygTV in a web browser, at **https://wyglaf01.github.io/WygTV-AndroidTV/app/** (served by GitHub Pages from `docs/app`).
It is WygDesktop's screens (`WygDesktop/src/renderer`) with `web/web-bridge.js` standing in for the desktop app's
main process, the same way WygTV-iOS and WygTV-Tizen work.

- `node WygWeb/scripts/build.mjs` rebuilds `docs/app` (plain Node 18+, nothing to install). The **WygTV Web**
  workflow (`.github/workflows/web.yml`) does this on every push to `app` and commits the result, so desktop
  screen changes reach the web version by themselves.
- `node WygWeb/test/smoke.mjs <media folder> [screenshots]` serves `docs/`, runs WygDesktop's pretend provider and a
  local copy of the relay, and tests the page in Chromium (needs Playwright). CI makes the test media with FFmpeg.
- `vendor/`: hls.js 1.5.20 and mpegts.js 1.8.0 (same versions and checksums as WygTV-iOS/WygTV-Tizen's lockfiles).
- `version.txt`: the version shown in Settings → About.

## What a browser can't do

| | WygTV Web |
|---|---|
| HLS, H.264 MPEG-TS, MP4 | Plays (hls.js, mpegts.js, the browser) |
| MPEG-2 video, AC-3 sound (antenna TV, some cable channels) | Can't: no FFmpeg. Message points to the app or VLC |
| HDHomeRun tuners | Can't: a secure page can't reach the home network |
| Providers without CORS, or `http://` addresses | Blocked by the browser, unless a **web relay** is set |
| Open in VLC | Copies the stream link |
| Backups | Download a `.json` file; restore by picking it |
| Settings, favorites, playlists | localStorage; guides and picked playlist files in IndexedDB |

`?demo` (e.g. `app/?demo`) adds the website's free demo playlist (`docs/demo.m3u`).

## Web relay

`relay/worker.js` is a Cloudflare Worker (free plan). `https://<relay>/<full address>` fetches the address and passes
it on with `Access-Control-Allow-Origin`; HLS playlists are rewritten so every segment also goes through it. GET/HEAD
only, private network addresses refused, only pages from `ALLOWED_ORIGINS` (the website and localhost) may use it.
Set it up: Cloudflare dashboard → Workers & Pages → Create → Hello World → paste `worker.js` → Deploy, then put the
`*.workers.dev` address in WygTV Web → Settings → Player → Web relay. Nobody's relay is built in: each person runs their own.
