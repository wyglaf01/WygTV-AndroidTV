package com.wygtv.tv;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;

/**
 * Catch-up TV: watching a programme that already aired, on channels whose playlist keeps an archive.
 * Plain Java (no Android classes) so the address building is unit tested on the JVM.
 *
 * Xtream playlists say so per channel with tv_archive = 1 and tv_archive_duration = days, and play the
 * archive from /timeshift/user/pass/minutes/YYYY-MM-DD:HH-MM/id.ts (start in the server's time zone).
 * M3U playlists use the attributes Kodi's IPTV Simple reads: catchup (default, append, shift, flussonic,
 * xc), catchup-source (an address template with {utc}, {duration}, {Y}… placeholders) and catchup-days.
 */
final class Catchup {
    static final long MINUTE = 60_000L, DAY = 24 * 60 * MINUTE;
    /** M3U channels that say they have catch-up but not for how long. */
    static final int DEFAULT_DAYS = 3;
    /** Never go further back than this, whatever a playlist claims. */
    static final int MAX_DAYS = 14;

    private Catchup() {}

    /** Days of archive a channel (as the app keeps it in JSON) has; 0 when it has no catch-up. */
    static int days(JSONObject ch) {
        if (ch == null) return 0;
        String on = ch.optString("tv_archive", "0").trim();
        if (!on.equals("1") && !on.equalsIgnoreCase("true")) return 0;
        int d = parseDays(ch.optString("tv_archive_duration", ""));
        return Math.min(MAX_DAYS, d > 0 ? d : DEFAULT_DAYS);
    }

    static boolean has(JSONObject ch) { return days(ch) > 0; }

    /** The earliest start a channel's archive can still play, at {@code now}. */
    static long earliest(JSONObject ch, long now) { return now - days(ch) * DAY; }

    /** True when a programme that ran from start to end can be watched again on this channel now. */
    static boolean playable(JSONObject ch, long start, long end, long now) {
        int d = days(ch);
        return d > 0 && start > 0 && end > start && start < now && start >= now - d * DAY;
    }

    static int parseDays(String s) {
        if (s == null) return 0;
        s = s.trim();
        if (s.isEmpty()) return 0;
        try { return Math.max(0, (int) Math.floor(Double.parseDouble(s))); } catch (NumberFormatException e) { return 0; }
    }

    // ---------------------------------------------------------------- Xtream

    /** The Xtream archive address for a programme starting at {@code start} (epoch ms) and lasting until {@code end}. */
    static String xtreamUrl(String host, String user, String pass, String streamId, long start, long end, TimeZone serverZone) {
        long minutes = Math.max(1, (end - start + MINUTE - 1) / MINUTE);
        return trimSlash(host) + "/timeshift/" + XtreamProtocol.encode(user) + "/" + XtreamProtocol.encode(pass) + "/" + minutes + "/"
                + clock(start, serverZone, "Y-m-d:H-M") + "/" + streamId + ".ts";
    }

