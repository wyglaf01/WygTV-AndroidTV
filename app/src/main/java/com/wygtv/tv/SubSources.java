package com.wygtv.tv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Subtitles from outside the stream, for movies and episodes: searched online in the free OpenSubtitles library that
 * Stremio's official add-on serves (no key, account or sign-up), loaded from a link, or from a file
 * on the TV or a USB drive. Each one is saved as a UTF-8 file in the app's cache and handed to the player.
 */
final class SubSources {
    private SubSources() { }

    static final String PREF_LANG = "subtitles_lang", PREF_SIZE = "subtitles_size";
    /** Keys and sign-ins saved by older versions for OpenSubtitles.com and SubDL. Those sources are gone; {@link #forgetOldKeys} clears them. */
    private static final String[] OLD_KEYS = {"opensubtitles_key", "opensubtitles_user", "opensubtitles_pass", "subdl_key"};

    /** The one online source: OpenSubtitles through Stremio's public add-on. No key, account or sign-up. */
    static final String FREE = "OpenSubtitles (free)";

    /** Removes API keys, usernames and passwords that older versions saved for subtitle services. */
    static void forgetOldKeys(SharedPreferences prefs) {
        SharedPreferences.Editor e = null;
        for (String k : OLD_KEYS) if (prefs.contains(k)) { if (e == null) e = prefs.edit(); e.remove(k); }
        if (e != null) e.apply();
    }

    /** Subtitle languages offered in Settings; "" follows the TV's own language. */
    static final String[] LANG_CODES = {"", "en", "es", "fr", "de", "it", "pt", "nl", "pl", "ro", "el", "tr", "ru", "uk", "ar", "he", "sv", "da", "no", "fi", "hu", "cs", "hr", "sr", "bg", "hi", "vi", "th", "id", "ja", "ko", "zh"};

    static String[] langLabels() {
        String[] out = new String[LANG_CODES.length];
        out[0] = "Same as the TV (" + Locale.getDefault().getDisplayLanguage() + ")";
        for (int i = 1; i < out.length; i++) out[i] = new Locale(LANG_CODES[i]).getDisplayLanguage();
        return out;
    }

    /** Two-letter language for picking tracks and searching online. */
    static String lang(SharedPreferences prefs) {
        String l = prefs.getString(PREF_LANG, "");
        if (l == null || l.isEmpty()) l = Locale.getDefault().getLanguage();
        return l == null || l.isEmpty() ? "en" : l;
    }

    static String langName(String code) {
        String n = new Locale(code).getDisplayLanguage();
        return n.isEmpty() ? code : n;
    }

    /** Text size choices, as a fraction of the normal caption size. */
    static final String[] SIZE_KEYS = {"small", "normal", "large", "xlarge"};
    static final String[] SIZE_LABELS = {"Small", "Normal", "Large", "Extra large"};
    static final float[] SIZE_SCALE = {0.8f, 1f, 1.3f, 1.65f};

    static int sizeIndex(SharedPreferences prefs) {
        String k = prefs.getString(PREF_SIZE, "normal");
        for (int i = 0; i < SIZE_KEYS.length; i++) if (SIZE_KEYS[i].equals(k)) return i;
        return 1;
    }

    // ------------------------------------------------------------------ what to look for

    /** What is playing, as a subtitle search: title, year, and for episodes the season and episode numbers. */
    static final class Query {
        String title = "", year = "", season = "", episode = "";
        boolean series;

        String describe() {
            String s = title + (year.isEmpty() ? "" : " (" + year + ")");
            if (series && !season.isEmpty() && !episode.isEmpty()) s += String.format(Locale.US, "  S%02dE%02d", toInt(season), toInt(episode));
            return s;
        }
    }

    private static final Pattern SXXEYY = Pattern.compile("(?i)\\bS(\\d{1,2})\\s*E(\\d{1,3})\\b");
    private static final Pattern NXNN = Pattern.compile("\\b(\\d{1,2})x(\\d{2,3})\\b");

