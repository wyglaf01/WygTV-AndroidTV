package com.wygtv.tv;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A tiny web server on 127.0.0.1 that makes each Stalker portal look like an Xtream Codes server, so Live TV,
 * the TV guide, Movies, Series, Search, Favorites and the player all work for portals without changes:
 *
 *   /stalker/{playlist id}/player_api.php?…&action=…   → Xtream answers built from the portal
 *   /stalker/{playlist id}/live|movie|series/u/p/{id}.ext → 302 to a fresh create_link address
 *
 * Lists are kept in memory and on disk (cacheDir) for a while so the portal isn't asked again on every screen.
 */
final class StalkerServer {
    static final int PORT = 38617;
    private static final long LIVE_MAX_AGE = 3 * 3600_000L, VOD_MAX_AGE = 12 * 3600_000L, EPG_MAX_AGE = 15 * 60_000L;
    private static final int MAX_PAGES_CATEGORY = 80, MAX_PAGES_ALL = 25;

    private static volatile boolean started;
    private static Context app;
    private static final ExecutorService WORKERS = Executors.newFixedThreadPool(12);

    /** Portal sessions by playlist id; a changed portal / MAC gets a new session. */
    private static final Map<String, Stalker> SESSIONS = new ConcurrentHashMap<>();
    private static final Map<String, String> SESSION_KEYS = new ConcurrentHashMap<>();
    /** Playlists being added (not saved yet), so the add form can test them. */
    private static final Map<String, JSONObject> PENDING = new ConcurrentHashMap<>();
    /** Per playlist: "live" channels, "v:id" / "s:id" / "e:id" entries with the cmd that plays them. */
    private static final Map<String, Data> DATA = new ConcurrentHashMap<>();
    private static final Map<String, Object[]> EPG = new ConcurrentHashMap<>();

    private static final class Data {
        JSONArray live; long liveAt;
        JSONArray liveCats; long liveCatsAt;
        JSONObject cmds; boolean cmdsDirty;
        Boolean seriesModule;
    }

    static synchronized void start(Context c) {
        app = c.getApplicationContext();
        if (started) return;
        started = true;
        Thread t = new Thread(() -> {
            try (ServerSocket ss = new ServerSocket(PORT, 50, InetAddress.getByName("127.0.0.1"))) {
                while (true) {
                    Socket s = ss.accept();
                    WORKERS.execute(() -> handle(s));
                }
            } catch (Exception e) { started = false; }
        }, "stalker-server");
        t.setDaemon(true);
        t.start();
    }

    /** Lets the add / edit form test a portal before it is saved. */
    static void pending(JSONObject p) { PENDING.put(p.optString("id"), p); forget(p.optString("id")); }

    static void donePending(String id) { PENDING.remove(id); }

    /** Drops a playlist's session and lists (after an edit, a delete or Refresh). */
    static void forget(String id) {
        SESSIONS.remove(id);
        SESSION_KEYS.remove(id);
        DATA.remove(id);
        if (app != null) for (String n : new String[]{"live", "vod", "series"}) new File(app.getCacheDir(), "stalker_" + n + "_" + safe(id) + ".json").delete();
    }

    // ------------------------------------------------------------------ http

