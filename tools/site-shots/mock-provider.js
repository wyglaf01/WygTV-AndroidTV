'use strict';
/**
 * Pretend provider for the website / store screenshots (site-shots.yml). Everything it serves is made up or
 * Creative Commons: fictional channel names and programmes, Blender open-movie titles with drawn title cards
 * (never real posters), and one Creative Commons clip for every stream.
 *   node mock-provider.js <port> <assetsDir> <baseUrl>
 * Log in with server <baseUrl>, username demo, password demo.
 */
const http = require('http');
const fs = require('fs');
const path = require('path');
const zlib = require('zlib');

const port = +(process.argv[2] || 8765);
const dir = process.argv[3] || path.join(__dirname, 'out');
const base = process.argv[4] || `http://127.0.0.1:${port}`;
const data = JSON.parse(fs.readFileSync(path.join(__dirname, 'demo-data.json'), 'utf8'));

const liveCats = data.liveCategories.map((n, i) => ({ category_id: String(i + 1), category_name: n }));
const streams = data.channels.map((c, i) => ({
  num: i + 1, name: c.name, stream_id: 100 + i, stream_icon: `${base}/logo/${i}.png`, epg_channel_id: `ch${i}.demo`,
  category_id: String(data.liveCategories.indexOf(c.cat) + 1), stream_type: 'live', added: '1764000000',
}));
const vodCats = data.movieCategories.map((n, i) => ({ category_id: String(10 + i), category_name: n }));
const movies = data.movies.map((m, i) => ({
  num: i + 1, stream_id: 500 + i, name: `${m.title} (${m.year})`, stream_icon: `${base}/poster/m${i}.png`, rating: m.rating,
  category_id: String(10 + data.movieCategories.indexOf(m.cat)), added: String(1764000000 - i * 86400), container_extension: 'mp4', stream_type: 'movie',
}));
const seriesCats = data.seriesCategories.map((n, i) => ({ category_id: String(20 + i), category_name: n }));
const series = data.series.map((s, i) => ({
  num: i + 1, series_id: 900 + i, name: `${s.title} (${s.year})`, cover: `${base}/poster/s${i}.png`, rating: s.rating,
  category_id: String(20 + data.seriesCategories.indexOf(s.cat)), plot: s.plot, releaseDate: `${s.year}-03-01`, genre: s.cat,
  last_modified: String(1764000000 - i * 86400),
}));

function programmes(i) {
  const now = Date.now();
  const start = Math.floor(now / 1800e3) * 1800e3 - 3 * 3600e3;
  const shows = data.shows[data.channels[i].cat] || data.shows.News;
  const out = [];
  let t = start, k = i;
  while (t < now + 30 * 3600e3) {
    const len = [30, 60, 90, 45, 60][k % 5] * 60e3;
    const title = shows[k % shows.length];
    out.push({ start: t, stop: t + len, title, desc: `${title} on ${data.channels[i].name}. A made-up programme for the WygTV demo.` });
    t += len; k++;
  }
  return out;
}

function xmltv() {
  const fmt = (t) => new Date(t).toISOString().replace(/[-:T]/g, '').slice(0, 14) + ' +0000';
  const esc = (s) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;');
  let x = '<?xml version="1.0" encoding="UTF-8"?>\n<tv>\n';
  streams.forEach((s, i) => { x += `<channel id="${s.epg_channel_id}"><display-name>${esc(data.channels[i].name)}</display-name></channel>\n`; });
  streams.forEach((s, i) => programmes(i).forEach((p) => {
    x += `<programme start="${fmt(p.start)}" stop="${fmt(p.stop)}" channel="${s.epg_channel_id}"><title>${esc(p.title)}</title><desc>${esc(p.desc)}</desc></programme>\n`;
  }));
  return x + '</tv>\n';
}

function shortEpg(streamId, limit) {
  const i = +streamId - 100;
  if (!data.channels[i]) return { epg_listings: [] };
  const now = Date.now();
  const b64 = (s) => Buffer.from(s, 'utf8').toString('base64');
  const two = (n) => String(n).padStart(2, '0');
  const fmt = (t) => { const d = new Date(t); return `${d.getUTCFullYear()}-${two(d.getUTCMonth() + 1)}-${two(d.getUTCDate())} ${two(d.getUTCHours())}:${two(d.getUTCMinutes())}:00`; };
  const list = programmes(i).filter((p) => p.stop > now).slice(0, limit || 4);
  return { epg_listings: list.map((p, n) => ({ id: String(i * 1000 + n), epg_id: `ch${i}.demo`, channel_id: `ch${i}.demo`, lang: 'en',
    title: b64(p.title), description: b64(p.desc), start: fmt(p.start), end: fmt(p.stop),
    start_timestamp: String(p.start / 1000), stop_timestamp: String(p.stop / 1000), now_playing: p.start <= now ? 1 : 0 })) };
}

const guide = zlib.gzipSync(xmltv());

function send(res, code, body, type) {
  res.writeHead(code, { 'Content-Type': type || 'application/json', 'Access-Control-Allow-Origin': '*' });
  res.end(typeof body === 'string' || Buffer.isBuffer(body) ? body : JSON.stringify(body));
}

