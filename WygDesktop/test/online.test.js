'use strict';
// Online backup: codes, encryption and playlists must match WygTV on Android (OnlineCode.java), so codes work both ways.
const test = require('node:test');
const assert = require('node:assert');
const o = require('../src/main/online');

// Made by OnlineCode.seal() in Java with the code K7QM-4XHT-9RPB.
const FROM_ANDROID = '{"v":1,"iv":"dm/Xe+W8vMddGBGp","data":"JJR7GDuTcKKaMIfjEARecE4shY4p+jcGoTQIFGawYyAV8udnVgFGXjjEe/YMe7Pf45UvQR/L4Oj/hXuEqCq9qmONl5FyFcSWFzhQ"}';

test('codes read like on Android', () => {
  assert.strictEqual(o.normalize('k7qm-4xht 9rpb'), 'K7QM4XHT9RPB');
  assert.strictEqual(o.normalize('O1L-'), null);
  assert.strictEqual(o.pretty('K7QM4XHT9RPB'), 'K7QM-4XHT-9RPB');
  assert.match(o.create(), /^[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}$/);
  assert.strictEqual(o.id('K7QM-4XHT-9RPB'), 'fdb6a1095990ef40228468de2c8f1254c3c4445cc2720d44b860cb851065ad83');
});

test('opens a backup sealed on Android, and its own', () => {
  assert.match(o.open('k7qm4xht9rpb', FROM_ANDROID), /^\{"app":"WygTV","hello":"from java/);
  const s = o.seal('K7QM-4XHT-9RPB', '{"a":"✓"}');
  assert.strictEqual(o.open('K7QM-4XHT-9RPB', JSON.stringify(s)), '{"a":"✓"}');
  assert.throws(() => o.open('K7QM-4XHT-9RPC', s));
});

test('playlists go to Android form and back', () => {
  const mine = [
    { id: 'a', type: 'xtream', name: 'My TV', host: 'http://x.example:8080', user: 'u', pass: 'p', epgUrl: '' },
    { id: 'b', type: 'm3u', name: '', url: 'https://m.example/list.m3u', epgUrl: 'https://m.example/epg.xml' },
    { id: 'c', type: 'm3u', name: 'Local file', url: 'C:\\lists\\mine.m3u' },
    { id: 'd', type: 'hdhr', name: 'Antenna TV', base: 'http://192.168.1.50', deviceId: '1234ABCD' },
  ];
  const tv = o.toAndroid(mine);
  assert.strictEqual(tv.length, 3, 'a file on this computer stays here');
  assert.deepStrictEqual(tv[2], { id: 'd', type: 'm3u', title: 'Antenna TV', url: 'http://192.168.1.50/lineup.json', epg: '', hdhr: true, device_id: '1234ABCD' });
  assert.strictEqual(tv[1].title, 'm.example');
  const back = o.fromAndroid(tv);
  assert.deepStrictEqual(back[0], mine[0]);
  assert.deepStrictEqual(back[2], { id: 'd', type: 'hdhr', name: 'Antenna TV', base: 'http://192.168.1.50', deviceId: '1234ABCD' });
  // A tuner saved on Android without the hdhr flag is still a tuner.
  assert.strictEqual(o.fromAndroid([{ id: 'e', type: 'm3u', title: 'Antenna', url: 'http://10.0.0.9:80/lineup.json' }])[0].type, 'hdhr');
});

test('a backup made here keeps a TV\'s settings and restores here in full', () => {
  const desktop = { settings: { playlists: [{ id: 'a', type: 'xtream', host: 'http://h', user: 'u', pass: 'p' }] }, favs: { x: 1 } };
  const b = o.build(desktop, 'Smith family', { theme: { t: 's', v: 'royal' }, playlists: { t: 's', v: '[]' } });
  assert.strictEqual(b.app, 'WygTV');
  assert.strictEqual(b.prefs.theme.v, 'royal');
  assert.strictEqual(JSON.parse(b.prefs.playlists.v)[0].host, 'http://h');
  assert.strictEqual(o.playlistsOf(b)[0].type, 'xtream');
  assert.deepStrictEqual(b.desktop, desktop);
});