    private static String trimSlash(String s) {
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    // ---------------------------------------------------------------- M3U

    private static final Pattern XC_LIVE = Pattern.compile("^(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/([^/.?]+)(?:\\.[A-Za-z0-9]+)?(\\?.*)?$");
    private static final Pattern FLUSSONIC_HLS = Pattern.compile("^(.*)/([^/?]+)\\.m3u8(\\?.*)?$");
    private static final Pattern FLUSSONIC_TS = Pattern.compile("^(.*)/mpegts(\\?.*)?$");

    /**
     * The archive address of an M3U channel, or null when its catch-up kind isn't known.
     * {@code mode} is its catchup attribute ("" when only catchup-source or catchup-days is given).
     */
    static String m3uUrl(String url, String mode, String source, long start, long end, long now) {
        String m = mode == null ? "" : mode.trim().toLowerCase(Locale.ROOT);
        String src = source == null ? "" : source.trim();
        if (m.isEmpty()) m = !src.isEmpty() ? (src.matches("(?i)^https?://.*") ? "default" : "append") : XC_LIVE.matcher(url).matches() ? "xc" : "shift";
        String template;
        switch (m) {
            case "default":
                template = src.isEmpty() ? null : src.matches("(?i)^https?://.*") ? src : url + src;
                break;
            case "append":
                template = src.isEmpty() ? null : url + src;
                break;
            case "shift": case "timeshift":
                template = url + (url.contains("?") ? "&" : "?") + "utc={utc}&lutc={lutc}";
                break;
            case "flussonic": case "flussonic-hls": case "flussonic-ts": case "fs": {
                Matcher ts = FLUSSONIC_TS.matcher(url), hls = FLUSSONIC_HLS.matcher(url);
                if (ts.matches()) template = ts.group(1) + "/timeshift_abs-{utc}.ts" + nz(ts.group(2));
                else if (hls.matches()) template = hls.group(1) + "/" + hls.group(2) + "-{utc}-{duration}.m3u8" + nz(hls.group(3));
                else template = null;
                break;
            }
            case "xc": {
                Matcher x = XC_LIVE.matcher(url);
                template = !x.matches() ? null : x.group(1) + "/timeshift/" + x.group(2) + "/" + x.group(3) + "/{duration:60}/{Y}-{m}-{d}:{H}-{M}/" + x.group(4) + ".ts" + nz(x.group(5));
                break;
            }
            default:
                template = null;
        }
        return template == null ? null : fill(template, start, end, now, TimeZone.getTimeZone("UTC"));
    }

    private static String nz(String s) { return s == null ? "" : s; }

    private static final Pattern PLACEHOLDER = Pattern.compile("\\$?\\{([a-zA-Z]+)(?::([^}]*))?\\}");

    /** Fills the catch-up placeholders (Kodi IPTV Simple names) for a programme from start to end (epoch ms). */
    static String fill(String template, long start, long end, long now, TimeZone zone) {
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuffer out = new StringBuffer();
        long utc = start / 1000, utcEnd = end / 1000, lutc = now / 1000, duration = Math.max(0, utcEnd - utc), offset = Math.max(0, lutc - utc);
        while (m.find()) {
            String name = m.group(1), arg = m.group(2), v;
            switch (name) {
                case "utc": case "start": v = arg == null ? String.valueOf(utc) : clock(start, zone, arg); break;
                case "utcend": case "end": v = arg == null ? String.valueOf(utcEnd) : clock(end, zone, arg); break;
                case "lutc": case "now": case "timestamp": v = arg == null ? String.valueOf(lutc) : clock(now, zone, arg); break;
                case "duration": v = String.valueOf(duration / divisor(arg)); break;
                case "offset": v = String.valueOf(offset / divisor(arg)); break;
                case "Y": case "m": case "d": case "H": case "M": case "S": v = clock(start, zone, name); break;
                default: v = m.group(0);
            }
            m.appendReplacement(out, Matcher.quoteReplacement(v));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static long divisor(String arg) {
        if (arg == null) return 1;
        try { return Math.max(1, Long.parseLong(arg.trim())); } catch (NumberFormatException e) { return 1; }
    }

    /** A time written with the letters Y m d H M S (year, month, day, hour, minute, second); other characters stay. */
    static String clock(long t, TimeZone zone, String pattern) {
        Calendar c = Calendar.getInstance(zone, Locale.ROOT);
        c.setTimeInMillis(t);
        StringBuilder b = new StringBuilder();
        for (char ch : pattern.toCharArray()) {
            switch (ch) {
                case 'Y': b.append(String.format(Locale.ROOT, "%04d", c.get(Calendar.YEAR))); break;
                case 'm': b.append(String.format(Locale.ROOT, "%02d", c.get(Calendar.MONTH) + 1)); break;
                case 'd': b.append(String.format(Locale.ROOT, "%02d", c.get(Calendar.DAY_OF_MONTH))); break;
                case 'H': b.append(String.format(Locale.ROOT, "%02d", c.get(Calendar.HOUR_OF_DAY))); break;
                case 'M': b.append(String.format(Locale.ROOT, "%02d", c.get(Calendar.MINUTE))); break;
                case 'S': b.append(String.format(Locale.ROOT, "%02d", c.get(Calendar.SECOND))); break;
                default: b.append(ch);
            }
        }
        return b.toString();
    }
}
