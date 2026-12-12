'use strict';
/*
 * WygTV Web: stands in for WygDesktop's main process (src/preload.js + src/main/*.js) so the same screens run in
 * a web browser, the way WygTV-iOS/web/ios-bridge.js and WygTV-Tizen/web/tizen-bridge.js do on iPad and Samsung TVs.
 * Built into docs/app/ (served by GitHub Pages) by WygWeb/scripts/build.mjs.
 *
 * What a browser can't do, and what happens instead:
 *  - No FFmpeg: HLS and H.264 MPEG-TS play (hls.js, mpegts.js); MPEG-2 / AC-3 (antenna TV) and odd files can't.
 *  - Web pages may only read servers that allow it (CORS), and a secure (https://) page may not load http:// links.
 *    Many playlist services allow neither, so Settings → Player → Web relay can send everything through a relay
 *    (WygWeb/relay/worker.js, a free Cloudflare Worker) that adds the permission.
 *  - No local network from a secure page, so HDHomeRun tuners can't be reached: Antenna TV needs the apps.
 *  - No files on disk: backups download as a file and are restored by picking it; playlist files are kept in the browser.
 *  - Browsers choose their own user agent.
 * Everything else (playlists, favorites, settings) is kept in this browser's storage (localStorage + IndexedDB).
 */