function file(req, res, p, type) {
  if (!fs.existsSync(p)) return send(res, 404, 'missing ' + path.basename(p), 'text/plain');
  const size = fs.statSync(p).size;
  const m = /bytes=(\d+)-(\d*)/.exec(req.headers.range || '');
  if (m) {
    const s = +m[1], e = m[2] ? +m[2] : size - 1;
    res.writeHead(206, { 'Content-Type': type, 'Content-Range': `bytes ${s}-${e}/${size}`, 'Content-Length': e - s + 1, 'Accept-Ranges': 'bytes' });
    fs.createReadStream(p, { start: s, end: e }).pipe(res);
  } else {
    res.writeHead(200, { 'Content-Type': type, 'Content-Length': size, 'Accept-Ranges': 'bytes' });
    fs.createReadStream(p).pipe(res);
  }
}

http.createServer((req, res) => {
  const u = new URL(req.url, base);
  const q = u.searchParams;
  const p = u.pathname;
  console.log(req.method, req.url);
  if (p === '/player_api.php') {
    if (q.get('username') !== 'demo' || q.get('password') !== 'demo') return send(res, 200, { user_info: { auth: 0 } });
    switch (q.get('action')) {
      case null: return send(res, 200, { user_info: { auth: 1, status: 'Active', exp_date: null, allowed_output_formats: ['m3u8', 'ts'] }, server_info: { url: u.hostname, port: String(port) } });
      case 'get_live_categories': return send(res, 200, liveCats);
      case 'get_live_streams': return send(res, 200, q.get('category_id') ? streams.filter((s) => s.category_id === q.get('category_id')) : streams);
      case 'get_vod_categories': return send(res, 200, vodCats);
      case 'get_vod_streams': return send(res, 200, q.get('category_id') ? movies.filter((s) => s.category_id === q.get('category_id')) : movies);
      case 'get_vod_info': {
        const i = +q.get('vod_id') - 500, m = data.movies[i] || data.movies[0];
        return send(res, 200, { info: { plot: m.plot, genre: m.cat, releasedate: `${m.year}-01-01`, duration_secs: 52, duration: '00:00:52', rating: m.rating, movie_image: `${base}/poster/m${i}.png` }, movie_data: { stream_id: 500 + i, name: m.title, container_extension: 'mp4' } });
      }
      case 'get_series_categories': return send(res, 200, seriesCats);
      case 'get_series': return send(res, 200, q.get('category_id') ? series.filter((s) => s.category_id === q.get('category_id')) : series);
      case 'get_series_info': {
        const id = q.get('series_id'), s = data.series[+id - 900] || data.series[0];
        return send(res, 200, {
          info: { name: s.title, plot: s.plot, cover: `${base}/poster/s${+id - 900}.png`, genre: s.cat, releaseDate: `${s.year}-03-01`, rating: s.rating },
          seasons: [{ season_number: 1, name: 'Season 1' }, { season_number: 2, name: 'Season 2' }],
          episodes: {
            1: [1, 2, 3, 4].map((e) => ({ id: `${id}0${e}`, episode_num: e, season: 1, title: `${s.title} S01E0${e}`, container_extension: 'mp4', info: { plot: 'A made-up episode for the WygTV demo.', duration_secs: 52 } })),
            2: [1, 2, 3].map((e) => ({ id: `${id}1${e}`, episode_num: e, season: 2, title: `${s.title} S02E0${e}`, container_extension: 'mp4', info: { plot: 'A made-up episode for the WygTV demo.', duration_secs: 52 } })),
          },
        });
      }
      case 'get_short_epg': case 'get_simple_data_table': return send(res, 200, shortEpg(q.get('stream_id'), +q.get('limit') || 4));
      default: return send(res, 200, []);
    }
  }
  if (p === '/xmltv.php') return send(res, 200, guide, 'application/gzip');
  let m = /^\/(logo|poster)\/(\w+)\.png$/.exec(p);
  if (m) return file(req, res, path.join(dir, m[1], m[2] + '.png'), 'image/png');
  m = /^\/live\/demo\/demo\/(\d+)\.(ts|m3u8)$/.exec(p);
  if (m) {
    if (m[2] === 'm3u8') return send(res, 200, `#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:60\n#EXT-X-MEDIA-SEQUENCE:0\n#EXTINF:52.0,\n${base}/media/live.ts\n`, 'application/vnd.apple.mpegurl');
    return file(req, res, path.join(dir, 'media', 'live.ts'), 'video/mp2t');
  }
  if (p === '/media/live.ts') return file(req, res, path.join(dir, 'media', 'live.ts'), 'video/mp2t');
  if (/^\/(movie|series)\/demo\/demo\/\d+\.\w+$/.test(p)) return file(req, res, path.join(dir, 'media', 'movie.mp4'), 'video/mp4');
  send(res, 404, 'not found', 'text/plain');
}).listen(port, '0.0.0.0', () => console.log(`Demo provider on ${base} (demo / demo)`));
