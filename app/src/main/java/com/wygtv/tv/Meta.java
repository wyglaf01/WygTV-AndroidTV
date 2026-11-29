package com.wygtv.tv;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Movie and series details (poster, plot, rating, cast, year...) for the details screen. The provider's own
 * get_vod_info / get_series_info answer is always used; for series {@link Tvmaze} (free, no key) fills in what the
 * provider left out, and for both {@link Omdb} adds IMDb / Rotten Tomatoes / Metacritic ratings when its key is set.
 *
 * Every source is turned into the same flat "meta" object: title, year, runtime (minutes), rating, rating_source,
 * cert, genres, tagline, plot, director, director_label, cast, poster, backdrop, seasons, imdb, network.
 */
final class Meta {
    private Meta() { }

    // ------------------------------------------------------------------ titles

    private static final Pattern LEAD_TAGS = Pattern.compile("^\\s*(?:[\\[|(][^\\]|)]{1,12}[\\]|)]\\s*[-:|]?\\s*)+");
    private static final Pattern LEAD_LANG = Pattern.compile("^\\s*[A-Z]{2,3}(?:[-/][A-Z0-9]{2,3})?\\s*[-:|]\\s+");
    private static final Pattern YEAR_BRACKETS = Pattern.compile("[(\\[]\\s*((?:19|20)\\d\\d)\\s*[)\\]]");
    private static final Pattern YEAR_TAIL = Pattern.compile("(?:\\s+-\\s*|\\s+)((?:19|20)\\d\\d)\\s*$");
    private static final Pattern BRACKETS = Pattern.compile("[(\\[][^)\\]]*[)\\]]");
    private static final Pattern QUALITY = Pattern.compile("(?i)(?<![\\p{L}\\d])(?:4k|8k|uhd|fhd|hd|sd|hdr10?|hdr|dv|hevc|h\\.?26[45]|x26[45]|2160p|1080p|720p|480p|multi|multisub|vostfr|vost|dual|dubbed|subbed|imax)(?![\\p{L}\\d])");

    /** "EN - The Batman (2022) 4K" → {"The Batman", "2022"}. The year is "" when the name has none. */
    static String[] cleanTitle(String raw) {
        String s = raw == null ? "" : raw.replace('_', ' ').replace('.', ' ').trim();
        s = LEAD_TAGS.matcher(s).replaceFirst("");
        s = LEAD_LANG.matcher(s).replaceFirst("");
        String year = "";
        Matcher m = YEAR_BRACKETS.matcher(s);
        if (m.find()) { year = m.group(1); s = s.substring(0, m.start()) + " " + s.substring(m.end()); }
        s = BRACKETS.matcher(s).replaceAll(" ");
        s = QUALITY.matcher(s).replaceAll(" ");
        s = s.replaceAll("\\s+", " ").trim();
        if (year.isEmpty()) {
            m = YEAR_TAIL.matcher(s);
            if (m.find() && m.start() > 0) { year = m.group(1); s = s.substring(0, m.start()); }
        }
        s = s.replaceAll("^[\\s\\-:|•]+|[\\s\\-:|•]+$", "").trim();
        if (s.isEmpty()) s = raw == null ? "" : raw.trim();
        return new String[]{s, year};
    }

    // ------------------------------------------------------------------ provider (Xtream) info

