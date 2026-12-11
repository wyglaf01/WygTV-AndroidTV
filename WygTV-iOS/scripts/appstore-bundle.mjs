import fs from 'node:fs';
import path from 'node:path';

function replaceRequired(text, before, after, name) {
  if (!text.includes(before)) throw new Error('App Store transformation needs review: ' + name);
  return text.replace(before, after);
}

// Transform copied web assets only; sideload and desktop source behavior stays intact.
export function prepareAppStore(www, { smoke = false } = {}) {
  const edit = (file, transform) => {
    const p = path.join(www, file);
    fs.writeFileSync(p, transform(fs.readFileSync(p, 'utf8')));
  };
  edit('js/ios-bridge.js', source => {
    const start = source.indexOf('  // ------------------------------------------------------------------ updates: AltStore');
    const end = source.indexOf('  const ok = ', start);
    if (start < 0 || end < 0) throw new Error('Missing sideload updater boundary');
    source = source.slice(0, start) + source.slice(end);
    source = replaceRequired(source, "brand: 'WygTV-iOS', platform: 'ios', noFFmpeg: true,", "brand: 'WygTV', platform: 'ios', noFFmpeg: true, distribution: 'appstore',", 'distribution');
    const update = source.indexOf('    update: {');
    const apiEnd = source.indexOf('\n  };\n  window.wyg = api;', update);
    if (update < 0 || apiEnd < 0) throw new Error('Missing updater API boundary');
    source = source.slice(0, update) + `    update: {
      check: async () => ({ available: false, current: (await api.app.info()).version, kind: 'appstore' }),
      install: async () => { throw new Error('App updates are managed by the App Store.'); },
    },` + source.slice(apiEnd);
    if (smoke) {
      source = source.replace("name: 'Smoke test'", "name: 'Demo playlist'");
      source = replaceRequired(source,
        "const step = async (name, ms = 2500) => { await sleep(ms); console.log('WYG-STEP ' + name); await sleep(1500); };",
        "const step = async (name, ms = 1200) => { await sleep(ms); console.log('WYG-STEP ' + name); await Http.get({ url: base + '/__capture?name=' + encodeURIComponent(name), responseType: 'text', connectTimeout: 90000, readTimeout: 90000 }); };",
        'screenshot handshake');
      source = replaceRequired(source,
        "console.log('WYG-SMOKE ' + JSON.stringify(out));",
        "console.log('WYG-SMOKE ' + JSON.stringify(out)); await Http.post({ url: base + '/__capture/result', headers: { 'Content-Type': 'application/json' }, data: out, responseType: 'text', readTimeout: 10000 });",
        'simulator result reporting');
    }
    if (!smoke) {
      const test = source.indexOf('  // ------------------------------------------------------------------ self-test used by CI');
      if (test < 0) throw new Error('Missing simulator test boundary');
      source = source.slice(0, test) + '})();\n';
    }
    return source;
  });
  // The shared source has no built-in OMDb key and already skips OMDb when no key is set; check both.
  edit('js/core.js', source => {
    if (!source.includes("W.DEFAULT_OMDB_KEY = '';")) throw new Error('Missing empty metadata key');
    return source;
  });
  edit('js/meta.js', source => {
    if (!source.includes('  M.omdb = async (title, year, type, imdbId) => {\n    if (!M.omdbKey()) return null;')) throw new Error('Missing optional metadata guard');
    return source;
  });
  edit('js/screens-settings.js', source => {
    source = replaceRequired(source, "label: 'ℹ About & updates'", "label: 'ℹ About WygTV'", 'about title');
    source = replaceRequired(source,
      "W.isTV ? null : btn({ class: 'button primary', onclick: () => W.checkUpdates(true) }, '⟳ Check for updates'),",
      "btn({ class: 'button', onclick: () => W.api.shell.open('https://wyglaf01.github.io/WygTV-AndroidTV/privacy.html') }, 'Privacy Policy'),\n            btn({ class: 'button', onclick: () => W.api.shell.open('https://github.com/wyglaf01/WygTV-AndroidTV/issues') }, 'Support'),\n            h('div', { class: 'set-sub' }, 'Updates are managed by the App Store.'),", 'update controls');
    const start = source.indexOf('  W.checkUpdates = async (manual) => {');
    const end = source.indexOf('  W.screens.settings = ', start);
    if (start < 0 || end < 0) throw new Error('Missing update UI boundary');
    source = source.slice(0, start) + '  W.checkUpdates = async () => {};\n\n' + source.slice(end);
    source = source.replace("W.DEFAULT_OMDB_KEY ? 'Your own OMDb key (empty = the built-in key)' : 'Your own OMDb key (optional, free at omdbapi.com)'", "'Your own OMDb key (optional)'")
      .replace("W.settings.omdbKey ? 'Your key' : W.DEFAULT_OMDB_KEY ? 'Built-in key' : 'Not set (optional)'", "W.settings.omdbKey ? 'Your key' : 'Not set (optional)'");
    source = source.replace('Your IPTV services and antenna tuners. Hold Enter (or right-click) on one for more.', 'Your IPTV services and antenna tuners. Touch and hold a playlist for more options.');
    source = source.replace('Player keys: Up/Down or Page Up/Down change channel, numbers jump to a channel, Left/Right skip in movies, Space or P pauses, I shows info, F toggles full screen, Esc goes back.', 'Tap a channel to play. Use the on-screen player controls to pause, seek, change channels or return. Touch and hold an item for more options.');
    return source;
  });
}