(function () {
  const req = window.__wygRequire;
  const BRAND = 'WygTV';
  const VERSION = '@VERSION@';
  const SECURE = location.protocol === 'https:';

  // ------------------------------------------------------------------ phones and small tablets: the TV-style layout needs ~1000 px
  (function viewport() {
    const long = Math.max(screen.width, screen.height);
    const m = document.querySelector('meta[name=viewport]');
    if (m && long < 1000) m.content = 'width=1000';
  })();

  // ------------------------------------------------------------------ the relay (optional, set in Settings → Player)
  const relayBase = () => {
    let r = '';
    try { r = (JSON.parse(localStorage.getItem('wyg.settings') || '{}').webRelay || '').trim(); } catch (e) { }
    return r ? r.replace(/\/*$/, '/') : '';
  };
  const viaRelay = (url) => { const r = relayBase(); return r && !url.startsWith(r) ? r + url : url; };
  /** Servers known to let web pages read them: never sent through the relay. */
  const FRIENDLY = /^https:\/\/([a-z0-9-]+\.)*(omdbapi\.com|themoviedb\.org|github\.io|githubusercontent\.com|hdhomerun\.com|epg\.pw)\//i;
  const sameSite = (url) => url.startsWith(location.origin + '/');
  /** Blocked before it is even tried: an http:// link on a secure page. */
  const mixed = (url) => SECURE && /^http:\/\//i.test(url) && !/^http:\/\/(127\.0\.0\.1|localhost)[:/]/i.test(url);

  function whyBlocked(url) {
    const server = new URL(url).origin;
    if (relayBase()) return 'Could not reach ' + server + ' through the web relay. Check the relay address in Settings → Player, and that the server is online.';
    if (mixed(url)) return server + ' is an http:// address, which web browsers don’t allow from a secure page. Use an https:// link if your provider has one, or set a web relay in Settings → Player, or use the WygTV app.';
    return 'Could not read ' + server + ' from this web page. The server may be offline, or it doesn’t allow web pages to read it. Set a web relay in Settings → Player, or use the WygTV app.';
  }

  // ------------------------------------------------------------------ web requests
  async function request(url, timeout) {
    if (!/^https?:\/\//i.test(url)) throw new Error('Only http:// or https:// links work.');
    const tries = [];
    const relay = relayBase();
    if (relay && !FRIENDLY.test(url) && !sameSite(url)) tries.push(viaRelay(url));
    else {
      if (!mixed(url)) tries.push(url);
      if (relay) tries.push(viaRelay(url));
    }
    if (!tries.length) throw new Error(whyBlocked(url));
    let lastErr = null;
    for (const u of tries) {
      const ac = new AbortController();
      const timer = setTimeout(() => ac.abort(), timeout);
      try {
        const r = await fetch(u, { signal: ac.signal, credentials: 'omit', cache: 'no-store', referrerPolicy: 'no-referrer' });
        if (!r.ok) throw Object.assign(new Error(`HTTP ${r.status} from ${new URL(url).host}`), { http: true });
        return r;
      } catch (e) {
        if (e && e.http) throw e;
        lastErr = e && e.name === 'AbortError' ? new Error(new URL(url).origin + ' took too long to answer. Check the address and try again.') : e;
      } finally { clearTimeout(timer); }
    }
    throw lastErr && /took too long/.test(lastErr.message) ? lastErr : new Error(whyBlocked(url));
  }

  const isGzip = (b) => b.length > 2 && b[0] === 0x1f && b[1] === 0x8b;
  /** The response as a stream of text, un-gzipping on the fly when it is gzip (guides are often .xml.gz). */
  async function streamText(url, timeout, onText) {
    const r = await request(url, timeout);
    const reader = r.body.getReader();
    const first = await reader.read();
    const head = first.value || new Uint8Array(0);
    const rest = new ReadableStream({
      start(c) { if (head.length) c.enqueue(head); if (first.done) c.close(); },
      async pull(c) { const { done, value } = await reader.read(); if (done) c.close(); else c.enqueue(value); },
      cancel() { reader.cancel(); },
    });
    // Browsers usually un-gzip by themselves (Content-Encoding); a real .gz file still starts with 1f 8b.
    const s = isGzip(head) ? rest.pipeThrough(new DecompressionStream('gzip')) : rest;
    const rd = s.pipeThrough(new TextDecoderStream()).getReader();
    for (;;) { const { done, value } = await rd.read(); if (done) return; if (value) onText(value); }
  }
  async function text(url, timeout = 60000) { let out = ''; await streamText(url, timeout, (t) => { out += t; }); return out; }
  async function json(url, timeout) {
    const t = await text(url, timeout);
    try { return JSON.parse(t); } catch (e) { throw new Error('The server did not answer with JSON (' + t.slice(0, 80).replace(/\s+/g, ' ') + '…)'); }
  }

  // The desktop modules (m3u.js, xmltv.js, hdhr.js) are reused as they are; this is their "./net".
  window.__wygNet = { text: (url, o = {}) => text(url, o.timeout), json: (url, o = {}) => json(url, o.timeout), setUserAgent: () => { }, getUserAgent: () => navigator.userAgent };
  const m3u = req('./m3u'), xmltv = req('./xmltv');

  // ------------------------------------------------------------------ IndexedDB: guides and picked playlist files
  let dbOpen = null;
  function db() {
    if (!dbOpen) {
      dbOpen = new Promise((resolve, reject) => {
        const r = indexedDB.open('wygtv-web', 1);
        r.onupgradeneeded = () => { r.result.createObjectStore('guides', { keyPath: 'url' }); r.result.createObjectStore('files', { keyPath: 'path' }); };
        r.onsuccess = () => resolve(r.result);
        r.onerror = () => reject(r.error);
      });
      dbOpen.catch(() => { dbOpen = null; });
    }
    return dbOpen;
  }
  async function store(name, mode, fn) {
    const d = await db();
    return new Promise((resolve, reject) => {
      const t = d.transaction(name, mode);
      const q = fn(t.objectStore(name));
      t.oncomplete = () => resolve(q ? q.result : undefined);
      t.onerror = () => reject(t.error);
      t.onabort = () => reject(t.error || new Error('The browser refused to save it'));
    });
  }

  // ------------------------------------------------------------------ TV guides (same rules as src/main/epg.js)
  const MAX_AGE = 12 * 3600e3;
  const guides = new Map();
  store('guides', 'readwrite', (s) => {
    const c = s.openCursor();
    c.onsuccess = () => { const cur = c.result; if (!cur) return; if (Date.now() - cur.value.loadedAt > 3 * 24 * 3600e3) cur.delete(); cur.continue(); };
  }).catch(() => { });
  async function loadGuide(url, force) {
    let g = guides.get(url);
    if (!g) { g = {}; guides.set(url, g); }
    if (g.loading) return g.loading;
    if (!force && g.data && Date.now() - g.loadedAt < MAX_AGE) return;
    g.loading = (async () => {
      try {
        if (url.startsWith('hdhr:')) throw new Error('Antenna TV guides need the WygTV app');
        if (!force && !g.data) {
          try {
            const saved = await store('guides', 'readonly', (s) => s.get(url));
            if (saved && Date.now() - saved.loadedAt < MAX_AGE) { g.data = saved.data; g.loadedAt = saved.loadedAt; g.byName = null; g.error = ''; return; }
          } catch (e) { /* storage unavailable: download it */ }
        }
        const p = new xmltv.Parser();
        await streamText(url, 180000, (t) => p.push(t));
        const data = p.finish();
        g.data = data; g.loadedAt = Date.now(); g.byName = null; g.error = '';
        store('guides', 'readwrite', (s) => s.put({ url, loadedAt: g.loadedAt, data })).catch(() => { });
      } catch (e) { g.error = String(e.message || e); throw e; } finally { g.loading = null; }
    })();
    return g.loading;
  }
  function guideStatus() {
    const out = {};
    guides.forEach((g, url) => { out[url] = { loadedAt: g.loadedAt || 0, error: g.error || '', loading: !!g.loading, channels: g.data ? Object.keys(g.data.programmes).length : 0 }; });
    return out;
  }
  function byName(g) {
    if (!g.byName) {
      g.byName = new Map();
      for (const [id, ch] of Object.entries(g.data.channels || {})) {
        if (!g.data.programmes[id]) continue;
        for (const n of ch.names || []) { const k = xmltv.nameKey(n); if (k && !g.byName.has(k)) g.byName.set(k, id); }
        const k = xmltv.nameKey(id.replace(/\.[a-z]{2}$/i, ''));
        if (k && !g.byName.has(k)) g.byName.set(k, id);
      }
    }
    return g.byName;
  }
  function guideQuery(items, from, to) {
    const out = {};
    for (const it of items) {
      for (const url of it.guides || []) {
        const g = guides.get(url);
        if (!g || !g.data) continue;
        let list = it.epgId ? g.data.programmes[it.epgId] : null;
        if (!list && it.name) { const id = byName(g).get(xmltv.nameKey(it.name)); if (id) list = g.data.programmes[id]; }
        if (!list || !list.length) continue;
        const hit = list.filter((p) => p[1] > from && p[0] < to);
        if (hit.length) { out[it.key] = hit; break; }
      }
    }
    return out;
  }

  // ------------------------------------------------------------------ files: backups download; picked files stay in the browser
  function fileSave(name, data) {
    const a = document.createElement('a');
    a.href = URL.createObjectURL(new Blob([data], { type: 'application/json' }));
    a.download = name;
    document.body.appendChild(a); a.click(); a.remove();
    setTimeout(() => URL.revokeObjectURL(a.href), 10000);
    return Promise.resolve('your Downloads folder (' + name + ')');
  }
  function fileOpen() {
    return new Promise((resolve) => {
      const input = document.createElement('input');
      input.type = 'file';
      input.accept = '.json,.m3u,.m3u8,.txt,application/json,text/plain,audio/x-mpegurl';
      input.onchange = async () => {
        const f = input.files && input.files[0];
        if (!f) return resolve(null);
        const t = await f.text();
        // Playlist files are kept in the browser under a pretend path m3u:load understands.
        const path = 'file:' + f.name;
        await store('files', 'readwrite', (s) => s.put({ path, text: t })).catch(() => { });
        resolve({ path, text: t });
      };
      input.oncancel = () => resolve(null);
      input.click();
    });
  }

  // ------------------------------------------------------------------ "Open in VLC": a browser can't start programs, so copy the link
  async function extPlay(_player, url) {
    try { await navigator.clipboard.writeText(url); } catch (e) {
      await W.menu('Stream link', [{ label: 'OK' }], { text: url, wide: true });
      return 'VLC';
    }
    W.alert('Link copied', 'The stream link is copied. In VLC choose Media → Open Network Stream (on a phone: Network → Stream) and paste it.');
    return 'VLC';
  }

  // ------------------------------------------------------------------ full screen (F, F11, double-click)
  function fullscreen(on) {
    const is = !!document.fullscreenElement;
    const want = on === undefined ? !is : !!on;
    if (want && !is) return document.documentElement.requestFullscreen().then(() => true, () => false);
    if (!want && is) return document.exitFullscreen().then(() => false, () => true);
    return Promise.resolve(is);
  }

  function device() {
    const ua = navigator.userAgent;
    const b = /Edg\//.test(ua) ? 'Edge' : /Firefox\//.test(ua) ? 'Firefox' : /OPR\//.test(ua) ? 'Opera' : /Chrome\//.test(ua) ? 'Chrome' : /Safari\//.test(ua) ? 'Safari' : 'Web browser';
    return b + ' web browser';
  }

  // ------------------------------------------------------------------ Settings → Player → Web relay
  const RELAY_HELP = 'Many TV services don’t let web pages read their playlists, or only have http:// addresses, which browsers block on a secure page. A relay passes them on with the permission browsers need. You can run your own for free: see “Web relay” in the help guide. Leave empty to connect directly.';
  const relay = {
    row() {
      const cur = W.settings.webRelay || '';
      return W.btn({ class: 'set-row', onclick: async () => {
        const r = await W.form('Web relay', [{ key: 'url', label: 'Relay address (optional)', value: cur, placeholder: 'https://wygtv-relay.example.workers.dev', type: 'url' }], {
          text: RELAY_HELP,
          validate: (v) => { const u = v.url.trim(); if (!u) return ''; try { if (new URL(u).protocol !== 'https:' && SECURE) return 'The relay address must start with https://'; } catch (e) { return 'Enter the relay’s address, like https://…workers.dev'; } return ''; },
        });
        if (!r) return;
        W.settings.webRelay = r.url.trim(); W.saveSettings();
        W.toast(W.settings.webRelay ? 'Web relay on. Reloading playlists…' : 'Web relay off');
        W.data.loadAll().then(() => W.refresh());
      } }, W.h('div', { class: 'set-label' }, 'Web relay'), W.h('div', { class: 'set-sub' }, cur ? 'On: ' + cur.replace(/^https?:\/\//, '') : 'Off: connect to playlists directly'));
    },
  };

  const demoPlaylist = () => ({ id: 'demo', type: 'm3u', name: 'WygTV demo', url: new URL('../demo.m3u', location.href).href });
  // Free channels list kept on the website (docs/wyglaf.m3u): official free news, sports and movie channels.
  const freePlaylist = () => ({ id: 'free', type: 'm3u', name: 'Free channels', url: new URL('../wyglaf.m3u', location.href).href });
  const ok = (v) => Promise.resolve(v);
  const no = (why) => () => Promise.reject(new Error(why));
  const NO_TUNER = 'Antenna TV needs the WygTV app (Android TV, Fire TV, Windows, Mac or Linux): web browsers can’t reach tuners on your home network.';
  const api = {
    brand: BRAND, platform: 'web', noFFmpeg: true,
    onUpdateProgress: () => { },
    relay,
    noTuner: NO_TUNER,
    /** Adds the website's free demo playlist (public test streams and Creative Commons films). */
    addDemo: async () => {
      const list = W.settings.playlists || (W.settings.playlists = []);
      if (!list.some((p) => p.id === 'demo')) list.push(demoPlaylist());
      W.saveSettings();
      const b = W.busy('Loading the demo…');
      try { await W.data.loadAll(); } finally { b.close(); }
      W.home();
    },
    /** Adds the website's free channels list (official free streams from the channels' owners). */
    addFree: async () => {
      const list = W.settings.playlists || (W.settings.playlists = []);
      if (!list.some((p) => p.id === 'free')) list.push(freePlaylist());
      W.saveSettings();
      const b = W.busy('Loading free channels…');
      try { await W.data.loadAll(); } finally { b.close(); }
      W.home();
    },
    /** Streams: through the relay when one is set (except same-site demo files), else direct. */
    mediaUrl: (url) => (relayBase() && /^https?:/i.test(url) && !sameSite(url) ? viaRelay(url) : url),
    playError: (url, detail) => (!relayBase() && mixed(url)
      ? 'This channel has an http:// address, which web browsers block on a secure page. Set a web relay in Settings → Player, or watch it in the WygTV app.'
      : /MSE|Media(Error|Decode)|SourceBuffer|codec|no picture|SRC_NOT_SUPPORTED|bufferAppend|manifestIncompatible/i.test(detail)
        ? 'This channel uses a picture or sound format web browsers can’t play (often MPEG-2 or Dolby sound, as on antenna TV). Watch it in the WygTV app, or open it in VLC.'
        : 'This stream won’t play in a web browser (' + detail + '). ' + (relayBase() ? 'Check that the channel works in the WygTV app.' : 'The provider may not allow web pages to play it: set a web relay in Settings → Player, or use the WygTV app.')),
    app: { info: () => ok({ version: VERSION, platform: 'web', arch: '', brand: BRAND, device: device() }) },
    net: { setUserAgent: () => ok(), text: (u, t) => text(u, t), json: (u, t) => json(u, t) },
    m3u: {
      load: async (url) => {
        if (/^https?:/i.test(url)) return m3u.parse(await text(url, 120000));
        const f = await store('files', 'readonly', (s) => s.get(url)).catch(() => null);
        if (!f) throw new Error('Pick the playlist file again (Settings → Playlists → Edit → Pick a file)');
        return m3u.parse(f.text);
      },
    },
    hdhr: { discover: () => ok([]), describe: no(NO_TUNER), lineup: no(NO_TUNER) },
    epg: {
      ensure: async (urls, force) => { await Promise.all((urls || []).filter(Boolean).map((u) => loadGuide(u, force).catch(() => { }))); return guideStatus(); },
      status: () => ok(guideStatus()),
      query: (items, from, to) => ok(guideQuery(items, from, to)),
    },
    stream: { probe: no('no FFmpeg in a web browser'), start: no('no FFmpeg in a web browser'), stop: () => ok(), log: () => ok('') },
    shell: { open: (url) => { if (/^https?:/.test(url)) window.open(url, '_blank', 'noopener'); return ok(); } },
    win: { fullscreen, quit: () => ok() },
    ext: { play: extPlay, pick: () => ok('') },
    file: { save: fileSave, open: fileOpen },
    // The web version is always the newest: reloading the page updates it.
    update: { check: () => ok({ current: VERSION, latest: VERSION, available: false, kind: 'web' }), install: no('Reload the page to update.') },
  };
  window.wyg = api;
  document.documentElement.classList.add('web');

  // ------------------------------------------------------------------ demo playlist (?demo): the free sample on the website
  // Lets anyone try the screens with no TV service: docs/demo.m3u plays public test videos.
  try {
    const q = new URLSearchParams(location.search);
    // ?free adds the free channels list the same way.
    const adds = [['demo', demoPlaylist], ['free', freePlaylist]].filter(([k]) => q.has(k));
    if (adds.length) {
      const s = JSON.parse(localStorage.getItem('wyg.settings') || '{}');
      s.playlists = s.playlists || [];
      for (const [k, make] of adds) if (!s.playlists.some((p) => p.id === k)) s.playlists.push(make());
      localStorage.setItem('wyg.settings', JSON.stringify(s));
      history.replaceState(null, '', location.pathname);
    }
  } catch (e) { }
})();
