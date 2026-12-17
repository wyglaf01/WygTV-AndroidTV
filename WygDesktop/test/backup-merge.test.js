'use strict';
const test = require('node:test');
const assert = require('node:assert');
const M = require('../src/renderer/js/backup-merge');

const x = (id, host, user, pass) => ({ id, type: 'xtream', name: host, host, user, pass, epgUrl: '' });

test('adds new playlists and keeps existing logins when not overriding', () => {
  const cur = [x('e1', 'http://h1.tv:80', 'u1', 'p1')];
  const inc = [x('b1', 'http://h2.tv:80', 'u2', 'p2'), x('b2', 'http://h1.tv:80/', 'u1', 'p1new')];
  assert.deepStrictEqual(M.plan(cur, inc), { fresh: 1, exists: 1 });
  const r = M.apply(cur, inc, false);
  assert.strictEqual(r.added, 1);
  assert.strictEqual(r.updated, 0);
  assert.strictEqual(r.list.length, 2);
  assert.strictEqual(r.list[0].pass, 'p1');
  assert.strictEqual(cur[0].pass, 'p1'); // input untouched
});

test('override updates the login in place and keeps its id', () => {
  const r = M.apply([x('e1', 'http://h1.tv:80', 'u1', 'p1')], [x('b2', 'http://H1.tv:80', 'u1', 'p1new')], true);
  assert.strictEqual(r.added, 0);
  assert.strictEqual(r.updated, 1);
  assert.strictEqual(r.list.length, 1);
  assert.strictEqual(r.list[0].pass, 'p1new');
  assert.strictEqual(r.list[0].id, 'e1');
});

test('a clashing id gets a new one', () => {
  const r = M.apply([x('same', 'http://h1.tv', 'u1', 'p')], [x('same', 'http://h2.tv', 'u2', 'p')], false);
  assert.strictEqual(r.list.length, 2);
  assert.notStrictEqual(r.list[1].id, 'same');
});

test('reads desktop, online and TV (Android) backup files', () => {
  const desk = { app: 'WygDesktop', settings: { playlists: [{ id: 'm', type: 'm3u', name: 'M', url: 'http://a/list.m3u' }] } };
  assert.strictEqual(M.playlistsIn(desk).length, 1);
  assert.strictEqual(M.playlistsIn({ app: 'WygTV', prefs: {}, desktop: desk }).length, 1);
  const tv = { app: 'WygTV', format: 1, prefs: { playlists: { t: 's', v: JSON.stringify([
    { id: 'a', type: 'xtream', title: 'Svc', host: 'http://h.tv', user: 'u', pass: 'p', epg: 'http://g' },
    { id: 'b', title: 'Antenna', url: 'http://192.168.1.5/lineup.json', hdhr: true },
    { id: 'c', title: 'List', url: 'http://a/list.m3u' }]) } } };
  const got = M.playlistsIn(tv);
  assert.deepStrictEqual(got.map((p) => p.type), ['xtream', 'hdhr', 'm3u']);
  assert.strictEqual(got[0].epgUrl, 'http://g');
  assert.strictEqual(got[1].base, 'http://192.168.1.5');
  assert.throws(() => M.playlistsIn({ hello: 1 }));
});