    /** The meta object from a list item plus the provider's get_vod_info / get_series_info answer (may be null). */
    static JSONObject fromProvider(JSONObject item, JSONObject answer) {
        JSONObject info = answer == null ? null : answer.optJSONObject("info");
        if (info == null) info = new JSONObject();
        if (item == null) item = new JSONObject();
        JSONObject meta = new JSONObject();
        String[] clean = cleanTitle(item.optString("name", info.optString("name")));
        put(meta, "title", clean[0]);
        String year = first(info, "releasedate", "releaseDate", "release_date", "year");
        if (year.isEmpty()) year = item.optString("year", "");
        year = yearOf(year);
        put(meta, "year", year.isEmpty() ? clean[1] : year);
        int runtime = 0;
        int secs = info.optInt("duration_secs", 0);
        if (secs > 0) runtime = secs / 60;
        else runtime = minutes(first(info, "duration", "episode_run_time", "runtime"));
        if (runtime > 0) put(meta, "runtime", String.valueOf(runtime));
        put(meta, "rating", rating(first(info, "rating")));
        if (meta.optString("rating").isEmpty()) put(meta, "rating", rating(item.optString("rating", "")));
        if (!meta.optString("rating").isEmpty()) put(meta, "rating_source", "provider");
        put(meta, "genres", first(info, "genre", "genres"));
        put(meta, "plot", first(info, "plot", "description", "overview"));
        put(meta, "director", first(info, "director"));
        put(meta, "director_label", "Director");
        put(meta, "cast", first(info, "cast", "actors"));
        put(meta, "cert", first(info, "mpaa_rating", "age", "certification"));
        put(meta, "poster", url(first(info, "movie_image", "cover_big", "cover")));
        if (meta.optString("poster").isEmpty()) put(meta, "poster", url(first(item, "stream_icon", "cover")));
        put(meta, "backdrop", url(firstOf(info.opt("backdrop_path"))));
        if (meta.optString("backdrop").isEmpty()) put(meta, "backdrop", url(firstOf(item.opt("backdrop_path"))));
        JSONArray seasons = answer == null ? null : answer.optJSONArray("seasons");
        JSONObject episodes = answer == null ? null : answer.optJSONObject("episodes");
        int count = seasons != null && seasons.length() > 0 ? seasons.length() : episodes != null ? episodes.length() : 0;
        if (count > 0) put(meta, "seasons", String.valueOf(count));
        String id = digits(first(info, "tmdb_id", "tmdb"));
        if (id.isEmpty()) id = digits(first(item, "tmdb_id", "tmdb"));
        put(meta, "tmdb_id", id);
        put(meta, "trailer", youtubeKey(first(info, "youtube_trailer", "trailer")));
        return meta;
    }

