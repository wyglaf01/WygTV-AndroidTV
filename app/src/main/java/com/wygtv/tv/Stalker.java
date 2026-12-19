package com.wygtv.tv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A Stalker / Ministra middleware portal (the "portal URL + MAC address" kind of playlist that MAG boxes use).
 * One instance per saved playlist: it signs in like a MAG250 box (handshake, get_profile) and keeps the token.
 * {@link StalkerServer} turns these calls into the Xtream Codes answers the rest of the app already reads.
 *
 * Saved playlist fields: "stalker": true, "portal", "mac", optional "sn" / "device_id"; "host" is the local
 * server address for this playlist (see {@link #hostFor}), "user" = the MAC, "pass" = "stalker".
 */
final class Stalker {
    static final String UA = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3";
    static final String DEFAULT_MAC_PREFIX = "00:1A:79:";

    final String portal, mac, sn, deviceId;
    private String endpoint, referer, token = "";
    private long signedInAt;

    Stalker(JSONObject p) {
        portal = p.optString("portal").trim();
        mac = normalizeMac(p.optString("mac"));
        String s = p.optString("sn").trim(), d = p.optString("device_id").trim();
        sn = s.isEmpty() ? hex("MD5", mac).substring(0, 13) : s;
        deviceId = d.isEmpty() ? hex("SHA-256", mac) : d;
    }

    /** True for a saved playlist that is a Stalker portal. */
    static boolean is(JSONObject p) { return p != null && p.optBoolean("stalker", false); }

    /** The address the app uses as this playlist's "Xtream server" (answered by {@link StalkerServer}). */
    static String hostFor(String playlistId) { return "http://127.0.0.1:" + StalkerServer.PORT + "/stalker/" + playlistId; }

    // ------------------------------------------------------------------ pure helpers (unit tested)

    /** "00:1a:79:aa:bb:cc", "001A79AABBCC" or "00-1A-79-AA-BB-CC" → "00:1A:79:AA:BB:CC"; "" when it isn't a MAC. */
    static String normalizeMac(String raw) {
        String hex = raw == null ? "" : raw.replaceAll("[^0-9A-Fa-f]", "").toUpperCase(Locale.ROOT);
        if (hex.length() != 12) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 12; i += 2) { if (i > 0) b.append(':'); b.append(hex, i, i + 2); }
        return b.toString();
    }

    /** The portal's address without "/c/", "index.html" or "load.php" at the end, and with http:// when missing. */
    static String root(String portal) {
        String u = portal == null ? "" : portal.trim();
        if (!u.matches("(?i)^https?://.*")) u = "http://" + u;
        u = u.replaceAll("(?i)/(server/load\\.php|portal\\.php|index\\.html?)$", "");
        u = u.replaceAll("/+$", "");
        u = u.replaceAll("(?i)/c$", "");
        return u.replaceAll("/+$", "");
    }

    /** The API addresses to try, best guess first. */
    static List<String> endpoints(String portal) {
        String r = root(portal);
        List<String> out = new ArrayList<>();
        if (r.toLowerCase(Locale.ROOT).endsWith("/stalker_portal")) { out.add(r + "/server/load.php"); return out; }
        out.add(r + "/portal.php");
        out.add(r + "/server/load.php");
        out.add(r + "/stalker_portal/server/load.php");
        return out;
    }

    /** The page the API is called from (MAG boxes send it as Referer). */
    static String refererFor(String endpoint) {
        String e = endpoint.replaceAll("(?i)/(server/load\\.php|portal\\.php)$", "");
        return e + "/c/";
    }

    private static final Pattern PLAYER_PREFIX = Pattern.compile("^(?i)(ffmpeg|ffrt\\d*|auto|rtsp_ffmpeg)\\s+");
    private static final Pattern CH_NUMBER = Pattern.compile("/ch/(\\d+)");

    /**
     * The playable address in a create_link answer: drops a player prefix ("ffmpeg http://…") and fills in the
     * empty stream= some portals send back, from the channel's own cmd (".../ch/1234") or its id.
     */
    static String cleanLink(String cmd, String originalCmd, String channelId) {
        String u = cmd == null ? "" : cmd.trim();
        u = PLAYER_PREFIX.matcher(u).replaceFirst("").trim();
        int sp = u.lastIndexOf(' ');
        if (sp > 0 && u.substring(sp + 1).matches("(?i)^https?://.*")) u = u.substring(sp + 1);
        if (u.contains("stream=&") || u.endsWith("stream=")) {
            String id = channelId == null ? "" : channelId;
            if (originalCmd != null) { Matcher m = CH_NUMBER.matcher(originalCmd); if (m.find()) id = m.group(1); }
            u = u.replace("stream=&", "stream=" + id + "&");
            if (u.endsWith("stream=")) u = u + id;
        }
        return u;
    }

    /** True when a channel's own cmd is a real address that plays without create_link. */
    static boolean directCmd(String cmd) {
        String u = PLAYER_PREFIX.matcher(cmd == null ? "" : cmd.trim()).replaceFirst("").trim();
        return u.matches("(?i)^https?://.*") && !u.matches("(?i)^https?://(localhost|127\\.0\\.0\\.1)[:/].*");
    }

    /** A portal picture path ("/stalker_portal/misc/logos/320/12.png" or "12.png") as a full address. */
    static String absolute(String rootUrl, String path) {
        if (path == null || path.isEmpty() || path.equals("null")) return "";
        if (path.matches("(?i)^https?://.*")) return path;
        try {
            URL r = new URL(rootUrl);
            String origin = r.getProtocol() + "://" + r.getHost() + (r.getPort() > 0 ? ":" + r.getPort() : "");
            return path.startsWith("/") ? origin + path : rootUrl + "/misc/logos/320/" + path;
        } catch (Exception e) { return ""; }
    }

    /** "2027-03-01 00:00:00" (or a unix time) as unix seconds text; the text as it is when it can't be read. */
    static String expiry(String endDate) {
        String s = endDate == null ? "" : endDate.trim();
        if (s.isEmpty() || s.equals("0") || s.equals("null") || s.startsWith("0000")) return "";
        if (s.matches("\\d{9,}")) return s;
        for (String f : new String[]{"yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd", "MMMM d, yyyy, h:mm a", "MMMM d, yyyy"}) {
            try {
                java.text.SimpleDateFormat df = new java.text.SimpleDateFormat(f, Locale.ENGLISH);
                df.setLenient(false);
                return String.valueOf(df.parse(s).getTime() / 1000);
            } catch (Exception ignored) { }
        }
        return s;
    }

    static String hex(String algorithm, String text) {
        try {
            byte[] d = MessageDigest.getInstance(algorithm).digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format(Locale.ROOT, "%02X", x));
            return b.toString();
        } catch (Exception e) { return ""; }
    }

    static String enc(String s) {
        try { return URLEncoder.encode(s == null ? "" : s, "UTF-8"); } catch (Exception e) { return ""; }
    }

    // ------------------------------------------------------------------ portal calls

    /** Signs in (again): finds the API address, handshake, then get_profile. */
    synchronized void signIn() throws Exception {
        List<String> tries = endpoint != null ? java.util.Collections.singletonList(endpoint) : endpoints(portal);
        Exception last = null;
        for (String e : tries) {
            try {
                String ref = refererFor(e);
                JSONObject hs = raw(e, ref, "", "type=stb&action=handshake&token=&prehash=0&JsHttpRequest=1-xml", 12000);
                JSONObject js = hs == null ? null : hs.optJSONObject("js");
                String t = js == null ? "" : js.optString("token");
                if (t.isEmpty()) continue;
                endpoint = e;
                referer = ref;
                token = t;
                String ts = String.valueOf(System.currentTimeMillis() / 1000);
                String metrics = new JSONObject().put("mac", mac).put("sn", sn).put("model", "MAG250").put("type", "STB").put("uid", deviceId).put("random", "").toString();
                raw(endpoint, referer, token, "type=stb&action=get_profile&hd=1&ver=" + enc("ImageDescription: 0.2.18-r23-250; ImageDate: Thu Sep 13 11:31:16 EEST 2018; PORTAL version: 5.6.2; API Version: JS API version: 343; STB API version: 146; Player Engine version: 0x58c")
                        + "&num_banks=2&sn=" + enc(sn) + "&stb_type=MAG250&client_type=STB&image_version=218&video_out=hdmi&device_id=" + enc(deviceId)
                        + "&device_id2=" + enc(deviceId) + "&signature=" + enc(hex("SHA-256", sn + mac)) + "&auth_second_step=1&hw_version=1.7-BD-00&not_valid_token=0"
                        + "&metrics=" + enc(metrics) + "&hw_version_2=" + enc(hex("SHA-1", mac).toLowerCase(Locale.ROOT)) + "&timestamp=" + ts
                        + "&api_signature=262&prehash=0&JsHttpRequest=1-xml", 15000);
                signedInAt = System.currentTimeMillis();
                return;
            } catch (Exception ex) { last = ex; }
        }
        endpoint = null;
        throw last != null ? last : new Exception("This portal didn't answer like a Stalker portal. Check the portal URL.");
    }

    /** The portal's root address (for pictures). */
    String rootUrl() { return root(portal); }

    /**
     * One API call ("type=itv&action=get_genres"); signs in first when needed and once more when the portal says
     * the token is no longer good. Returns the "js" value (object, array or text).
     */
    Object call(String query) throws Exception {
        if (endpoint == null || token.isEmpty() || System.currentTimeMillis() - signedInAt > 6 * 3600_000L) signIn();
        String q = query + (query.contains("JsHttpRequest") ? "" : "&JsHttpRequest=1-xml");
        JSONObject r = null;
        try { r = raw(endpoint, referer, token, q, 30000); } catch (Exception ignored) { }
        if (r == null || !r.has("js") || r.isNull("js")) {
            signIn();
            r = raw(endpoint, referer, token, q, 30000);
            if (r == null || !r.has("js")) throw new Exception("The portal didn't answer.");
        }
        return r.opt("js");
    }

    JSONArray callArray(String query) throws Exception {
        Object js = call(query);
        if (js instanceof JSONArray) return (JSONArray) js;
        if (js instanceof JSONObject && ((JSONObject) js).optJSONArray("data") != null) return ((JSONObject) js).optJSONArray("data");
        return new JSONArray();
    }

    /**
     * Every item of a paged list (get_ordered_list), at most {@code maxPages} pages, a few pages at a time.
     * {@code query} has no "&p=".
     */
    JSONArray pages(String query, int maxPages) throws Exception {
        Object first = call(query + "&p=1");
        JSONArray out = new JSONArray();
        if (!(first instanceof JSONObject)) return out;
        JSONObject f = (JSONObject) first;
        JSONArray d = f.optJSONArray("data");
        if (d != null) for (int i = 0; i < d.length(); i++) out.put(d.opt(i));
        int total = f.optInt("total_items", 0), per = Math.max(1, f.optInt("max_page_items", d == null ? 1 : Math.max(1, d.length())));
        int count = Math.min(maxPages, (total + per - 1) / per);
        if (count <= 1) return out;
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            List<java.util.concurrent.Future<Object>> jobs = new ArrayList<>();
            for (int page = 2; page <= count; page++) {
                final int pg = page;
                jobs.add(pool.submit(() -> call(query + "&p=" + pg)));
            }
            for (java.util.concurrent.Future<Object> j : jobs) {
                Object o;
                try { o = j.get(); } catch (Exception e) { continue; }
                JSONArray more = o instanceof JSONObject ? ((JSONObject) o).optJSONArray("data") : null;
                if (more != null) for (int i = 0; i < more.length(); i++) out.put(more.opt(i));
            }
        } finally { pool.shutdownNow(); }
        return out;
    }

    /** A stream address for a channel (type "itv") or a movie / episode (type "vod"). */
    String link(String type, String cmd, String series, String channelId) throws Exception {
        Object js = call("type=" + type + "&action=create_link&cmd=" + enc(cmd) + "&series=" + enc(series == null ? "" : series)
                + "&forced_storage=undefined&disable_ad=0&download=0&force_ch_link_check=0");
        String got = js instanceof JSONObject ? ((JSONObject) js).optString("cmd") : "";
        String u = cleanLink(got, cmd, channelId);
        if (!u.matches("(?i)^https?://.*") && directCmd(cmd)) u = cleanLink(cmd, cmd, channelId);
        if (!u.matches("(?i)^(https?|rtmp|rtsp|udp)://.*")) throw new Exception("The portal gave no stream address.");
        return u;
    }

    private JSONObject raw(String endpoint, String referer, String token, String query, int readTimeout) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(endpoint + "?" + query).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(readTimeout);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("X-User-Agent", "Model: MAG250; Link: WiFi");
        c.setRequestProperty("Referer", referer);
        c.setRequestProperty("Accept", "*/*");
        c.setRequestProperty("Cookie", "mac=" + mac + "; stb_lang=en; timezone=" + java.util.TimeZone.getDefault().getID());
        if (!token.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + token);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            String text = out.toString("UTF-8").trim();
            if (text.contains("Authorization failed")) return null;
            int brace = text.indexOf('{');
            return brace < 0 ? null : new JSONObject(text.substring(brace));
        } finally { c.disconnect(); }
    }
}