    /** Builds the search from the player's title, plus the series name and episode numbers when an episode is playing. */
    static Query queryFor(String type, String title, String seriesTitle, String season, String episode) {
        Query q = new Query();
        q.series = "series".equals(type);
        String raw = title == null ? "" : title;
        Matcher m = SXXEYY.matcher(raw);
        if (!m.find()) m = NXNN.matcher(raw);
        else m.reset();
        if (m.find()) {
            q.series = true;
            if (season == null || season.isEmpty()) season = m.group(1);
            if (episode == null || episode.isEmpty()) episode = m.group(2);
            if (seriesTitle == null || seriesTitle.isEmpty()) seriesTitle = raw.substring(0, m.start());
        }
        String[] clean = Meta.cleanTitle(q.series && seriesTitle != null && !seriesTitle.trim().isEmpty() ? seriesTitle : raw);
        q.title = clean[0].replaceAll("[\\s\\-:|•]+$", "").trim();
        q.year = clean[1];
        q.season = digits(season);
        q.episode = digits(episode);
        return q;
    }

    // ------------------------------------------------------------------ results

    static final class Result {
        String source = "", id = "", name = "", lang = "", url = "", fileName = "";
        int downloads;
        boolean hearingImpaired;
        String season = "", episode = "";

        String label() {
            String s = langName(lang) + "  •  " + (name.isEmpty() ? "subtitle" : name);
            if (hearingImpaired) s += "  (SDH)";
            if (downloads > 0) s += "  •  " + (downloads >= 1000 ? (downloads / 1000) + "k" : String.valueOf(downloads)) + " downloads";
            return s + "  •  " + source;
        }
    }

    /** Searches the free library (off the UI thread). A problem reaching it is added to {@code problems}. */
    static List<Result> search(Query q, String lang, List<String> problems) {
        List<Result> all = new ArrayList<>();
        try {
            all.addAll(freeSearch(q, lang));
        } catch (Exception e) {
            problems.add(e.getMessage() == null ? "no answer" : e.getMessage());
        }
        sort(all, lang);
        return all;
    }

    /** Wanted language first, then the most downloaded. */
    static void sort(List<Result> list, String lang) {
        Collections.sort(list, (x, y) -> {
            boolean xl = sameLang(x.lang, lang), yl = sameLang(y.lang, lang);
            if (xl != yl) return xl ? -1 : 1;
            return Integer.compare(y.downloads, x.downloads);
        });
    }

    static boolean sameLang(String a, String b) {
        if (a == null || b == null) return false;
        String x = a.toLowerCase(Locale.US), y = b.toLowerCase(Locale.US);
        return x.equals(y) || x.startsWith(y + "-") || y.startsWith(x + "-");
    }

    // ------------------------------------------------------------------ OpenSubtitles (free, through Stremio's add-on)

    static final String CINEMETA = "https://v3-cinemeta.strem.io", FREE_SUBS = "https://opensubtitles-v3.strem.io";
    private static final java.util.Map<String, String> imdbCache = new java.util.HashMap<>();

    /** Cinemeta's title search, the address book of IMDb ids the free library is filed under. */
    static String cinemetaUrl(Query q) throws Exception {
        return CINEMETA + "/catalog/" + (q.series ? "series" : "movie") + "/top/search=" + URLEncoder.encode(q.title, "UTF-8").replace("+", "%20") + ".json";
    }

    /** The IMDb id for a title: the same name (and year, when known) first, otherwise the best match Cinemeta gives. */
    static String pickImdb(JSONObject o, Query q) {
        JSONArray metas = o == null ? null : o.optJSONArray("metas");
        if (metas == null) return "";
        String want = norm(q.title), sameName = "", first = "";
        for (int i = 0; i < metas.length(); i++) {
            JSONObject m = metas.optJSONObject(i);
            if (m == null || !m.optString("id").startsWith("tt")) continue;
            if (first.isEmpty()) first = m.optString("id");
            if (!norm(m.optString("name")).equals(want)) continue;
            String year = m.optString("releaseInfo", m.optString("year"));
            if (q.year.isEmpty() || year.startsWith(q.year)) return m.optString("id");
            if (sameName.isEmpty()) sameName = m.optString("id");
        }
        return sameName.isEmpty() ? first : sameName;
    }

    private static String norm(String s) { return s == null ? "" : s.toLowerCase(Locale.US).replaceAll("[^\\p{L}\\p{N}]+", ""); }

    static String freeUrl(String imdb, Query q) {
        return FREE_SUBS + "/subtitles/" + (q.series ? "series/" + imdb + ":" + toInt(q.season) + ":" + toInt(q.episode) : "movie/" + imdb) + ".json";
    }

