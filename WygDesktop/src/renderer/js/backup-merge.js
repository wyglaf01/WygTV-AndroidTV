/* "Add playlists from a backup": adds a backup's playlists to the ones already here, like WygTV on Android
   (Backup.planAdd / applyAdd). Nothing already here is erased. Reads desktop/iOS/web backup files and TV backups. */
(function (root) {
  'use strict';
  const isLineup = (url) => { try { return /\/lineup\.json$/i.test(new URL(String(url).trim()).pathname); } catch { return false; } };
  const uid = () => Math.random().toString(36).slice(2, 10) + Date.now().toString(36);

  /** A TV (Android) playlist entry in desktop form, or null. */
  function fromAndroid(p) {
    if (!p || typeof p !== 'object') return null;
    const id = p.id || uid();
    if (p.type === 'xtream' && p.host) return { id, type: 'xtream', name: p.title || '', host: p.host, user: p.user || '', pass: p.pass || '', epgUrl: p.epg || '' };
    if (p.url && (p.hdhr || isLineup(p.url))) return { id, type: 'hdhr', name: p.title || 'Antenna TV', base: String(p.url).trim().replace(/\/lineup\.json$/i, ''), deviceId: p.device_id || '' };
    if (p.url) return { id, type: 'm3u', name: p.title || '', url: p.url, epgUrl: p.epg || '' };
    return null;
  }

  /** The playlists inside a parsed backup file, in desktop form. Throws when it isn't a WygTV/WygDesktop backup. */
  function playlistsIn(b) {
    if (b && b.settings) return (Array.isArray(b.settings.playlists) ? b.settings.playlists : []).filter((p) => p && typeof p === 'object');
    if (b && b.desktop && b.desktop.settings) return playlistsIn(b.desktop);
    if (b && b.app === 'WygTV' && b.prefs) {
      const item = b.prefs.playlists;
      if (!item) return [];
      const list = typeof item.v === 'string' ? JSON.parse(item.v) : item.v;
      return (Array.isArray(list) ? list : []).map(fromAndroid).filter(Boolean);
    }
    throw new Error('not a WygTV backup');
  }

  const trim = (s) => String(s || '').trim().replace(/\/+$/, '').toLowerCase();
  /** Same playlist? Xtream by server + username, tuners by address, others by link. */
  function identity(p) {
    if (p.type === 'xtream') return 'x|' + trim(p.host) + '|' + (p.user || '');
    if (p.type === 'hdhr') return 'h|' + trim(p.base);
    return 'u|' + trim(p.url);
  }
  const usable = (p) => p && (p.type === 'xtream' ? !!p.host : p.type === 'hdhr' ? !!p.base : !!p.url);

  /** { fresh, exists }: how many of the backup's playlists are new here and how many are already here. */
  function plan(current, incoming) {
    const have = new Set((current || []).filter(usable).map(identity));
    const seen = new Set();
    let fresh = 0, exists = 0;
    for (const p of incoming || []) {
      if (!usable(p)) continue;
      const id = identity(p);
      if (seen.has(id)) continue;
      seen.add(id);
      if (have.has(id)) exists++; else fresh++;
    }
    return { fresh, exists };
  }

  /**
   * The merged list (a new array; current is not changed) and counts. New playlists are added at the end with a fresh id
   * when theirs is taken; one already here is left alone unless override, which updates its password and guide link
   * (and keeps its id, so favorites stay linked).
   */
  function apply(current, incoming, override) {
    const out = (current || []).map((p) => Object.assign({}, p));
    const pos = new Map();
    out.forEach((p, i) => { if (usable(p)) pos.set(identity(p), i); });
    const ids = new Set(out.map((p) => p.id));
    let added = 0, updated = 0;
    for (const src of incoming || []) {
      if (!usable(src)) continue;
      const id = identity(src);
      const at = pos.get(id);
      if (at !== undefined) {
        if (!override) continue;
        const ex = out[at];
        if (ex.type === 'xtream') ex.pass = src.pass || '';
        if (src.epgUrl !== undefined && ex.type !== 'hdhr') ex.epgUrl = src.epgUrl || '';
        updated++;
      } else {
        const p = Object.assign({}, src);
        if (!p.id || ids.has(p.id)) p.id = uid();
        ids.add(p.id);
        out.push(p);
        pos.set(id, out.length - 1);
        added++;
      }
    }
    return { list: out, added, updated };
  }

  const api = { playlistsIn, plan, apply, identity };
  if (typeof module === 'object' && module.exports) module.exports = api;
  else root.W.backupMerge = api;
})(typeof window !== 'undefined' ? window : globalThis);