    private static void handle(Socket s) {
        try (Socket sock = s) {
            sock.setSoTimeout(15000);
            BufferedReader in = new BufferedReader(new InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8));
            String line = in.readLine();
            if (line == null) return;
            String h;
            while ((h = in.readLine()) != null && !h.isEmpty()) { /* headers aren't needed */ }
            String[] req = line.split(" ");
            if (req.length < 2) return;
            boolean head = req[0].equals("HEAD");
            String target = req[1];
            OutputStream out = sock.getOutputStream();
            try {
                route(target, head, out);
            } catch (Exception e) {
                String msg = e.getMessage() == null ? "Portal error" : e.getMessage();
                send(out, 502, "text/plain", msg.getBytes(StandardCharsets.UTF_8), null, head);
            }
        } catch (Exception ignored) { }
    }

    private static void send(OutputStream out, int code, String type, byte[] body, String location, boolean head) throws Exception {
        String status = code == 200 ? "OK" : code == 302 ? "Found" : code == 404 ? "Not Found" : "Bad Gateway";
        StringBuilder hd = new StringBuilder("HTTP/1.1 ").append(code).append(' ').append(status).append("\r\n")
                .append("Content-Type: ").append(type).append("; charset=utf-8\r\n")
                .append("Content-Length: ").append(body.length).append("\r\n")
                .append("Cache-Control: no-store\r\nConnection: close\r\n");
        if (location != null) hd.append("Location: ").append(location).append("\r\n");
        hd.append("\r\n");
        out.write(hd.toString().getBytes(StandardCharsets.UTF_8));
        if (!head) out.write(body);
        out.flush();
    }

    private static void route(String target, boolean head, OutputStream out) throws Exception {
        int q = target.indexOf('?');
        String path = q < 0 ? target : target.substring(0, q);
        Map<String, String> args = new HashMap<>();
        if (q >= 0) for (String part : target.substring(q + 1).split("&")) {
            int eq = part.indexOf('=');
            if (eq > 0) args.put(part.substring(0, eq), URLDecoder.decode(part.substring(eq + 1), "UTF-8"));
        }
        String[] seg = path.split("/");
        // "", "stalker", id, …
        if (seg.length < 4 || !seg[1].equals("stalker")) { send(out, 404, "text/plain", new byte[0], null, head); return; }
        String id = seg[2];
        JSONObject p = playlist(id);
        if (p == null) { send(out, 404, "text/plain", "Playlist not found".getBytes(StandardCharsets.UTF_8), null, head); return; }
        if (seg[3].equals("player_api.php")) {
            String body = api(id, p, args.containsKey("action") ? args.get("action") : "", args);
            send(out, 200, "application/json", body.getBytes(StandardCharsets.UTF_8), null, head);
            return;
        }
        if ((seg[3].equals("live") || seg[3].equals("movie") || seg[3].equals("series")) && seg.length >= 7) {
            String file = seg[6];
            int dot = file.lastIndexOf('.');
            String sid = URLDecoder.decode(dot > 0 ? file.substring(0, dot) : file, "UTF-8");
            String url = streamUrl(id, p, seg[3], sid);
            send(out, 302, "text/plain", new byte[0], url, head);
            return;
        }
        send(out, 404, "text/plain", new byte[0], null, head);
    }

    // ------------------------------------------------------------------ playlists and sessions

    private static JSONObject playlist(String id) {
        JSONObject p = PENDING.get(id);
        if (p != null) return p;
        if (app == null) return null;
        try {
            JSONArray l = new JSONArray(app.getSharedPreferences("wygtv", Context.MODE_PRIVATE).getString("playlists", "[]"));
            for (int i = 0; i < l.length(); i++) { JSONObject o = l.optJSONObject(i); if (o != null && id.equals(o.optString("id")) && Stalker.is(o)) return o; }
        } catch (Exception ignored) { }
        return null;
    }

    private static Stalker session(String id, JSONObject p) {
        String key = p.optString("portal") + "|" + p.optString("mac") + "|" + p.optString("sn") + "|" + p.optString("device_id");
        Stalker s = SESSIONS.get(id);
        if (s == null || !key.equals(SESSION_KEYS.get(id))) {
            if (s != null) DATA.remove(id);
            s = new Stalker(p);
            SESSIONS.put(id, s);
            SESSION_KEYS.put(id, key);
        }
        return s;
    }

    private static Data data(String id) {
        Data d = DATA.get(id);
        if (d == null) { d = new Data(); DATA.put(id, d); }
        return d;
    }

    // ------------------------------------------------------------------ Xtream answers

    private static String api(String id, JSONObject p, String action, Map<String, String> args) throws Exception {
        Stalker s = session(id, p);
        Data d = data(id);
        String cat = args.containsKey("category_id") ? args.get("category_id") : "";
        switch (action) {
            case "": return account(s).toString();
            case "get_live_categories": return liveCategories(s, d).toString();
            case "get_live_streams": {
                JSONArray all = liveChannels(id, s, d), out = new JSONArray();
                for (int i = 0; i < all.length(); i++) { JSONObject o = all.optJSONObject(i); if (o != null && (cat.isEmpty() || cat.equals(o.optString("category_id")))) out.put(o); }
                return out.toString();
            }
            case "get_short_epg": case "get_simple_data_table": {
                int limit = 4;
                try { limit = Integer.parseInt(args.containsKey("limit") ? args.get("limit") : "4"); } catch (NumberFormatException ignored) { }
                return new JSONObject().put("epg_listings", epg(id, s, args.containsKey("stream_id") ? args.get("stream_id") : "", limit)).toString();
            }
            case "get_vod_categories": return categories(s, "vod").toString();
            case "get_series_categories": return categories(s, seriesModule(s, d) ? "series" : "vod").toString();
            case "get_vod_streams": return vodList(id, s, d, false, cat).toString();
            case "get_series": return vodList(id, s, d, true, cat).toString();
            case "get_vod_info": return vodInfo(id, d, args.containsKey("vod_id") ? args.get("vod_id") : "").toString();
            case "get_series_info": return seriesInfo(id, s, d, args.containsKey("series_id") ? args.get("series_id") : "").toString();
            default: return "[]";
        }
    }

    /** The Xtream login answer (user_info + server_info), from the portal's account info when it has some. */
    private static JSONObject account(Stalker s) throws Exception {
        s.signIn();
        String exp = "";
        try {
            Object js = s.call("type=account_info&action=get_main_info");
            if (js instanceof JSONObject) {
                JSONObject j = (JSONObject) js;
                exp = Stalker.expiry(j.optString("end_date", j.optString("phone")));
            }
        } catch (Exception ignored) { }
        return new JSONObject()
                .put("user_info", new JSONObject().put("auth", 1).put("status", "Active").put("username", s.mac).put("exp_date", exp))
                .put("server_info", new JSONObject().put("url", s.rootUrl()).put("timezone", java.util.TimeZone.getDefault().getID()));
    }

    private static JSONArray liveCategories(Stalker s, Data d) throws Exception {
        if (d.liveCats != null && System.currentTimeMillis() - d.liveCatsAt < LIVE_MAX_AGE) return d.liveCats;
        JSONArray g = s.callArray("type=itv&action=get_genres"), out = new JSONArray();
        for (int i = 0; i < g.length(); i++) {
            JSONObject o = g.optJSONObject(i);
            if (o == null || o.optString("id").equals("*") || o.optString("id").isEmpty()) continue;
            out.put(new JSONObject().put("category_id", o.optString("id")).put("category_name", o.optString("title", o.optString("alias"))).put("parent_id", 0));
        }
        d.liveCats = out;
        d.liveCatsAt = System.currentTimeMillis();
        return out;
    }

    private static JSONArray liveChannels(String id, Stalker s, Data d) throws Exception {
        long now = System.currentTimeMillis();
        if (d.live != null && now - d.liveAt < LIVE_MAX_AGE) return d.live;
        File f = cacheFile("live", id);
        if (d.live == null && f.exists() && now - f.lastModified() < LIVE_MAX_AGE) {
            try { d.live = new JSONArray(read(f)); d.liveAt = f.lastModified(); return d.live; } catch (Exception ignored) { }
        }
        JSONArray raw = new JSONArray();
        try { raw = s.callArray("type=itv&action=get_all_channels"); } catch (Exception ignored) { }
        if (raw.length() == 0) {
            // Some portals have no get_all_channels: read each genre's pages.
            JSONArray cats = liveCategories(s, d);
            for (int i = 0; i < cats.length(); i++) {
                String g = cats.optJSONObject(i).optString("category_id");
                JSONArray part = s.pages("type=itv&action=get_ordered_list&genre=" + Stalker.enc(g) + "&force_ch_link_check=&fav=0&sortby=number&hd=0", MAX_PAGES_CATEGORY);
                for (int k = 0; k < part.length(); k++) { JSONObject o = part.optJSONObject(k); if (o != null) { if (o.optString("tv_genre_id").isEmpty()) o.put("tv_genre_id", g); raw.put(o); } }
            }
        }
        String root = s.rootUrl();
        JSONArray out = new JSONArray();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < raw.length(); i++) {
            JSONObject o = raw.optJSONObject(i);
            if (o == null || !seen.add(o.optString("id"))) continue;
            out.put(new JSONObject()
                    .put("num", o.optString("number", String.valueOf(i + 1)))
                    .put("name", o.optString("name"))
                    .put("stream_type", "live")
                    .put("stream_id", o.optString("id"))
                    .put("stream_icon", Stalker.absolute(root, o.optString("logo")))
                    .put("epg_channel_id", o.optString("xmltv_id"))
                    .put("category_id", o.optString("tv_genre_id"))
                    .put("tv_archive", 0)
                    .put("container_extension", "ts")
                    .put("_cmd", o.optString("cmd")));
        }
        if (out.length() > 0) write(f, out.toString());
        d.live = out;
        d.liveAt = now;
        return out;
    }

    private static JSONArray epg(String id, Stalker s, String channel, int limit) throws Exception {
        String key = id + "|" + channel;
        Object[] have = EPG.get(key);
        JSONArray progs;
        if (have != null && System.currentTimeMillis() - (Long) have[0] < EPG_MAX_AGE) progs = (JSONArray) have[1];
        else {
            progs = s.callArray("type=itv&action=get_short_epg&ch_id=" + Stalker.enc(channel) + "&size=" + Math.max(10, limit));
            EPG.put(key, new Object[]{System.currentTimeMillis(), progs});
        }
        JSONArray out = new JSONArray();
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT);
        long nowSec = System.currentTimeMillis() / 1000;
        for (int i = 0; i < progs.length() && out.length() < limit; i++) {
            JSONObject o = progs.optJSONObject(i);
            if (o == null) continue;
            long start = o.optLong("start_timestamp", 0), stop = o.optLong("stop_timestamp", 0);
            if (start <= 0 || stop <= start || stop < nowSec) continue;
            out.put(new JSONObject()
                    .put("title", b64(o.optString("name"))).put("description", b64(o.optString("descr")))
                    .put("start", f.format(new java.util.Date(start * 1000))).put("end", f.format(new java.util.Date(stop * 1000)))
                    .put("start_timestamp", String.valueOf(start)).put("stop_timestamp", String.valueOf(stop)));
        }
        return out;
    }

    private static boolean seriesModule(Stalker s, Data d) {
        if (d.seriesModule == null) {
            boolean has;
            try { has = s.callArray("type=series&action=get_categories").length() > 0; } catch (Exception e) { has = false; }
            d.seriesModule = has;
        }
        return d.seriesModule;
    }

    private static JSONArray categories(Stalker s, String type) throws Exception {
        JSONArray g = s.callArray("type=" + type + "&action=get_categories"), out = new JSONArray();
        for (int i = 0; i < g.length(); i++) {
            JSONObject o = g.optJSONObject(i);
            if (o == null || o.optString("id").equals("*") || o.optString("id").isEmpty()) continue;
            out.put(new JSONObject().put("category_id", o.optString("id")).put("category_name", o.optString("title", o.optString("alias"))).put("parent_id", 0));
        }
        return out;
    }

    /** Movies (series = false) or series of one category, or of every category when cat is empty. */
    private static JSONArray vodList(String id, Stalker s, Data d, boolean series, String cat) throws Exception {
        boolean module = series && seriesModule(s, d);
        String type = module ? "series" : "vod";
        File f = cat.isEmpty() ? cacheFile(series ? "series" : "vod", id) : null;
        if (f != null && f.exists() && System.currentTimeMillis() - f.lastModified() < VOD_MAX_AGE) {
            try { return new JSONArray(read(f)); } catch (Exception ignored) { }
        }
        JSONArray raw = new JSONArray();
        if (!cat.isEmpty()) raw = tag(s.pages("type=" + type + "&action=get_ordered_list&category=" + Stalker.enc(cat) + "&sortby=added", MAX_PAGES_CATEGORY), cat);
        else {
            JSONArray cats = categories(s, type);
            for (int i = 0; i < cats.length(); i++) {
                String c = cats.optJSONObject(i).optString("category_id");
                JSONArray part = tag(s.pages("type=" + type + "&action=get_ordered_list&category=" + Stalker.enc(c) + "&sortby=added", MAX_PAGES_ALL), c);
                for (int k = 0; k < part.length(); k++) raw.put(part.opt(k));
            }
        }
        String root = s.rootUrl();
        JSONObject cmds = cmds(id, d);
        JSONArray out = new JSONArray();
        for (int i = 0; i < raw.length(); i++) {
            JSONObject o = raw.optJSONObject(i);
            if (o == null) continue;
            JSONArray eps = o.optJSONArray("series");
            boolean isSeries = module || o.optInt("is_series", 0) == 1 || (eps != null && eps.length() > 0);
            if (isSeries != series) continue;
            String vid = o.optString("id"), poster = Stalker.absolute(root, o.optString("screenshot_uri", o.optString("cover_big")));
            String rating = o.optString("rating_imdb");
            if (rating.equalsIgnoreCase("n/a") || rating.equals("0")) rating = "";
            JSONObject x = new JSONObject().put("name", o.optString("name")).put("category_id", o.optString("_cat", o.optString("category_id")))
                    .put("rating", rating).put("year", o.optString("year")).put("plot", o.optString("description"))
                    .put("genre", o.optString("genres_str")).put("cast", o.optString("actors")).put("director", o.optString("director"))
                    .put("added", o.optString("added"));
            if (series) {
                x.put("series_id", vid).put("cover", poster).put("releaseDate", o.optString("year"));
                JSONObject keep = new JSONObject().put("cmd", o.optString("cmd")).put("module", module).put("item", x);
                if (eps != null) keep.put("eps", eps);
                synchronized (cmds) { cmds.put("s:" + vid, keep); }
            } else {
                x.put("stream_id", vid).put("stream_type", "movie").put("stream_icon", poster).put("container_extension", "mp4");
                synchronized (cmds) { cmds.put("v:" + vid, new JSONObject().put("cmd", o.optString("cmd")).put("item", x)); }
            }
            out.put(x);
        }
        d.cmdsDirty = true;
        saveCmds(id, d);
        if (f != null && out.length() > 0) write(f, out.toString());
        return out;
    }

    private static JSONArray tag(JSONArray list, String cat) throws Exception {
        for (int i = 0; i < list.length(); i++) { JSONObject o = list.optJSONObject(i); if (o != null) o.put("_cat", cat); }
        return list;
    }

    private static JSONObject vodInfo(String id, Data d, String vid) throws Exception {
        JSONObject keep = cmds(id, d).optJSONObject("v:" + vid);
        JSONObject item = keep == null ? new JSONObject() : keep.optJSONObject("item");
        if (item == null) item = new JSONObject();
        JSONObject info = new JSONObject().put("name", item.optString("name")).put("movie_image", item.optString("stream_icon"))
                .put("plot", item.optString("plot")).put("genre", item.optString("genre")).put("cast", item.optString("cast"))
                .put("director", item.optString("director")).put("rating", item.optString("rating")).put("releasedate", item.optString("year"));
        return new JSONObject().put("info", info).put("movie_data", new JSONObject().put("stream_id", vid).put("name", item.optString("name")).put("container_extension", "mp4"));
    }

    private static JSONObject seriesInfo(String id, Stalker s, Data d, String sid) throws Exception {
        JSONObject cmds = cmds(id, d);
        JSONObject keep = cmds.optJSONObject("s:" + sid);
        JSONObject item = keep == null ? null : keep.optJSONObject("item");
        if (item == null) item = new JSONObject();
        String cover = item.optString("cover");
        JSONObject episodes = new JSONObject();
        JSONArray seasons = new JSONArray();
        boolean module = keep == null ? seriesModule(s, d) : keep.optBoolean("module");
        if (module) {
            JSONArray ss = s.pages("type=series&action=get_ordered_list&movie_id=" + Stalker.enc(sid) + "&season_id=0&episode_id=0", 20);
            for (int i = 0; i < ss.length(); i++) {
                JSONObject season = ss.optJSONObject(i);
                if (season == null) continue;
                int num = number(season.optString("name"), i + 1);
                JSONArray list = new JSONArray(), eps = season.optJSONArray("series");
                if (eps != null && eps.length() > 0) {
                    for (int k = 0; k < eps.length(); k++) list.put(episode(cmds, season.optString("cmd"), eps.optString(k), num, "Episode " + eps.optString(k), cover));
                } else {
                    JSONArray es = s.pages("type=series&action=get_ordered_list&movie_id=" + Stalker.enc(sid) + "&season_id=" + Stalker.enc(season.optString("id")) + "&episode_id=0", 20);
                    for (int k = 0; k < es.length(); k++) {
                        JSONObject e = es.optJSONObject(k);
                        if (e == null) continue;
                        String n = e.optString("series_number", String.valueOf(k + 1));
                        list.put(episode(cmds, e.optString("cmd"), n, num, e.optString("name", "Episode " + n), cover));
                    }
                }
                if (list.length() == 0) continue;
                episodes.put(String.valueOf(num), list);
                seasons.put(new JSONObject().put("season_number", num).put("name", season.optString("name", "Season " + num)).put("episode_count", list.length()).put("cover", cover));
            }
        } else if (keep != null) {
            JSONArray eps = keep.optJSONArray("eps"), list = new JSONArray();
            if (eps != null) for (int k = 0; k < eps.length(); k++) list.put(episode(cmds, keep.optString("cmd"), eps.optString(k), 1, "Episode " + eps.optString(k), cover));
            if (list.length() > 0) {
                episodes.put("1", list);
                seasons.put(new JSONObject().put("season_number", 1).put("name", "Season 1").put("episode_count", list.length()).put("cover", cover));
            }
        }
        d.cmdsDirty = true;
        saveCmds(id, d);
        JSONObject info = new JSONObject().put("name", item.optString("name")).put("cover", cover).put("plot", item.optString("plot"))
                .put("genre", item.optString("genre")).put("cast", item.optString("cast")).put("director", item.optString("director"))
                .put("rating", item.optString("rating")).put("releaseDate", item.optString("year"));
        return new JSONObject().put("info", info).put("seasons", seasons).put("episodes", episodes);
    }

    private static JSONObject episode(JSONObject cmds, String cmd, String n, int season, String title, String cover) throws Exception {
        String eid = "e" + Stalker.hex("MD5", cmd + "|" + n).substring(0, 16).toLowerCase(java.util.Locale.ROOT);
        synchronized (cmds) { cmds.put("e:" + eid, new JSONObject().put("cmd", cmd).put("series", n)); }
        int num = number(n, 1);
        return new JSONObject().put("id", eid).put("episode_num", num).put("season", season).put("title", title)
                .put("container_extension", "mp4").put("info", new JSONObject().put("movie_image", cover));
    }

    private static int number(String text, int fallback) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)").matcher(text == null ? "" : text);
        if (m.find()) try { return Integer.parseInt(m.group(1)); } catch (NumberFormatException ignored) { }
        return fallback;
    }

    // ------------------------------------------------------------------ playing

    private static String streamUrl(String id, JSONObject p, String kind, String sid) throws Exception {
        Stalker s = session(id, p);
        Data d = data(id);
        if (kind.equals("live")) {
            JSONArray all = liveChannels(id, s, d);
            String cmd = null;
            for (int i = 0; i < all.length() && cmd == null; i++) { JSONObject o = all.optJSONObject(i); if (o != null && sid.equals(o.optString("stream_id"))) cmd = o.optString("_cmd"); }
            if (cmd == null) throw new Exception("Channel not found on the portal.");
            return s.link("itv", cmd, "", sid);
        }
        JSONObject cmds = cmds(id, d);
        if (kind.equals("movie")) {
            JSONObject keep = cmds.optJSONObject("v:" + sid);
            return s.link("vod", keep == null ? "/media/" + sid + ".mpg" : keep.optString("cmd"), "", sid);
        }
        JSONObject e = cmds.optJSONObject("e:" + sid);
        if (e == null) throw new Exception("Episode not found. Open the series again.");
        return s.link("vod", e.optString("cmd"), e.optString("series"), sid);
    }

    // ------------------------------------------------------------------ files

    private static JSONObject cmds(String id, Data d) {
        synchronized (d) {
            if (d.cmds == null) {
                File f = cacheFile("cmds", id);
                try { d.cmds = f.exists() ? new JSONObject(read(f)) : new JSONObject(); } catch (Exception e) { d.cmds = new JSONObject(); }
            }
            return d.cmds;
        }
    }

    private static void saveCmds(String id, Data d) {
        if (!d.cmdsDirty || d.cmds == null) return;
        String text;
        synchronized (d.cmds) { text = d.cmds.toString(); }
        d.cmdsDirty = false;
        write(new File(app.getFilesDir(), "stalker_cmds_" + safe(id) + ".json"), text);
    }

    private static File cacheFile(String name, String id) {
        // The cmd map lives in filesDir so favorites and My List keep playing after the cache is cleared.
        return new File(name.equals("cmds") ? app.getFilesDir() : app.getCacheDir(), "stalker_" + name + "_" + safe(id) + ".json");
    }

    private static String safe(String id) { return id.replaceAll("[^A-Za-z0-9_-]", "_"); }

    private static String read(File f) throws Exception {
        try (FileInputStream in = new FileInputStream(f)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    private static void write(File f, String text) {
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(text.getBytes(StandardCharsets.UTF_8)); } catch (Exception e) { return; }
        tmp.renameTo(f);
    }

    private static String b64(String s) { return android.util.Base64.encodeToString((s == null ? "" : s).getBytes(StandardCharsets.UTF_8), android.util.Base64.NO_WRAP); }

    /** Deletes a removed playlist's saved files. */
    static void deleteFiles(String id) {
        forget(id);
        if (app != null) new File(app.getFilesDir(), "stalker_cmds_" + safe(id) + ".json").delete();
    }
}