    /** The add-on's answer: every subtitle it has, in every language. Languages come as three letters ("eng", "pob"). */
    static List<Result> parseFree(JSONObject o) {
        List<Result> out = new ArrayList<>();
        JSONArray subs = o == null ? null : o.optJSONArray("subtitles");
        for (int i = 0; subs != null && i < subs.length(); i++) {
            JSONObject s = subs.optJSONObject(i);
            if (s == null || !s.optString("url").startsWith("http")) continue;
            Result r = new Result();
            r.source = FREE;
            r.id = s.optString("id");
            r.url = s.optString("url");
            r.lang = twoLetter(s.optString("lang"));
            r.fileName = s.optString("subtitleFileName");
            r.name = s.optString("movieReleaseName");
            if (r.name.isEmpty()) r.name = r.fileName;
            out.add(r);
        }
        return out;
    }

    /** Only the wanted language when the add-on has it (a popular film has hundreds of files in 40 languages). */
    static List<Result> onlyLanguage(List<Result> all, String lang) {
        List<Result> mine = new ArrayList<>();
        for (Result r : all) if (sameLang(r.lang, lang)) mine.add(r);
        return mine.isEmpty() ? all : mine;
    }

    private static final String[][] LANG3 = {
            {"en", "eng"}, {"es", "spa", "spl", "spn", "ea"}, {"fr", "fre", "fra"}, {"de", "ger", "deu"}, {"it", "ita"}, {"pt", "por", "pob", "pom"},
            {"nl", "nld", "dut"}, {"pl", "pol"}, {"ro", "ron", "rum"}, {"el", "ell", "gre"}, {"tr", "tur"}, {"ru", "rus"}, {"uk", "ukr"},
            {"ar", "ara"}, {"he", "heb"}, {"sv", "swe"}, {"da", "dan"}, {"no", "nor", "nob", "nno"}, {"fi", "fin"}, {"hu", "hun"},
            {"cs", "cze", "ces"}, {"hr", "hrv", "scr"}, {"sr", "srp", "scc"}, {"bg", "bul"}, {"hi", "hin"}, {"vi", "vie"}, {"th", "tha"},
            {"id", "ind"}, {"ja", "jpn"}, {"ko", "kor"}, {"zh", "chi", "zho", "zhs", "zht", "zhe"}, {"sl", "slv"}, {"sk", "slo", "slk"},
            {"fa", "per", "fas"}, {"et", "est"}, {"lv", "lav"}, {"lt", "lit"}, {"ms", "may", "msa"}, {"bs", "bos"}, {"mk", "mac", "mkd"}};

    /** "eng" to "en", "pob" (Brazilian) to "pt"; codes it doesn't know stay as they are. */
    static String twoLetter(String code) {
        String c = code == null ? "" : code.toLowerCase(Locale.US).trim();
        if (c.length() == 2) return c;
        for (String[] row : LANG3) for (int i = 1; i < row.length; i++) if (row[i].equals(c)) return row[0];
        return c;
    }

    private static List<Result> freeSearch(Query q, String lang) throws Exception {
        if (q.series && (q.season.isEmpty() || q.episode.isEmpty())) throw new java.io.IOException("type the season and episode (Search words) to search episodes");
        String key = (q.series ? "s|" : "m|") + q.title.toLowerCase(Locale.US) + "|" + q.year;
        String imdb;
        synchronized (imdbCache) { imdb = imdbCache.get(key); }
        if (imdb == null) {
            HttpURLConnection c = Library.open(cinemetaUrl(q), 20000);
            try {
                int code = c.getResponseCode();
                if (code != 200) throw new java.io.IOException("the title search answered " + code);
                imdb = pickImdb(new JSONObject(Meta.read(c.getInputStream())), q);
            } finally { c.disconnect(); }
            synchronized (imdbCache) { imdbCache.put(key, imdb); }
        }
        if (imdb.isEmpty()) return new ArrayList<>();
        HttpURLConnection c = Library.open(freeUrl(imdb, q), 20000);
        try {
            int code = c.getResponseCode();
            if (code == 404) return new ArrayList<>();
            if (code != 200) throw new java.io.IOException("answered " + code);
            return onlyLanguage(parseFree(new JSONObject(Meta.read(c.getInputStream()))), lang);
        } finally { c.disconnect(); }
    }

