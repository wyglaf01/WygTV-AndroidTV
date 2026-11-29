package com.wygtv.tv;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.net.URLEncoder;
import java.util.Locale;

/**
 * Series details from TVmaze (api.tvmaze.com): plot, genres, rating, runtime, cast, seasons, poster, IMDb id and the
 * network or streaming service the show is on. Free, needs no key, and its data is CC BY-SA (credited in About).
 * TVmaze allows about 20 calls every 10 seconds per address, so calls are spaced out.
 */
final class Tvmaze {
    private static final String API = "https://api.tvmaze.com/";
    private static final long KEEP_MS = 14L * 24 * 3600 * 1000, KEEP_MISS_MS = 2L * 24 * 3600 * 1000;
    private static long lastCall;

    private Tvmaze() { }

    /** Picks the search result to use: same year (±1) when the year is known, else an exact title, else the top one. */
    static JSONObject pick(JSONArray results, String title, String year) {
        if (results == null || results.length() == 0) return null;
        String want = XtreamProtocol.searchKey(title);
        JSONObject exact = null;
        for (int i = 0; i < results.length(); i++) {
            JSONObject r = results.optJSONObject(i);
            JSONObject s = r == null ? null : r.optJSONObject("show");
            if (s == null) continue;
            String y = Meta.yearOf(s.optString("premiered"));
            boolean sameName = XtreamProtocol.searchKey(s.optString("name")).equals(want);
            if (!year.isEmpty()) {
                if (!y.isEmpty() && Math.abs(Integer.parseInt(y) - Integer.parseInt(year)) <= 1) return s;
            } else if (sameName && exact == null) exact = s;
        }
        if (!year.isEmpty()) return null;
        if (exact != null) return exact;
        JSONObject top = results.optJSONObject(0);
        return top == null ? null : top.optJSONObject("show");
    }

    /** The meta object from a TVmaze /shows/{id}?embed[]=cast&embed[]=seasons answer. */
    static JSONObject fromShow(JSONObject s) {
        JSONObject meta = new JSONObject();
        put(meta, "title", s.optString("name"));
        put(meta, "year", Meta.yearOf(s.optString("premiered")));
        int runtime = s.optInt("runtime", 0);
        if (runtime <= 0) runtime = s.optInt("averageRuntime", 0);
        if (runtime > 0) put(meta, "runtime", String.valueOf(runtime));
        JSONObject rating = s.optJSONObject("rating");
        if (rating != null && rating.optDouble("average", 0) > 0) {
            put(meta, "rating", String.format(Locale.US, "%.1f", rating.optDouble("average")));
            put(meta, "rating_source", "TVmaze");
        }
        JSONArray genres = s.optJSONArray("genres");
        StringBuilder g = new StringBuilder();
        for (int i = 0; genres != null && i < genres.length() && i < 4; i++) { if (g.length() > 0) g.append(", "); g.append(genres.optString(i)); }
        put(meta, "genres", g.toString());
        put(meta, "plot", plain(s.optString("summary")));
        JSONObject image = s.optJSONObject("image");
        if (image != null) put(meta, "poster", image.optString("original", image.optString("medium")));
        JSONObject ext = s.optJSONObject("externals");
        if (ext != null && ext.optString("imdb").startsWith("tt")) put(meta, "imdb", ext.optString("imdb"));
        JSONObject web = s.optJSONObject("webChannel"), net = s.optJSONObject("network");
        if (web != null && !web.optString("name").isEmpty()) { put(meta, "network", web.optString("name")); put(meta, "network_kind", "streaming"); }
        else if (net != null && !net.optString("name").isEmpty()) { put(meta, "network", net.optString("name")); put(meta, "network_kind", "TV network"); }
        JSONObject embedded = s.optJSONObject("_embedded");
        JSONArray cast = embedded == null ? null : embedded.optJSONArray("cast");
        StringBuilder c = new StringBuilder();
        for (int i = 0, n = 0; cast != null && i < cast.length() && n < 6; i++) {
            JSONObject p = cast.optJSONObject(i) == null ? null : cast.optJSONObject(i).optJSONObject("person");
            String name = p == null ? "" : p.optString("name");
            if (name.isEmpty() || c.indexOf(name) >= 0) continue;
            if (c.length() > 0) c.append(", ");
            c.append(name);
            n++;
        }
        put(meta, "cast", c.toString());
        JSONArray seasons = embedded == null ? null : embedded.optJSONArray("seasons");
        if (seasons != null && seasons.length() > 0) put(meta, "seasons", String.valueOf(seasons.length()));
        if (s.optInt("id", 0) > 0) put(meta, "tvmaze_id", String.valueOf(s.optInt("id")));
        return meta;
    }

    /** TVmaze's HTML summary as plain text. */
    static String plain(String html) {
        if (html == null || html.isEmpty() || "null".equals(html)) return "";
        String s = html.replaceAll("(?i)<br\\s*/?>|</p>\\s*<p>", "\n").replaceAll("<[^>]+>", "");
        s = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ");
        return s.replaceAll("[ \\t]+", " ").trim();
    }

    /**
     * TVmaze meta for a series, by searching the cleaned title (and year when known). Cached on disk for two weeks
     * (misses for two days). Null on no match. Call off the UI thread.
     */
    static JSONObject lookup(Context c, String title, String year) {
        if (title == null || title.trim().isEmpty()) return null;
        File cache = new File(c.getCacheDir(), "tvmaze/" + M3u.idFor("v1|" + title + "|" + year) + ".json");
        JSONObject saved = Meta.cached(cache, KEEP_MS, KEEP_MISS_MS);
        if (saved != null) return saved.optBoolean("miss") ? null : saved.optJSONObject("meta");
        try {
            JSONArray results = new JSONArray(get("search/shows?q=" + URLEncoder.encode(title, "UTF-8")));
            JSONObject hit = pick(results, title, year);
            if (hit == null && !year.isEmpty()) hit = pick(results, title, "");
            if (hit == null || hit.optInt("id", 0) <= 0) { Meta.save(cache, null); return null; }
            JSONObject meta = fromShow(new JSONObject(get("shows/" + hit.optInt("id") + "?embed[]=cast&embed[]=seasons")));
            Meta.save(cache, meta);
            return meta;
        } catch (java.io.FileNotFoundException notFound) {
            Meta.save(cache, null);
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String get(String path) throws Exception {
        synchronized (Tvmaze.class) {
            long wait = lastCall + 550 - System.currentTimeMillis();
            if (wait > 0) Thread.sleep(wait);
            lastCall = System.currentTimeMillis();
        }
        java.net.HttpURLConnection conn = Library.open(API + path, 15000);
        conn.setRequestProperty("Accept", "application/json");
        try {
            int code = conn.getResponseCode();
            if (code == 404) throw new java.io.FileNotFoundException(path);
            if (code != 200) throw new java.io.IOException("TVmaze answered " + code);
            return Meta.read(conn.getInputStream());
        } finally { conn.disconnect(); }
    }

    private static void put(JSONObject o, String k, String v) {
        if (v == null) return;
        v = v.trim();
        if (v.isEmpty() || v.equals("null")) return;
        try { o.put(k, v); } catch (Exception ignored) { }
    }
}
