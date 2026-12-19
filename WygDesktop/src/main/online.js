'use strict';
/**
 * Online backup with a share code, the same service and format as WygTV on Android (OnlineCode.java / OnlineBackup.java):
 * a backup made on a TV restores here and one made here restores on a TV.
 *
 * A code is 12 characters from Crockford's base-32 alphabet, shown as "K7QM-4XHT-9RPB". The server keeps a backup under
 * id = SHA-256("wygtv-online-backup-id:" + code) and only ever sees it gzipped and encrypted with AES-256-GCM under a key
 * made from the code (PBKDF2-HMAC-SHA1, 20000 rounds), so neither the code nor the playlist logins reach it.
 */
const crypto = require('crypto');
const zlib = require('zlib');
const net = require('./net');

const SERVER = 'https://wyglaf.com/tvbackup/';
const ALPHABET = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';
const LENGTH = 12;
const ITERATIONS = 20000;
const SALT = Buffer.from('wygtv-online-backup-key-v1', 'utf8');

/** A new random code, e.g. "K7QM-4XHT-9RPB". */
function create() {
  let s = '';
  for (let i = 0; i < LENGTH; i++) s += ALPHABET[crypto.randomInt(ALPHABET.length)];
  return pretty(s);
}

/** What someone typed → the 12 code characters, or null when it can't be a code (case, spaces, dashes don't matter; O/I/L/U read as 0/1/1/V). */
function normalize(typed) {
  if (typeof typed !== 'string') return null;
  let s = '';
  for (let c of typed.toUpperCase()) {
    if (c === ' ' || c === '-' || c === '_' || c === '.') continue;
    if (c === 'O') c = '0'; else if (c === 'I' || c === 'L') c = '1'; else if (c === 'U') c = 'V';
    if (!ALPHABET.includes(c)) return null;
    s += c;
  }
  return s.length === LENGTH ? s : null;
}

function pretty(code) {
  const c = normalize(code);
  return c ? c.slice(0, 4) + '-' + c.slice(4, 8) + '-' + c.slice(8) : code;
}

function id(code) {
  return crypto.createHash('sha256').update('wygtv-online-backup-id:' + normalize(code), 'utf8').digest('hex');
}

function key(code) {
  const c = normalize(code);
  if (!c) throw new Error('not a code');
  return crypto.pbkdf2Sync(Buffer.from(c, 'utf8'), SALT, ITERATIONS, 32, 'sha1');
}

/** Compresses and encrypts text with the code: {v:1, iv, data} (data = ciphertext + 16-byte tag, like Java's AES/GCM). */
function seal(code, plain) {
  const iv = crypto.randomBytes(12);
  const c = crypto.createCipheriv('aes-256-gcm', key(code), iv);
  const data = Buffer.concat([c.update(zlib.gzipSync(Buffer.from(plain, 'utf8'))), c.final(), c.getAuthTag()]);
  return { v: 1, iv: iv.toString('base64'), data: data.toString('base64') };
}

/** The text seal() was given; throws when the code is wrong or the data was changed. */
function open(code, sealed) {
  const o = typeof sealed === 'string' ? JSON.parse(sealed) : sealed;
  if (!o || o.v !== 1) throw new Error('unknown backup version');
  const all = Buffer.from(o.data, 'base64');
  const d = crypto.createDecipheriv('aes-256-gcm', key(code), Buffer.from(o.iv, 'base64'));
  d.setAuthTag(all.subarray(all.length - 16));
  const zipped = Buffer.concat([d.update(all.subarray(0, all.length - 16)), d.final()]);
  return zlib.gunzipSync(zipped, { maxOutputLength: 50_000_000 }).toString('utf8');
}

// ------------------------------------------------------------------ playlists: Android ⇄ desktop

const isLineup = (url) => { try { return /\/lineup\.json$/i.test(new URL(String(url).trim()).pathname); } catch { return false; } };
const hostName = (u) => { try { return new URL(u).hostname; } catch { return u || ''; } };