    // ------------------------------------------------------------------ downloading

    /** Downloads a search result and saves it as a subtitle file in the cache (off the UI thread). */
    static File download(Context c, Result r, Query q) throws Exception {
        return save(c, fetch(r.url), r.fileName.isEmpty() ? r.url : r.fileName, r.lang, q);
    }

    /** A subtitle (or a zip with one) from any link. */
    static File fromLink(Context c, String url) throws Exception {
        return save(c, fetch(url), url, "", null);
    }

    /** A subtitle file on the device, copied into the cache as UTF-8. */
    static File fromFile(Context c, File f, String lang) throws Exception {
        try (InputStream in = new java.io.FileInputStream(f)) { return save(c, readAll(in, 8 << 20), f.getName(), lang, null); }
    }

    static byte[] fetch(String url) throws Exception {
        HttpURLConnection c = Library.open(url, 30000);
        try {
            int code = c.getResponseCode();
            if (code >= 400) throw new java.io.IOException("the download answered " + code);
            return readAll(c.getInputStream(), 8 << 20);
        } finally { c.disconnect(); }
    }

    private static byte[] readAll(InputStream in, int max) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > max) throw new java.io.IOException("the file is too big for a subtitle");
        }
        return out.toByteArray();
    }

    /** Unzips when needed, picks the right file, fixes the text encoding and saves it with the right extension. */
    static File save(Context c, byte[] data, String nameHint, String lang, Query q) throws Exception {
        String name = nameHint == null ? "" : nameHint;
        if (isZip(data)) {
            String[] picked = new String[1];
            data = unzip(data, q, picked);
            if (data == null) throw new java.io.IOException("the download had no subtitle file in it");
            name = picked[0];
        }
        String ext = extensionOf(name);
        if (ext.isEmpty()) ext = sniff(data);
        if (ext.isEmpty()) throw new java.io.IOException("that isn't a subtitle file (.srt, .vtt, .ass or .ssa)");
        byte[] text = toUtf8(data, lang);
        File dir = new File(c.getCacheDir(), "subs");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("no room to save subtitles");
        File[] old = dir.listFiles();
        if (old != null && old.length > 30) for (File f : old) if (System.currentTimeMillis() - f.lastModified() > 7L * 24 * 3600 * 1000) f.delete();
        File out = new File(dir, "sub-" + System.currentTimeMillis() + "." + ext);
        try (FileOutputStream fo = new FileOutputStream(out)) { fo.write(text); }
        return out;
    }

    static boolean isZip(byte[] d) { return d != null && d.length > 4 && d[0] == 'P' && d[1] == 'K' && d[2] == 3 && d[3] == 4; }

    /** The best subtitle in a zip: the episode asked for when it holds a whole season, .srt before other kinds, then the biggest. */
    static byte[] unzip(byte[] zip, Query q, String[] pickedName) throws java.io.IOException {
        byte[] best = null;
        int bestScore = -1;
        try (ZipInputStream z = new ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                String ext = extensionOf(e.getName());
                if (ext.isEmpty()) continue;
                byte[] d = readAll(z, 8 << 20);
                int score = (ext.equals("srt") ? 2 : 1) * 1_000_000 + Math.min(d.length, 999_999);
                if (q != null && q.series && !q.season.isEmpty() && !q.episode.isEmpty() && matchesEpisode(e.getName(), q.season, q.episode)) score += 10_000_000;
                if (score > bestScore) { bestScore = score; best = d; pickedName[0] = e.getName(); }
            }
        }
        return best;
    }

    static boolean matchesEpisode(String name, String season, String episode) {
        int s = toInt(season), ep = toInt(episode);
        Matcher m = Pattern.compile("(?i)S0*" + s + "\\s*E0*" + ep + "(?!\\d)|(?<!\\d)0*" + s + "x0*" + ep + "(?!\\d)").matcher(name);
        return m.find();
    }

    static String extensionOf(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.US);
        int q = n.indexOf('?');
        if (q >= 0) n = n.substring(0, q);
        for (String e : new String[]{"srt", "vtt", "ass", "ssa"}) if (n.endsWith("." + e)) return e;
        return "";
    }

    /** Guesses the kind of subtitle from its first lines when the name doesn't say. */
    static String sniff(byte[] d) {
        String head = new String(d, 0, Math.min(d.length, 2000), StandardCharsets.ISO_8859_1).replace("\r", "");
        if (head.startsWith("ï»¿")) head = head.substring(3);
        if (head.trim().startsWith("WEBVTT")) return "vtt";
        if (head.contains("[Script Info]")) return "ass";
        if (Pattern.compile("(?m)^\\d{1,2}:\\d{2}:\\d{2}[,.]\\d{1,3}\\s*-->").matcher(head).find()) return "srt";
        return "";
    }

    /** Most subtitles online are UTF-8; older ones use the Windows code page of their language. The player wants UTF-8. */
    static byte[] toUtf8(byte[] d, String lang) {
        int start = d.length >= 3 && (d[0] & 0xff) == 0xEF && (d[1] & 0xff) == 0xBB && (d[2] & 0xff) == 0xBF ? 3 : 0;
        if (d.length >= 2 && (d[0] & 0xff) == 0xFF && (d[1] & 0xff) == 0xFE) return new String(d, 2, d.length - 2, StandardCharsets.UTF_16LE).getBytes(StandardCharsets.UTF_8);
        if (d.length >= 2 && (d[0] & 0xff) == 0xFE && (d[1] & 0xff) == 0xFF) return new String(d, 2, d.length - 2, StandardCharsets.UTF_16BE).getBytes(StandardCharsets.UTF_8);
        try {
            StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(d, start, d.length - start));
            return start == 0 ? d : java.util.Arrays.copyOfRange(d, start, d.length);
        } catch (CharacterCodingException notUtf8) {
            Charset cs;
            try { cs = Charset.forName(codePage(lang)); } catch (Exception e) { cs = StandardCharsets.ISO_8859_1; }
            return new String(d, start, d.length - start, cs).getBytes(StandardCharsets.UTF_8);
        }
    }

    static String codePage(String lang) {
        String l = lang == null ? "" : lang.toLowerCase(Locale.US);
        if (l.length() > 2) l = l.substring(0, 2);
        switch (l) {
            case "ru": case "uk": case "bg": case "sr": case "mk": case "be": return "windows-1251";
            case "el": return "windows-1253";
            case "tr": return "windows-1254";
            case "he": return "windows-1255";
            case "ar": case "fa": return "windows-1256";
            case "pl": case "cs": case "sk": case "hu": case "ro": case "hr": case "sl": case "bs": return "windows-1250";
            case "vi": return "windows-1258";
            case "th": return "TIS-620";
            case "zh": return "GBK";
            case "ja": return "Shift_JIS";
            case "ko": return "EUC-KR";
            default: return "windows-1252";
        }
    }

    /** Subtitle files in the usual places on the TV and on USB drives, newest first. */
    static List<File> localFiles() {
        List<File> found = new ArrayList<>();
        List<File> roots = new ArrayList<>();
        File ext = android.os.Environment.getExternalStorageDirectory();
        if (ext != null) roots.add(ext);
        File storage = new File("/storage");
        File[] vols = storage.listFiles();
        if (vols != null) for (File v : vols) if (v.isDirectory() && !v.getName().equals("emulated") && !v.getName().equals("self")) roots.add(v);
        File mnt = new File("/mnt/media_rw");
        File[] usb = mnt.listFiles();
        if (usb != null) Collections.addAll(roots, usb);
        for (File r : roots) scan(r, 0, found);
        Collections.sort(found, (x, y) -> Long.compare(y.lastModified(), x.lastModified()));
        return found;
    }

    private static void scan(File dir, int depth, List<File> out) {
        if (out.size() >= 300 || depth > 3) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (out.size() >= 300) return;
            String n = f.getName();
            if (n.startsWith(".")) continue;
            if (f.isDirectory()) { if (!n.equals("Android")) scan(f, depth + 1, out); }
            else if (!extensionOf(n).isEmpty()) out.add(f);
        }
    }

    private static String digits(String s) {
        if (s == null) return "";
        String d = s.replaceAll("\\D", "");
        return d.isEmpty() || d.length() > 4 ? "" : String.valueOf(Integer.parseInt(d));
    }

    static int toInt(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; }
    }
}
