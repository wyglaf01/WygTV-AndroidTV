// WygTV Web self-test: node WygWeb/test/smoke.mjs <media folder> [screenshot folder]
// Serves docs/ on 127.0.0.1:8790, starts WygDesktop's pretend provider (test/mock-server.js) and a local copy of the
// web relay, then drives the page in Chromium (Playwright): adds the provider, plays an HLS channel, checks that an
// MPEG-2 channel shows the browser message, opens the guide, Movies and Settings, and plays through the relay.
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { createRequire } from 'node:module';
import relay from '../relay/worker.js';

const require = createRequire(import.meta.url);
const { chromium } = require('playwright');
const here = path.dirname(fileURLToPath(import.meta.url));
const repo = path.join(here, '..', '..');
const media = process.argv[2] || path.join(repo, 'WygDesktop', 'test', 'media');
const shots = process.argv[3] || '';
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const TYPES = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.png': 'image/png', '.jpg': 'image/jpeg', '.svg': 'image/svg+xml', '.json': 'application/json', '.m3u': 'audio/x-mpegurl' };
const site = http.createServer((req, res) => {
  let p = decodeURIComponent(new URL(req.url, 'http://x').pathname).replace(/^\/WygTV-AndroidTV/, '');
  if (p.endsWith('/')) p += 'index.html';
  const f = path.join(repo, 'docs', path.normalize(p));
  if (!f.startsWith(path.join(repo, 'docs')) || !fs.existsSync(f)) { res.writeHead(404); return res.end(); }
  res.writeHead(200, { 'Content-Type': TYPES[path.extname(f)] || 'application/octet-stream' });
  fs.createReadStream(f).pipe(res);
}).listen(8790, '127.0.0.1');

// The relay, run in Node the way Cloudflare runs it (allowed to reach the pretend provider on 127.0.0.1).
globalThis.WYG_RELAY_ALLOW_LOCAL = true;
const relaySrv = http.createServer(async (req, res) => {
  const r = await relay.fetch(new Request('http://127.0.0.1:8791' + req.url, { method: req.method, headers: req.headers }));
  res.writeHead(r.status, Object.fromEntries(r.headers));
  if (r.body) for await (const c of r.body) res.write(c);
  res.end();
}).listen(8791, '127.0.0.1');

const mock = spawn(process.execPath, [path.join(repo, 'WygDesktop', 'test', 'mock-server.js'), '8765', media], { stdio: 'inherit' });
await sleep(800);

const out = { ok: false };
// Plain Chromium has no H.264/AAC decoders; CI uses Google Chrome (WYG_BROWSER_CHANNEL=chrome), as real visitors do.
const browser = await chromium.launch(process.env.WYG_BROWSER_CHANNEL ? { channel: process.env.WYG_BROWSER_CHANNEL } : {});
try {
  const page = await browser.newPage({ viewport: { width: 1600, height: 900 } });
  const errors = [];
  let relayed = 0;
  page.on('request', (r) => { if (r.url().startsWith('http://127.0.0.1:8791/') && /\.ts(\?|$)/.test(r.url())) relayed++; });
  page.on('pageerror', (e) => errors.push(String(e)));
  page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
  const shot = async (name) => { if (shots) { fs.mkdirSync(shots, { recursive: true }); await page.screenshot({ path: path.join(shots, name + '.png') }); } };

  await page.goto('http://127.0.0.1:8790/WygTV-AndroidTV/app/');
  await page.waitForFunction(() => window.W && W.home);
  out.platform = await page.evaluate(() => W.api.platform);
  await shot('home-empty');

  const setup = async (relayUrl) => page.evaluate(async (relayUrl) => {
    W.settings.playlists = [{ id: 'smoke', type: 'xtream', name: 'Smoke test', host: 'http://127.0.0.1:8765', user: 'demo', pass: 'demo' }];
    W.settings.webRelay = relayUrl; W.saveSettings();
    await W.data.loadAll();
    return { channels: W.data.allChannels().length, error: (W.data.lists.get('smoke') || {}).error || '' };
  }, relayUrl);
  const play = async (key, wait, expectMsg) => page.evaluate(async ({ key, wait, expectMsg }) => {
    const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
    W.player.playChannel(W.data.channel(key), { full: true });
    const t0 = Date.now();
    while (Date.now() - t0 < wait) {
      await sleep(400);
      const v = document.querySelector('#player video');
      const msg = document.querySelector('.player-msg:not([hidden])');
      if (expectMsg && msg && /browser|WygTV app/.test(msg.textContent)) return { msg: msg.textContent };
      if (!expectMsg && v && v.currentTime > 3) return { played: v.currentTime, w: v.videoWidth, src: v.currentSrc.slice(0, 60) };
    }
    const v = document.querySelector('#player video');
    return { played: v ? v.currentTime : 0, msg: (document.querySelector('.player-msg') || {}).textContent || '' };
  }, { key, wait, expectMsg });

  Object.assign(out, await setup(''));
  await page.evaluate(() => { W.home(); });
  await sleep(1500); await shot('home');
  out.hls = await play('smoke|100', 30000);
  await shot('player');
  await page.evaluate(() => W.player.stop());
  out.mpeg2 = await play('smoke|104', 30000, true);
  await shot('mpeg2-message');
  await page.evaluate(() => W.player.stop());
  await page.evaluate(() => W.guide.ensureAll());
  out.guideChannels = await page.evaluate(async () => Object.values(await W.guide.get(W.data.allChannels())).filter((l) => l.length).length);
  await page.evaluate(() => W.go('live')); await sleep(2500); await shot('live');
  await page.evaluate(() => W.go('guide')); await sleep(2500); await shot('guide');
  await page.evaluate(async () => { await W.data.loadAllVod('vod'); W.go('vod', { kind: 'vod' }); }); await sleep(2500); await shot('movies');
  out.movies = await page.evaluate(() => W.data.vodItems('vod').length);
  await page.evaluate(() => W.go('settings', { section: 'player' })); await sleep(1200); await shot('settings-player');

  // The same provider through the relay (playlist, guide and HLS segments all via 127.0.0.1:8791).
  await page.evaluate(() => W.player.stop());
  out.relay = await setup('http://127.0.0.1:8791');
  out.relayHls = await play('smoke|100', 30000);
  out.relayedVideoRequests = relayed;
  out.errors = errors.filter((e) => !/favicon|Failed to load resource/.test(e)).slice(0, 8);
  out.ok = out.platform === 'web' && out.channels > 0 && out.hls.played > 3 && /browser|app/.test(out.mpeg2.msg || '') && out.guideChannels > 0 && out.movies > 0
    && out.relay.channels > 0 && out.relayHls.played > 3 && relayed > 0;
} catch (e) { out.error = String(e && e.stack || e); }
console.log('WYG-SMOKE ' + JSON.stringify(out, null, 1));
await browser.close(); mock.kill(); site.close(); relaySrv.close();
process.exit(out.ok ? 0 : 1);
