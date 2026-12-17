'use strict';
const test = require('node:test');
const assert = require('node:assert');
const http = require('http');
const stream = require('../src/main/stream');
const net = require('../src/main/net');

function serve(handler) {
  return new Promise((resolve) => {
    const s = http.createServer(handler);
    s.listen(0, '127.0.0.2', () => resolve(s));
  });
}
const ts = () => { const b = Buffer.alloc(188 * 4); for (let i = 0; i < 4; i++) b[i * 188] = 0x47; return b; };

test('looksLikeVideo tells video from error pages', () => {
  assert.ok(stream.looksLikeVideo({ status: 200, type: 'video/mp2t', body: ts() }));
  assert.ok(stream.looksLikeVideo({ status: 200, type: 'application/vnd.apple.mpegurl', body: Buffer.from('#EXTM3U\n') }));
  assert.ok(!stream.looksLikeVideo({ status: 403, type: 'text/html', body: Buffer.from('<h1>Forbidden</h1>') }));
  assert.ok(!stream.looksLikeVideo({ status: 200, type: 'text/html', body: Buffer.from('<html>Max connections</html>') }));
  assert.ok(!stream.looksLikeVideo({ status: 200, type: '', body: Buffer.alloc(0) }));
  assert.match(stream.describe({ status: 200, type: 'text/html', body: Buffer.from('<p>Max connections reached</p>') }), /Max connections reached/);
});

test('a refused user agent is swapped for one the provider lets in', async () => {
  const s = await serve((req, res) => {
    if (/VLC/.test(req.headers['user-agent'] || '')) { res.writeHead(200, { 'Content-Type': 'video/mp2t' }); res.end(ts()); }
    else { res.writeHead(403); res.end('Forbidden'); }
  });
  const url = `http://127.0.0.2:${s.address().port}/live/u/p/1.ts`;
  const r = await stream.check(url);
  s.close();
  assert.equal(r.ok, true);
  assert.equal(r.changed, true);
  assert.match(net.getUserAgent(url), /VLC/);
  assert.match(stream.args({ url, mode: 'copy' }).join(' '), /VLC/);
});

test('a refusal for every player is reported with its HTTP status', async () => {
  const s = await serve((req, res) => { res.writeHead(458); res.end('Max connections'); });
  const r = await stream.check(`http://127.0.0.2:${s.address().port}/live/u/p/2.ts`);
  s.close();
  assert.equal(r.ok, false);
  assert.equal(r.status, 458);
  assert.equal(r.why, 'HTTP 458');
});