    /**
     * The YouTube video id in a provider's trailer field, which may be a bare id ("dQw4w9WgXcQ") or a full
     * youtube.com / youtu.be link. Empty when there's none.
     */
    static String youtubeKey(String s) {
        if (s == null) return "";
        s = s.trim();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?:v=|youtu\\.be/|embed/|shorts/)([A-Za-z0-9_-]{11})").matcher(s);
        if (m.find()) return m.group(1);
        return s.matches("[A-Za-z0-9_-]{11}") ? s : "";
    }

    /** The provider's meta with every non-empty value from another source laid over it; the list title stays the provider's. */
    static JSONObject merge(JSONObject provider, JSONObject more, String source) {
        JSONObject out = new JSONObject();
        try {
            if (provider != null) for (java.util.Iterator<String> k = provider.keys(); k.hasNext(); ) { String n = k.next(); out.put(n, provider.opt(n)); }
            if (more != null) for (java.util.Iterator<String> k = more.keys(); k.hasNext(); ) {
                String n = k.next();
                if (n.equals("title") && !out.optString("title").isEmpty()) continue;
                if (n.equals("director_label") && more.optString("director").isEmpty()) continue;
                String v = more.optString(n);
                if (!v.isEmpty()) out.put(n, v);
            }
            if (more != null) out.put("source", source);
        } catch (Exception ignored) { }
        return out;
    }

    // ------------------------------------------------------------------ network (off the UI thread)


    /** A saved answer ({"saved", "meta"} or {"saved", "miss"}) still fresh enough to use, else null. */
    static JSONObject cached(File cache, long keepMs, long keepMissMs) {
        try {
            if (!cache.exists()) return null;
            JSONObject saved = new JSONObject(read(new java.io.FileInputStream(cache)));
            long age = System.currentTimeMillis() - saved.optLong("saved");
            return age < (saved.optBoolean("miss") ? keepMissMs : keepMs) ? saved : null;
        } catch (Exception e) { return null; }
    }

    /** Series always (TVmaze needs no key); movies only when an OMDb key is set. */
    static boolean enabled(Context c, String type) { return "series".equals(type) || !Omdb.key(c).isEmpty(); }

    /**
     * The provider's meta plus TVmaze (series) and then OMDb's IMDb / Rotten Tomatoes / Metacritic ratings (when
     * its key is set). Off the UI thread. Null when neither found the title.
     */
    static JSONObject enrich(Context c, String type, JSONObject provider, String rawName) {
        String[] clean = cleanTitle(rawName);
        String year = provider.optString("year", clean[1]);
        JSONObject t = "series".equals(type) ? Tvmaze.lookup(c, clean[0], year) : null;
        JSONObject m = t == null ? provider : merge(provider, t, "TVmaze");
        JSONObject o = Omdb.key(c).isEmpty() ? null : Omdb.lookup(c, type, m.optString("imdb"), clean[0], year);
        if (o != null) m = Omdb.merge(m, o);
        return t == null && o == null ? null : m;
    }


    /** This device's country code (US when unknown). */
    static String country() {
        String c = Locale.getDefault().getCountry();
        return c == null || c.length() != 2 ? "US" : c.toUpperCase(Locale.ROOT);
    }

    static String read(InputStream stream) throws java.io.IOException {
        try (InputStream in = stream) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    static void save(File cache, JSONObject meta) {
        try {
            File dir = cache.getParentFile();
            if (dir != null) dir.mkdirs();
            JSONObject o = new JSONObject().put("saved", System.currentTimeMillis());
            if (meta == null) o.put("miss", true); else o.put("meta", meta);
            try (OutputStream out = new FileOutputStream(cache)) { out.write(o.toString().getBytes(StandardCharsets.UTF_8)); }
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ helpers

    private static void put(JSONObject o, String k, String v) {
        if (v == null) return;
        v = v.trim();
        if (v.isEmpty() || v.equals("null") || v.equals("[]")) return;
        try { o.put(k, v); } catch (Exception ignored) { }
    }

    private static String first(JSONObject o, String... keys) {
        for (String k : keys) {
            Object v = o.opt(k);
            String s = v instanceof JSONArray ? firstOf(v) : v == null ? "" : String.valueOf(v).trim();
            if (!s.isEmpty() && !s.equals("null") && !s.equals("0")) return s;
        }
        return "";
    }

    private static String firstOf(Object v) {
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            for (int i = 0; i < a.length(); i++) { String s = a.optString(i, "").trim(); if (!s.isEmpty()) return s; }
            return "";
        }
        return v == null ? "" : String.valueOf(v).trim();
    }


    static String yearOf(String date) {
        Matcher m = Pattern.compile("(?:19|20)\\d\\d").matcher(date == null ? "" : date);
        return m.find() ? m.group() : "";
    }

    /** "01:52:00" → 112, "112 min" → 112, "112" → 112. */
    static int minutes(String s) {
        if (s == null || s.isEmpty()) return 0;
        Matcher hms = Pattern.compile("^(\\d{1,2}):(\\d{2})(?::(\\d{2}))?$").matcher(s.trim());
        if (hms.find()) return Integer.parseInt(hms.group(1)) * 60 + Integer.parseInt(hms.group(2));
        Matcher n = Pattern.compile("\\d+").matcher(s);
        return n.find() ? Math.min(Integer.parseInt(n.group()), 999) : 0;
    }

    /** A 0–10 rating with one decimal, or "" for none. */
    static String rating(String s) {
        try {
            double d = Double.parseDouble(s.trim().replace(',', '.'));
            if (d <= 0 || d > 10) return "";
            return String.format(Locale.US, "%.1f", d);
        } catch (Exception e) { return ""; }
    }

    private static String digits(String s) { return s != null && s.matches("\\d{1,9}") && !s.matches("0+") ? s : ""; }

    private static String url(String s) { return s != null && (s.startsWith("http://") || s.startsWith("https://")) ? s : ""; }
}