/** Desktop playlists → the Android "playlists" list. M3U files picked from this computer's disk can't travel and are left out. */
function toAndroid(playlists) {
  const out = [];
  for (const p of playlists || []) {
    if (!p || !p.id) continue;
    if (p.type === 'xtream') {
      out.push({ id: p.id, type: 'xtream', title: p.name || hostName(p.host), host: p.host || '', user: p.user || '', pass: p.pass || '', expiry: '', epg: p.epgUrl || '' });
    } else if (p.type === 'm3u') {
      if (!/^https?:\/\//i.test(p.url || '')) continue;
      out.push({ id: p.id, type: 'm3u', title: p.name || hostName(p.url), url: p.url, epg: p.epgUrl || '' });
    } else if (p.type === 'hdhr' && p.base) {
      const base = /^https?:\/\//i.test(p.base) ? p.base : 'http://' + p.base;
      out.push({ id: p.id, type: 'm3u', title: p.name || 'Antenna TV', url: base.replace(/\/+$/, '') + '/lineup.json', epg: '', hdhr: true, device_id: p.deviceId || '' });
    }
  }
  return out;
}

/** The Android "playlists" list → desktop playlists (antenna tuners are lineup.json links there). */
function fromAndroid(list) {
  const out = [];
  for (const p of Array.isArray(list) ? list : []) {
    if (!p || typeof p !== 'object') continue;
    const pid = p.id || crypto.randomUUID();
    if (p.type === 'xtream' && p.host) {
      out.push({ id: pid, type: 'xtream', name: p.title || '', host: p.host, user: p.user || '', pass: p.pass || '', epgUrl: p.epg || '' });
    } else if (p.url && (p.hdhr || isLineup(p.url))) {
      out.push({ id: pid, type: 'hdhr', name: p.title || 'Antenna TV', base: String(p.url).trim().replace(/\/lineup\.json$/i, ''), deviceId: p.device_id || '' });
    } else if (p.url) {
      out.push({ id: pid, type: 'm3u', name: p.title || '', url: p.url, epgUrl: p.epg || '' });
    }
  }
  return out;
}

/** Playlists inside a backup's Android preferences, already in desktop form. */
function playlistsOf(backup) {
  const item = backup && backup.prefs && backup.prefs.playlists;
  if (!item) return [];
  try { return fromAndroid(typeof item.v === 'string' ? JSON.parse(item.v) : item.v); } catch { return []; }
}

const stamp = (d = new Date()) => {
  const z = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${z(d.getMonth() + 1)}-${z(d.getDate())} ${z(d.getHours())}:${z(d.getMinutes())}`;
};

/**
 * The backup a TV can read: Android's {app, format, created, prefs} with this computer's playlists, plus the full desktop
 * backup under "desktop" (Android ignores it). androidPrefs = preferences from a TV backup restored here earlier, so
 * backing up from here again doesn't drop that TV's favorites, theme and other settings.
 */
function build(desktop, name, androidPrefs) {
  const prefs = Object.assign({}, androidPrefs || {});
  prefs.playlists = { t: 's', v: JSON.stringify(toAndroid(desktop && desktop.settings && desktop.settings.playlists)) };
  return { app: 'WygTV', format: 1, created: stamp(), name: name || '', prefs, desktop };
}

// ------------------------------------------------------------------ server

async function call(method, code, body) {
  const opts = { method, headers: { 'User-Agent': net.getUserAgent() }, signal: AbortSignal.timeout(30000) };
  if (body != null) { opts.body = body; opts.headers['Content-Type'] = 'application/json'; }
  let res;
  try { res = await net.fetch(SERVER + id(code), opts); } catch { throw new Error('Couldn\'t reach the backup server. Check the internet connection and try again.'); }
  return res;
}

/** Saves the backup under the code. */
async function save(code, name, desktop, androidPrefs) {
  if (!normalize(code)) throw new Error('That isn\'t a backup code.');
  const backup = build(desktop, name, androidPrefs);
  // The name also goes along unlocked, so the owner page on wyglaf.com can say whose backup it is.
  const sealed = Object.assign(seal(code, JSON.stringify(backup)), { name: (name || '').slice(0, 60) });
  const res = await call('PUT', code, JSON.stringify(sealed));
  if (res.status !== 200) throw new Error('The backup server answered ' + res.status + '.');
  return { code: pretty(code), when: stamp() };
}

/** The backup saved under the code, opened: { name, created, desktop?, playlists, prefs }. */
async function load(code) {
  const c = normalize(code);
  if (!c) throw new Error('That isn\'t a backup code. It has 12 letters and numbers, like K7QM-4XHT-9RPB.');
  const res = await call('GET', c);
  if (res.status === 404) throw new Error('There\'s no online backup with the code ' + pretty(c) + '. Check the code and try again.');
  if (res.status !== 200) throw new Error('The backup server answered ' + res.status + '.');
  const text = await res.text();
  let b;
  try { b = JSON.parse(open(c, text)); } catch { throw new Error('That backup couldn\'t be opened with this code.'); }
  return { code: pretty(c), name: b.name || '', created: b.created || '', desktop: b.desktop || null, playlists: playlistsOf(b), prefs: b.prefs || {} };
}

async function remove(code) {
  if (!normalize(code)) throw new Error('That isn\'t a backup code.');
  const res = await call('DELETE', code);
  if (res.status !== 200) throw new Error('The backup server answered ' + res.status + '.');
  return true;
}

module.exports = { SERVER, create, normalize, pretty, id, seal, open, toAndroid, fromAndroid, playlistsOf, build, save, load, remove };
