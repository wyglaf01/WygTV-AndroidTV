'use strict';
/* Settings: playlists, TV guides, antenna tuners, look, player, movie info, backup and updates. */
(function () {
  const { h, btn } = W;
  const D = W.data;

  const FREE_GUIDES = [['USA', 'US'], ['Canada', 'CA'], ['United Kingdom', 'GB'], ['Ireland', 'IE'], ['Australia', 'AU'], ['Mexico', 'MX'], ['Spain', 'ES'], ['Germany', 'DE'], ['France', 'FR'], ['Italy', 'IT'], ['Portugal', 'PT'], ['Brazil', 'BR'], ['India', 'IN']];
  // How WygTV started: the real text is docs/about.json on the website; this copy shows until the app has read it once.
  const ABOUT_URL = 'https://wyglaf01.github.io/WygTV-AndroidTV/about.json';
  const ABOUT_STORY = 'WygTV began with a simple goal: to bring free over-the-air channels from an HDHomeRun network tuner to the TV, complete with a proper channel list and TV guide. From there it grew into a media player for user-provided playlists, which sit right alongside your antenna channels in one place. WygTV is only a player; it doesn\'t come with any channels or media of its own.';
  // The short About; the full story is on the website and behind Show more.
  const ABOUT_SUMMARY = 'WygTV is a tool for watching free over-the-air TV from HDHomeRun network tuners, with a proper channel list and TV guide. It also gives you access to your own media and playlists, side by side with your antenna channels. WygTV is only a player and doesn\'t come with any channels or media of its own.';
  const SITE_URL = 'https://wyglaf01.github.io/WygTV-AndroidTV/#story';
  const freeGuideUrl = (code) => `https://epg.pw/xmltv/epg_${code}.xml.gz`;

  async function savePlaylists(changed) {
    W.saveSettings();
    const b = W.busy('Loading ' + (changed ? D.playlistName(changed) : 'playlists') + '…');
    try {
      if (changed) { D.lists.delete(changed.id); await D.loadLive(changed, true); D.reindex(); W.guide.ensureAll(); D.emit('loaded'); }
      else await D.loadAll();
    } finally { b.close(); }
    const st = changed && D.lists.get(changed.id);
    if (st && st.error) W.alert(D.playlistName(changed), 'Saved, but it could not be loaded: ' + st.error);
    else if (st) W.toast(D.playlistName(changed) + ': ' + (st.live ? st.live.chans.length : 0) + ' channels');
  }

  /** Add (or edit) an Xtream login, M3U playlist or HDHomeRun tuner. */
  W.addPlaylist = async function addPlaylist(type, existing) {
    const pl = existing ? Object.assign({}, existing) : { id: W.uid(), type };
    if (type === 'xtream') {
      const r = await W.form(existing ? 'Edit Xtream login' : 'Add an Xtream login', [
        { key: 'name', label: 'Name (optional)', value: pl.name, placeholder: 'My TV service' },
        { key: 'host', label: 'Server address', value: pl.host, placeholder: 'http://example.com:8080', type: 'url' },
        { key: 'user', label: 'Username', value: pl.user },
        { key: 'pass', label: 'Password', value: pl.pass, type: 'password' },
        { key: 'epgUrl', label: 'TV guide link (optional, the provider’s own is used otherwise)', value: pl.epgUrl, type: 'url' },
      ], { validate: (v) => {
        try { const u = new URL(v.host.trim()); if (!/^https?:$/.test(u.protocol)) return 'The server address must start with http:// or https://'; } catch { return 'Enter the server address, like http://example.com:8080'; }
        if (!v.user.trim() || !v.pass) return 'Enter the username and password';
      } });
      if (!r) return;
      Object.assign(pl, { name: r.name.trim(), host: r.host.trim().replace(/\/+$/, '').replace(/\/(player_api\.php|get\.php).*$/, ''), user: r.user.trim(), pass: r.pass, epgUrl: r.epgUrl.trim() });
    } else if (type === 'm3u') {
      const r = await W.form(existing ? 'Edit M3U playlist' : 'Add an M3U playlist', [
        { key: 'name', label: 'Name (optional)', value: pl.name },
        { key: 'url', label: 'Playlist link or file', value: pl.url, placeholder: 'http://…/playlist.m3u', type: 'url' },
        { key: 'epgUrl', label: 'TV guide link (optional)', value: pl.epgUrl, type: 'url' },
      ], {
        validate: (v) => (!v.url.trim() ? 'Enter a link or pick a file' : ''),
        // Samsung TVs have no files to pick: playlists there come from a link.
        extra: W.isTV ? [] : [{ label: '📂 Pick a file…', action: async (inputs) => { const f = await W.api.file.open(); if (f) inputs.url.value = f.path; } }],
      });
      if (!r) return;
      Object.assign(pl, { name: r.name.trim(), url: r.url.trim(), epgUrl: r.epgUrl.trim() });
      // An Xtream get.php link: use the login instead (it also gives movies and series).
      try {
        const u = new URL(pl.url);
        if (/get\.php$/.test(u.pathname) && u.searchParams.get('username')) {
          const yes = await W.confirm('Xtream login found', 'This link contains an Xtream login. Use it as an Xtream login so Movies and Series work too?', 'Yes, use the login', 'No, keep it as M3U');
          if (yes) Object.assign(pl, { type: 'xtream', host: u.origin, user: u.searchParams.get('username'), pass: u.searchParams.get('password') || '' });
        }
      } catch { }
    } else if (type === 'hdhr') {
      if (W.isWeb && W.api.noTuner) { W.alert('Antenna TV', W.api.noTuner); return; }
      if (existing) {
        const r = await W.form('Antenna TV', [{ key: 'name', label: 'Name', value: pl.name }, { key: 'base', label: 'Tuner address', value: pl.base }]);
        if (!r) return;
        Object.assign(pl, { name: r.name.trim(), base: r.base.trim() });
      } else {
        const b = W.busy('Looking for HDHomeRun tuners on your network…');
        let found = [];
        try { found = await W.api.hdhr.discover(); } catch { }
        b.close();
        const have = (W.settings.playlists || []).filter((p) => p.type === 'hdhr');
        const fresh = found.filter((d) => !have.some((p) => p.base === d.base || (p.deviceId && p.deviceId === d.id)));
        const i = await W.menu(fresh.length ? 'Tuners found' : 'No new tuners found', [
          ...fresh.map((d) => ({ label: '📡 ' + d.name + (d.model ? ' (' + d.model + ')' : ''), sub: d.base.replace(/^https?:\/\//, '') + ' · ' + d.tuners + ' tuners' })),
          { label: '⌨ Type the tuner’s address', sub: 'For example 192.168.1.50' },
        ], { text: fresh.length ? '' : 'Make sure the tuner is on and on the same network as this computer.' });
        if (i < 0) return;
        let dev = fresh[i];
        if (!dev) {
          const r = await W.form('Tuner address', [{ key: 'base', label: 'IP address or name', placeholder: '192.168.1.50' }], { okLabel: 'Add' });
          if (!r) return;
          try { dev = await W.api.hdhr.describe(r.base); } catch (e) { W.alert('Tuner not found', 'No HDHomeRun answered at ' + r.base + ' (' + e.message + ').'); return; }
        }
        const n = have.length;
        Object.assign(pl, { name: n ? 'Antenna TV ' + (n + 1) : 'Antenna TV', base: dev.base, deviceId: dev.id });
      }
    }
    const list = W.settings.playlists || (W.settings.playlists = []);
    const at = list.findIndex((p) => p.id === pl.id);
    if (at >= 0) list[at] = pl; else list.push(pl);
    await savePlaylists(pl);
    if (W.current() && (W.current().name === 'home' || W.current().name === 'settings')) W.refresh();
  };

  W.backupText = () => JSON.stringify({
    app: 'WygDesktop', brand: W.brand, version: 1, saved: new Date().toISOString(), settings: W.settings, favs: W.favs, recent: W.recent,
    mylist: W.myList, progress: W.progress, hidden: W.hidden,
  }, null, 2);

  W.restoreBackup = async () => {
    const f = await W.api.file.open();
    if (!f) return;
    try {
      const b = JSON.parse(f.text);
      if (!b.settings) throw new Error('not a WygDesktop backup');
      W.save('settings', Object.assign({}, W.settings, b.settings));
      for (const [k, key] of [['favs', 'favs'], ['recent', 'recent'], ['mylist', 'mylist'], ['progress', 'progress'], ['hidden', 'hidden']]) if (b[k]) W.save(key, b[k]);
      location.reload();
    } catch (e) { W.alert('Restore', 'That file could not be restored: ' + e.message); }
  };

  /** Settings → Backup → Add playlists from a backup: adds the file's playlists, keeps everything already here. */
  W.addFromBackup = async () => {
    const f = await W.api.file.open();
    if (!f) return;
    let incoming;
    try { incoming = W.backupMerge.playlistsIn(JSON.parse(f.text)); } catch { W.alert('Add playlists', 'That file isn\'t a WygTV backup.'); return; }
    await addPlaylistsFrom(incoming, 'this backup');
  };

  /** Adds {incoming} playlists to the ones here after asking; an existing login is overridden only if chosen. */
  async function addPlaylistsFrom(incoming, label) {
    const M = W.backupMerge;
    const current = W.settings.playlists || [];
    const { fresh, exists } = M.plan(current, incoming);
    if (!fresh && !exists) { W.alert('Add playlists', 'That backup has no playlists to add.'); return; }
    const n = (k, one, many) => k + ' ' + (k === 1 ? one : many);
    let override = false;
    if (!exists) {
      if (!(await W.confirm('Add playlists?', 'Adds ' + n(fresh, 'playlist', 'playlists') + ' from ' + label + '. Your current playlists stay.', 'Add'))) return;
    } else {
      const text = (fresh ? n(fresh, 'new playlist', 'new playlists') + ' will be added. ' : '') +
        (exists === 1 ? '1 playlist is' : exists + ' playlists are') + ' already here. Override ' + (exists === 1 ? 'it' : 'them') +
        ' with the backup\'s login' + (fresh ? ', or add the new ' + (fresh === 1 ? 'one' : 'ones') + ' only?' : '?');
      const i = await W.menu('Some already exist', [{ label: 'Add & override' }, { label: fresh ? 'Add new only' : 'Keep mine' }, { label: 'Cancel' }], { text });
      if (i < 0 || i === 2) return;
      override = i === 0;
    }
    const r = M.apply(current, incoming, override);
    W.settings.playlists = r.list;
    await savePlaylists();
    W.toast(r.updated ? n(r.added, 'playlist added', 'playlists added') + ', ' + r.updated + ' overridden'
      : r.added ? n(r.added, 'playlist added', 'playlists added') : 'Nothing to add');
    W.refresh();
  }

  // ------------------------------------------------------------------ online backup (Electron builds; same service and codes as WygTV on Android)
  // Saved here: { code, name, when, prefs } where prefs = the Android settings of a TV backup restored here, sent back on the
  // next backup so a TV restoring it keeps its favorites and look. Never part of a file backup.
  const onlineState = () => W.load('online', {});
  const hasOnline = () => !!(W.api.online && W.api.online.save);

  async function onlineUpload(code, name, isNew) {
    const st = onlineState();
    const b = W.busy('Saving the online backup…');
    try {
      const r = await W.api.online.save(code, name, JSON.parse(W.backupText()), st.prefs || null);
      W.save('online', Object.assign({}, st, { code: r.code, name, when: r.when }));
      b.close();
      W.refresh();
      if (isNew) onlineShowCode('Backup saved');
      else W.toast('Online backup saved to ' + r.code);
    } catch (e) { b.close(); W.alert('Online backup', 'Online backup failed. ' + e.message); }
  }

  function onlineShowCode(title) {
    const st = onlineState();
    return W.alert(title || 'Your online backup code', 'Code:  ' + st.code + (st.name ? '\nName:  ' + st.name : '') +
      '\n\nTo use it on another computer: Settings → Backup → Restore with a code. On a TV with WygTV: Settings → Manage app → Online backup → Restore with a code.' +
      '\n\nAnyone with this code can restore your playlists and logins and back up over them, so only give it to people you trust.');
  }

  async function onlineNew() {
    const r = await W.form('New online backup', [{ key: 'name', label: 'Backup name (e.g. Smith family)', value: onlineState().name || '' }],
      { okLabel: 'Back up', text: 'Give this backup a name so people know whose it is when they restore it. You\'ll get a code to share with family and friends.' });
    if (!r) return;
    onlineUpload(await W.api.online.create(), r.name.trim(), true);
  }

  async function onlineRestore(code) {
    if (!code) {
      const r = await W.form('Restore with a code', [{ key: 'code', label: 'Backup code', placeholder: 'K7QM-4XHT-9RPB' }], {
        okLabel: 'Restore', text: 'Type the 12-character code you were given. Dashes and capitals don\'t matter.',
        validate: (v) => (v.code.replace(/[\s\-_.]/g, '').length !== 12 ? 'A backup code has 12 letters and numbers, like K7QM-4XHT-9RPB.' : ''),
      });
      if (!r) return;
      code = r.code;
    }
    const b = W.busy('Getting the online backup…');
    let got;
    try { got = await W.api.online.load(code); } catch (e) { b.close(); W.alert('Online backup', e.message); return; }
    b.close();
    const what = (got.name ? '"' + got.name + '"' : 'online backup ' + got.code) + (got.created ? ' from ' + got.created : '');
    const lists = got.desktop && got.desktop.settings ? (got.desktop.settings.playlists || []).length : got.playlists.length;
    const text = got.desktop
      ? 'This replaces your playlists, favorites, My List, watch progress and settings with the ones in the backup (' + lists + ' playlist' + (lists === 1 ? '' : 's') + ').'
      : 'This backup was made on a TV. Its playlists and antenna tuners (' + lists + ') replace the ones on this computer. Favorites, My List and settings stay as they are here.';
    if (!(await W.confirm('Restore ' + what + '?', text, 'Restore'))) return;
    const keep = { code: got.code, name: got.name, when: onlineState().code === got.code ? onlineState().when : '', prefs: Object.assign({}, got.prefs) };
    delete keep.prefs.playlists;
    if (got.desktop) {
      const d = got.desktop;
      W.save('settings', Object.assign({}, W.settings, d.settings || {}));
      for (const k of ['favs', 'recent', 'mylist', 'progress', 'hidden']) if (d[k]) W.save(k, d[k]);
    } else {
      W.save('settings', Object.assign({}, W.settings, { playlists: got.playlists }));
    }
    W.save('online', keep);
    location.reload();
  }

  W.onlineRestore = () => onlineRestore();

  /** Adds the playlists of the online backup under {code} (asked for when missing). This computer keeps its own code. */
  async function onlineAdd(code) {
    if (!code) {
      const r = await W.form('Add playlists from a code', [{ key: 'code', label: 'Backup code', placeholder: 'K7QM-4XHT-9RPB' }], {
        okLabel: 'Get playlists', text: 'Type the 12-character code you were given. Its playlists are added to yours; nothing else here changes.',
        validate: (v) => (v.code.replace(/[\s\-_.]/g, '').length !== 12 ? 'A backup code has 12 letters and numbers, like K7QM-4XHT-9RPB.' : ''),
      });
      if (!r) return;
      code = r.code;
    }
    const b = W.busy('Getting the online backup…');
    let got;
    try { got = await W.api.online.load(code); } catch (e) { b.close(); W.alert('Online backup', e.message); return; }
    b.close();
    const incoming = got.desktop && got.desktop.settings ? W.backupMerge.playlistsIn(got.desktop) : (got.playlists || []);
    await addPlaylistsFrom(incoming, got.name ? '"' + got.name + '"' : 'online backup ' + got.code);
  }

  async function onlineDelete() {
    const st = onlineState();
    if (!(await W.confirm('Delete online backup ' + st.code + '?', 'The backup is removed from the server and the code stops working for everyone. What\'s on this computer stays as it is.', 'Delete'))) return;
    const b = W.busy('Deleting the online backup…');
    try { await W.api.online.remove(st.code); } catch (e) { b.close(); W.alert('Online backup', 'Couldn\'t delete the online backup. ' + e.message); return; }
    b.close();
    W.save('online', {});
    W.refresh();
    W.toast('Online backup deleted');
  }

  function onlineRows() {
    const st = onlineState();
    if (!st.code) {
      return [
        h('div', { class: 'set-text' }, 'Save your playlists online with a code. Family and friends type the code on their computer or TV (WygTV on Android) to get the same playlists. The backup is locked with the code before it leaves this computer.'),
        h('div', { class: 'set-buttons' },
          btn({ class: 'button', onclick: onlineNew }, '☁ Make an online backup'),
          btn({ class: 'button', onclick: () => onlineRestore() }, '⤓ Restore with a code (replaces everything)'),
          btn({ class: 'button', onclick: () => onlineAdd() }, '＋ Add playlists from a code')),
      ];
    }
    return [
      btn({ class: 'set-row', onclick: () => onlineShowCode() }, h('div', { class: 'set-label' }, 'Code ' + st.code + (st.name ? ' (' + st.name + ')' : '')),
        h('div', { class: 'set-sub' }, (st.when ? 'Last saved ' + st.when : 'Not saved from this computer yet') + ' · show the code to share')),
      h('div', { class: 'set-buttons' },
        btn({ class: 'button', onclick: () => onlineUpload(st.code, st.name || '', false) }, '⤒ Back up now'),
        btn({ class: 'button', onclick: () => onlineRestore(st.code) }, '⤓ Restore from ' + st.code + ' (replaces everything)'),
        btn({ class: 'button', onclick: () => onlineRestore() }, 'Use a different code')),
      h('div', { class: 'set-buttons' },
        btn({ class: 'button', onclick: () => onlineAdd(st.code) }, '＋ Add playlists from ' + st.code),
        btn({ class: 'button', onclick: () => onlineAdd() }, '＋ Add playlists from a different code')),
      h('div', { class: 'set-buttons' },
        btn({ class: 'button', onclick: onlineNew }, 'Make a new code'),
        btn({ class: 'button', onclick: () => { W.save('online', {}); W.refresh(); } }, 'Stop using this code here'),
        btn({ class: 'button', onclick: onlineDelete }, 'Delete this online backup')),
    ];
  }

  const sections = {
    playlists: {
      label: '📺 Playlists',
      render() {
        const list = W.settings.playlists || [];
        return [
          h('div', { class: 'set-text' }, (W.isTV ? 'Your IPTV services and antenna tuners. Hold OK on one for more.' : 'Your IPTV services and antenna tuners. Hold Enter (or right-click) on one for more.')),
          ...list.map((pl, i) => {
            const st = D.lists.get(pl.id);
            const sub = (pl.type === 'xtream' ? 'Xtream · ' + pl.host : pl.type === 'm3u' ? 'M3U · ' + pl.url : 'HDHomeRun · ' + pl.base) +
              (st ? st.loading ? ' · loading…' : st.error ? ' · ⚠ ' + st.error : st.live ? ' · ' + st.live.chans.length + ' channels' : '' : '');
            const el = btn({ class: 'set-row', 'data-k': 'pl:' + pl.id, onclick: () => plMenu(pl, i) }, h('div', { class: 'set-label' }, (pl.type === 'hdhr' ? '📡 ' : '') + D.playlistName(pl)), h('div', { class: 'set-sub' }, sub));
            el._long = () => plMenu(pl, i);
            return el;
          }),
          h('div', { class: 'set-buttons' },
            btn({ class: 'button', onclick: () => W.addPlaylist('xtream') }, '＋ Xtream login'),
            btn({ class: 'button', onclick: () => W.addPlaylist('m3u') }, '＋ M3U playlist'),
            btn({ class: 'button', onclick: () => W.addPlaylist('hdhr') }, '＋ Antenna TV'),
            btn({ class: 'button', onclick: async () => { await savePlaylists(); W.refresh(); } }, '⟳ Reload all')),
        ];
      },
    },
    guides: {
      label: '▦ TV guides',
      render() {
        const urls = W.settings.extraGuides || [];
        const status = W.guide.status || {};
        const st = (u) => { const s = status[u]; return !s ? '' : s.loading ? 'loading…' : s.error ? '⚠ ' + s.error : s.channels + ' channels · updated ' + new Date(s.loadedAt).toLocaleString(); };
        const own = [...D.lists.values()].map((s) => [D.playlistName(s.pl), D.providerGuide(s.pl, s)]).filter((x) => x[1]);
        return [
          h('div', { class: 'set-text' }, 'Each playlist uses its own guide. Extra guides (XMLTV links) fill in channels the playlist’s guide leaves empty. Guides refresh every 12 hours.'),
          h('div', { class: 'set-group' }, 'Playlist guides'),
          ...own.map(([n, u]) => h('div', { class: 'set-row static' }, h('div', { class: 'set-label' }, n), h('div', { class: 'set-sub' }, st(u) || (u.startsWith('hdhr:') ? 'HDHomeRun guide' : u.replace(/password=[^&]*/, 'password=…'))))),
          h('div', { class: 'set-group' }, 'Extra guides'),
          ...urls.map((u, i) => btn({ class: 'set-row', onclick: async () => {
            const j = await W.menu(u, [{ label: '▲ Try earlier', action: () => { if (i > 0) { urls.splice(i - 1, 0, urls.splice(i, 1)[0]); W.saveSettings(); W.refresh(); } } }, { label: '✕ Remove', danger: true, action: () => { urls.splice(i, 1); W.saveSettings(); W.refresh(); } }]);
          } }, h('div', { class: 'set-label' }, u), h('div', { class: 'set-sub' }, st(u)))),
          h('div', { class: 'set-buttons' },
            btn({ class: 'button', onclick: async () => {
              const r = await W.form('Add an extra TV guide', [{ key: 'url', label: 'XMLTV link (.xml or .xml.gz)', type: 'url', placeholder: 'https://…/guide.xml.gz' }]);
              if (r && r.url.trim()) { urls.push(r.url.trim()); W.settings.extraGuides = [...new Set(urls)]; W.saveSettings(); W.guide.ensureAll(); W.refresh(); }
            } }, '＋ Add a guide link'),
            btn({ class: 'button', onclick: async () => {
              const i = await W.menu('Free guides by country (epg.pw)', FREE_GUIDES.map(([n]) => ({ label: n })));
              if (i >= 0) { const u = freeGuideUrl(FREE_GUIDES[i][1]); if (!urls.includes(u)) urls.push(u); W.settings.extraGuides = urls; W.saveSettings(); W.guide.ensureAll(); W.toast('Downloading the ' + FREE_GUIDES[i][0] + ' guide…'); W.refresh(); }
            } }, '＋ Free guide by country'),
            btn({ class: 'button', onclick: () => { W.settings.extraFirst = !W.settings.extraFirst; W.saveSettings(); W.guide.ensureAll(); W.refresh(); } }, W.settings.extraFirst ? '✓ Extra guides first' : 'Playlist guide first'),
            btn({ class: 'button', onclick: async () => { const b = W.busy('Downloading the TV guides…'); await W.guide.ensureAll(true); b.close(); W.refresh(); } }, '⟳ Refresh guides now')),
        ];
      },
    },
    look: {
      label: '🎨 Appearance',
      render() {
        return [
          // Samsung TVs: how big everything is drawn (the TV app lays the page out smaller and scales it up).
          W.isTV && W.api.tv ? h('div', { class: 'set-group' }, 'TV screen') : null,
          // A toggle: each OK goes to the next size (Small → Medium → Large → Extra large → Small) and redraws WygTV.
          W.isTV && W.api.tv ? (() => {
            const sizes = W.api.tv.sizes, at = Math.max(0, sizes.findIndex((z) => z.key === W.api.tv.size()));
            const next = sizes[(at + 1) % sizes.length];
            return btn({ class: 'set-row', onclick: () => W.api.tv.setSize(next.key) },
              h('div', { class: 'set-label' }, 'Size of text and menus: ' + sizes[at].label),
              h('div', { class: 'set-sub' }, sizes.map((z, i) => (i === at ? '● ' : '○ ') + z.label).join('   ') + '  •  OK: ' + next.label));
          })() : null,
          h('div', { class: 'set-group' }, 'Theme'),
          ...Object.entries(W.THEMES).map(([k, t]) => btn({ class: 'set-row' + (W.settings.theme === k ? ' checked' : ''), onclick: () => { W.settings.theme = k; W.saveSettings(); W.applyTheme(k); W.refresh(); } },
            h('div', { class: 'set-label' }, (W.settings.theme === k ? '● ' : '○ ') + t.label), h('div', { class: 'swatches' }, [0, 1, 3, 6].map((i) => h('span', { style: { background: `#${(t.p[i] & 0xffffff).toString(16).padStart(6, '0')}` } }))))),
          h('div', { class: 'set-group' }, 'Live TV'),
          btn({ class: 'set-row', onclick: async () => {
            const opts = [3, 4, 5, 6];
            const i = await W.menu('Upcoming shows under the preview', opts.map((n) => ({ label: n + ' rows', checked: W.settings.guideRows === n })));
            if (i >= 0) { W.settings.guideRows = opts[i]; W.saveSettings(); W.refresh(); }
          } }, h('div', { class: 'set-label' }, 'Upcoming shows under the preview'), h('div', { class: 'set-sub' }, (W.settings.guideRows || 4) + ' rows')),
          btn({ class: 'set-row', onclick: () => { W.settings.startup = W.settings.startup === 'last' ? 'home' : 'last'; W.saveSettings(); W.refresh(); } },
            h('div', { class: 'set-label' }, 'When ' + W.brand + ' starts'), h('div', { class: 'set-sub' }, W.settings.startup === 'last' ? 'Play the last channel' : 'Show the home screen')),
        ];
      },
    },
    player: {
      label: '▶ Player',
      render() {
        return [
          btn({ class: 'set-row', onclick: () => { W.settings.autoPip = W.settings.autoPip === false; W.saveSettings(); W.refresh(); } },
            h('div', { class: 'set-label' }, 'Picture-in-picture'), h('div', { class: 'set-sub' }, (W.settings.autoPip === false ? 'Off' : 'On') + ': ' + (W.isIOS ? 'leaving the app while something plays keeps it playing in a small window' : 'minimizing the window while something plays keeps it playing in a small window') + '. The player’s ▣ Mini player and ⧉ buttons work either way')),
          W.isIOS || W.isWeb ? null : btn({ class: 'set-row', onclick: () => { W.settings.alwaysConvert = !W.settings.alwaysConvert; W.saveSettings(); W.refresh(); } },
            h('div', { class: 'set-label' }, 'Convert every live channel with FFmpeg'), h('div', { class: 'set-sub' }, W.settings.alwaysConvert ? 'On: steadier sound on some services, uses more CPU' : 'Off: only when a channel won’t play directly (recommended)')),
          btn({ class: 'set-row', onclick: async () => {
            const opts = [['auto', 'Automatic'], ['hls', 'HLS (.m3u8)'], ['ts', 'MPEG-TS (.ts)']];
            const i = await W.menu('Xtream live stream format', opts.map(([k, l]) => ({ label: l, checked: (W.settings.liveFormat || 'auto') === k })));
            if (i >= 0) { W.settings.liveFormat = opts[i][0]; W.saveSettings(); savePlaylists().then(() => W.refresh()); }
          } }, h('div', { class: 'set-label' }, 'Xtream live stream format'), h('div', { class: 'set-sub' }, { auto: 'Automatic', hls: 'HLS (.m3u8)', ts: 'MPEG-TS (.ts)' }[W.settings.liveFormat || 'auto'])),
          // Web browser: where a relay is set, so playlists and streams that block web pages still work (WygWeb).
          W.isWeb && W.api.relay ? W.api.relay.row() : null,
          W.isWeb ? null : btn({ class: 'set-row', onclick: async () => {
            const p = await W.api.ext.pick();
            if (p) { W.settings.extPlayer = p; W.saveSettings(); W.refresh(); }
          } }, h('div', { class: 'set-label' }, W.isIOS ? 'External player' : 'External player (VLC or mpv)'), h('div', { class: 'set-sub' }, W.settings.extPlayer || (W.isIOS ? 'VLC' : W.isMac ? 'Not set: VLC (in Applications) is used when installed' : 'Not set: VLC is found automatically when installed'))),
          W.isWeb ? null : btn({ class: 'set-row', onclick: async () => {
            const r = await W.form('User agent', [{ key: 'ua', label: 'Sent to your provider (leave empty for the default)', value: W.settings.userAgent, placeholder: W.brand + '/1.0' }]);
            if (r) { W.settings.userAgent = r.ua.trim(); W.saveSettings(); W.api.net.setUserAgent(W.settings.userAgent || W.brand + '/1.0'); W.refresh(); }
          } }, h('div', { class: 'set-label' }, 'User agent'), h('div', { class: 'set-sub' }, W.settings.userAgent || W.brand + '/1.0 (default)')),
          h('div', { class: 'set-text' }, W.isTV
            ? 'Remote: CH ▲▼ or Up/Down change channel; number keys jump to a channel (4 - 1 for 4.1, anywhere in WygTV); ◀◀ ▶▶ skip in movies; ▶❚❚ pauses; INFO shows the bar; CC turns subtitles on or off. Colour keys: red Live TV, green TV Guide, yellow Search, blue Settings.'
            : 'Player keys: Up/Down or Page Up/Down change channel, numbers jump to a channel, Left/Right skip in movies, Space or P pauses, I shows info, F toggles full screen, Esc goes back.'),
        ];
      },
    },
    info: {
      label: '🎬 Movie info',
      render() {
        return [
          h('div', { class: 'set-text' }, 'Ratings from IMDb, Rotten Tomatoes and Metacritic come from OMDb. A TMDb key adds backdrops, cast and trailers.'),
          btn({ class: 'set-row', onclick: async () => {
            const r = await W.form('OMDb key', [{ key: 'k', label: W.DEFAULT_OMDB_KEY ? 'Your own OMDb key (empty = the built-in key)' : 'Your own OMDb key (optional, free at omdbapi.com)', value: W.settings.omdbKey }]);
            if (r) { W.settings.omdbKey = r.k.trim(); W.saveSettings(); W.refresh(); }
          } }, h('div', { class: 'set-label' }, 'OMDb key'), h('div', { class: 'set-sub' }, W.settings.omdbKey ? 'Your key' : W.DEFAULT_OMDB_KEY ? 'Built-in key' : 'Not set (optional)')),
          btn({ class: 'set-row', onclick: async () => {
            const r = await W.form('TMDb key', [{ key: 'k', label: 'TMDb API key (v3)', value: W.settings.tmdbKey }], { text: 'Free at themoviedb.org → Settings → API.' });
            if (r) { W.settings.tmdbKey = r.k.trim(); W.saveSettings(); W.refresh(); }
          } }, h('div', { class: 'set-label' }, 'TMDb key'), h('div', { class: 'set-sub' }, W.settings.tmdbKey ? 'Set' : 'Not set (optional)')),
          btn({ class: 'set-row', onclick: () => { W.save('meta', {}); W.toast('Movie info will be looked up again'); } }, h('div', { class: 'set-label' }, 'Forget saved movie info')),
        ];
      },
    },
    backup: {
      label: '⤓ Backup',
      render() {
        return [
          h('div', { class: 'set-text' }, 'Save playlists, guides, favorites, My List, watch progress and settings to a file, or bring them back. Add playlists from a backup keeps what\'s here and only adds the backup\'s playlists (a TV backup works too).'),
          h('div', { class: 'set-buttons' },
            btn({ class: 'button', onclick: async () => { const p = await W.api.file.save(W.isIOS ? 'wygtv-ios-backup.json' : W.isTV ? 'wygtv-tv-backup.json' : W.isWeb ? 'wygtv-web-backup.json' : 'wygdesktop-backup.json', W.backupText()); if (p) W.toast('Saved to ' + p); } }, '⤒ Save a backup'),
            btn({ class: 'button', onclick: () => W.restoreBackup() }, '⤓ Restore a backup (replaces everything)'),
            btn({ class: 'button', onclick: () => W.addFromBackup() }, '＋ Add playlists from a backup')),
          hasOnline() ? h('div', { class: 'set-group' }, '☁ Online backup') : null,
          ...(hasOnline() ? onlineRows() : []),
          h('div', { class: 'set-group' }, 'Hidden categories'),
          btn({ class: 'set-row', onclick: () => { W.hidden = {}; W.save('hidden', W.hidden); W.toast('All categories are showing again'); W.refresh(); } },
            h('div', { class: 'set-label' }, 'Show every hidden category'), h('div', { class: 'set-sub' }, Object.keys(W.hidden).length + ' hidden')),
          btn({ class: 'set-row', onclick: async () => { if (await W.confirm('Clear history', 'Forget Recent channels and watch progress?', 'Clear')) { W.recent = []; W.progress = {}; W.save('recent', []); W.save('progress', {}); W.refresh(); } } },
            h('div', { class: 'set-label' }, 'Clear Recent and watch progress')),
        ];
      },
    },
    about: {
      label: 'ℹ About & updates',
      render() {
        const ver = h('div', { class: 'set-sub' }, '…');
        // How WygTV started: docs/about.json on the website is the one place to edit it (the website reads it too).
        const A = Object.assign({ maker: 'Made by Wyglaf', tagline: 'The person behind WygTV.', summary: ABOUT_SUMMARY, story: ABOUT_STORY }, W.load('about', {}));
        const makerName = h('div', { class: 'brand' }, A.maker), tagline = h('div', { class: 'set-sub' }, A.tagline);
        const maker = h('div', { class: 'about maker' }, h('img', { src: 'assets/wyglaf.png', alt: 'Wyglaf' }), h('div', null, makerName, tagline));
        const summary = h('p', { class: 'about-story' }, A.summary || ABOUT_SUMMARY);
        const story = h('p', { class: 'about-story', hidden: true }, A.story);
        const more = btn({ class: 'button', onclick: () => { story.hidden = !story.hidden; more.textContent = story.hidden ? 'Show more' : 'Show less'; } }, 'Show more');
        W.api.net.json(ABOUT_URL, 15000).then((j) => {
          if (!j || !j.story) return;
          W.save('about', { maker: j.maker || A.maker, tagline: j.tagline || A.tagline, summary: j.summary || A.summary, story: j.story });
          story.textContent = j.story; if (j.summary) summary.textContent = j.summary; if (j.maker) makerName.textContent = j.maker; if (j.tagline) tagline.textContent = j.tagline;
        }).catch(() => {});
        W.api.app.info().then((i) => { ver.textContent = 'Version ' + i.version + ' · ' + (i.platform === 'win32' ? 'Windows' : i.platform === 'linux' ? 'Linux' : i.platform === 'darwin' ? 'macOS' : i.platform === 'ios' || i.platform === 'tizen' || i.platform === 'web' ? i.device : i.platform); });
        return [
          h('div', { class: 'about' }, h('img', { src: 'assets/icon.png', alt: '' }), h('div', null, h('div', { class: 'brand' }, W.brand), ver, h('div', { class: 'set-sub' }, W.isIOS ? 'WygTV for iPhone and iPad.' : W.isTV ? 'WygTV for Samsung Smart TVs.' : W.isWeb ? 'WygTV in your web browser.' : 'The desktop copy of WygTV.'))),
          maker,
          summary,
          h('div', { class: 'set-buttons' },
            W.api.shell ? btn({ class: 'button', onclick: () => W.api.shell.open(SITE_URL) }, '🌐 Open website') : null,
            more),
          story,
          // TMDb's terms: show their logo and this notice wherever TMDb data is used.
          h('p', { class: 'about-credit' }, h('img', { src: 'assets/tmdb.svg', alt: 'TMDB' }), 'This product uses the TMDB API but is not endorsed or certified by TMDB.'),
          h('div', { class: 'set-buttons' },
            W.isTV ? null : btn({ class: 'button primary', onclick: () => W.checkUpdates(true) }, '⟳ Check for updates'),
            W.isIOS || W.isWeb ? null : btn({ class: 'button', onclick: () => W.api.win.quit() }, '⏻ Quit'),
            // Samsung TVs: the TV, its software and WygTV's recent errors, for reporting problems.
            W.isTV && W.api.diag ? btn({ class: 'button', onclick: () => W.menu('Diagnostics', [{ label: 'OK' }], { text: W.api.diag.report(), wide: true }) }, '🛠 Diagnostics') : null),
        ];
      },
    },
  };

  async function plMenu(pl, i) {
    const list = W.settings.playlists;
    await W.menu(D.playlistName(pl), [
      { label: '✎ Edit', action: () => W.addPlaylist(pl.type, pl) },
      { label: '⟳ Reload', action: () => savePlaylists(pl).then(() => W.refresh()) },
      i > 0 ? { label: '▲ Move up', action: () => { list.splice(i - 1, 0, list.splice(i, 1)[0]); W.saveSettings(); D.loadAll().then(() => W.refresh()); } } : null,
      { label: '✕ Remove', danger: true, action: async () => {
        if (!(await W.confirm('Remove ' + D.playlistName(pl) + '?', 'Favorites from it are kept in case you add it again.', 'Remove'))) return;
        list.splice(i, 1); W.saveSettings(); D.lists.delete(pl.id); D.reindex(); D.emit('loaded'); W.refresh();
      } },
    ]);
  }

  W.checkUpdates = async (manual) => {
    try {
      const r = await W.api.update.check();
      if (!r.available) { if (manual) W.alert('Up to date', 'You have the newest ' + W.brand + ' (' + r.current + ').'); return; }
      const go = await W.confirm('Update available', r.kind === 'ios' ? `${W.brand} ${r.latest} is ready (you have ${r.current}). Open AltStore to update?` : r.kind === 'mac' ? `${W.brand} ${r.latest} is ready (you have ${r.current}). Download it now? Open the downloaded file and drag ${W.brand} into Applications to replace this one.` : r.kind === 'deb' ? `${W.brand} ${r.latest} is ready (you have ${r.current}). Install it now? Ubuntu will ask for your password, then ${W.brand} restarts on the new version.` : `${W.brand} ${r.latest} is ready (you have ${r.current}). Install it now?`, r.kind === 'ios' ? 'Open AltStore' : r.kind === 'mac' ? 'Download' : 'Install', 'Later');
      if (!go) return;
      const b = W.busy('Downloading the update…');
      W.api.onUpdateProgress((p) => b.set(p === 'install' ? 'Installing… enter your password in the Ubuntu window if asked.' : 'Downloading the update… ' + p + '%'));
      let res;
      try { res = await W.api.update.install(r); } catch (e) { b.close(); W.alert('Update', e.message); return; }
      b.close();
      if (res === 'restarting' || res === 'installing') W.toast('Restarting ' + W.brand + '…');
    } catch (e) { if (manual) W.alert('Updates', 'Could not check for updates: ' + e.message); }
  };

  W.screens.settings = {
    render(args, entry) {
      let sec = args.section || W.load('setSec', 'playlists');
      const menuCol = h('div', { class: 'col menu-col', 'data-col': '', 'data-wrap': '' });
      const body = h('div', { class: 'col set-body', 'data-col': '' });
      const show = (k) => {
        sec = k; W.save('setSec', k); entry.args = { section: k };
        W.$$('.item', menuCol).forEach((x) => x.classList.toggle('active', x.dataset.k === 's:' + k));
        body.replaceChildren(h('div', { class: 'col-title' }, sections[k].label), ...sections[k].render().filter(Boolean));
      };
      menuCol.append(...Object.entries(sections).map(([k, s]) => {
        const el = btn({ class: 'item' + (k === sec ? ' active' : ''), 'data-k': 's:' + k, 'data-autofocus': k === sec ? '' : null, onclick: () => { show(k); W.focusFirst(body); } }, h('span', { class: 'item-label' }, s.label));
        el._onfocus = W.keyOnly(() => { if (sec !== k) show(k); });
        return el;
      }));
      show(sec);
      const off = D.on('status', () => { if (sec === 'playlists' && body.isConnected && !body.contains(document.activeElement)) show(sec); });
      const off2 = D.on('guides', () => { if (sec === 'guides' && body.isConnected) W.refresh(); });
      entry.cleanup = () => { off(); off2(); };
      return h('div', { class: 'screen settings' }, W.header('Settings'), h('div', { class: 'settings-body' }, menuCol, body));
    },
  };
})();
