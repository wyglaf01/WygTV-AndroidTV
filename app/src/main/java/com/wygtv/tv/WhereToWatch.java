package com.wygtv.tv;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Where a main-screen title can be watched: "In your playlists" when a switched-on playlist has it (see
 * {@link Library#inPlaylists}), and the official services that offer it in this country, with how (subscription,
 * free, free with ads, rent, buy), from TMDb's watch-provider data (JustWatch). Needs a TMDb key. WygTV never plays
 * a service's titles itself: choosing a service only opens that service's own app when it's on the device, or says
 * its name when it isn't.
 */
final class WhereToWatch {
    private WhereToWatch() { }

    /** How long a title's services are reused before they're looked up again. */
    static final long KEEP_MS = 24L * 3600 * 1000;

    private static JSONObject saved;

    private static String keyOf(boolean tv, JSONObject poster) {
        String id = poster.optString("_tmdb");
        return (tv ? "tv|" : "movie|") + (id.isEmpty() ? poster.optString("_title").toLowerCase(Locale.ROOT) + "|" + poster.optString("_year") : id) + "|" + Tmdb.country();
    }

    private static File file(MainActivity a) { return new File(a.getFilesDir(), "where_to_watch.json"); }

    private static synchronized JSONObject all(MainActivity a) {
        if (saved != null) return saved;
        saved = new JSONObject();
        File f = file(a);
        if (f.exists() && f.length() < 3_000_000) {
            try (FileInputStream in = new FileInputStream(f)) {
                byte[] b = new byte[(int) f.length()];
                int n = 0, r;
                while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
                saved = new JSONObject(new String(b, 0, n, StandardCharsets.UTF_8));
            } catch (Throwable ignored) { saved = new JSONObject(); }
        }
        return saved;
    }

    /** Writes the looked-up services to a file (dropping old ones), so the next start shows them straight away. */
    static synchronized void store(MainActivity a) {
        if (saved == null) return;
        try {
            JSONObject keep = new JSONObject();
            long now = System.currentTimeMillis();
            java.util.Iterator<String> it = saved.keys();
            while (it.hasNext()) {
                String k = it.next();
                JSONObject v = saved.optJSONObject(k);
                if (v != null && now - v.optLong("time") < KEEP_MS) keep.put(k, v);
            }
            saved = keep;
            try (FileOutputStream out = new FileOutputStream(file(a))) { out.write(keep.toString().getBytes(StandardCharsets.UTF_8)); }
        } catch (Throwable ignored) { }
    }

    /** The saved answer for the title when it's recent, else null. */
    static synchronized JSONObject known(MainActivity a, boolean tv, JSONObject poster) {
        JSONObject v = all(a).optJSONObject(keyOf(tv, poster));
        return v != null && System.currentTimeMillis() - v.optLong("time") < KEEP_MS ? v : null;
    }

    /**
     * The title's services: {"providers": [{"name", "kinds", "logo"}], "link"}, looked up on TMDb (or the saved
     * answer). Null when there's no TMDb key or it couldn't be looked up. Call off the UI thread.
     */
    static JSONObject lookup(MainActivity a, boolean tv, JSONObject poster) {
        JSONObject known = known(a, tv, poster);
        if (known != null) return known;
        if (Tmdb.key(a).isEmpty()) return null;
        try {
            String id = poster.optString("_tmdb");
            if (id.isEmpty()) id = Tmdb.findId(a, tv, poster.optString("_title"), poster.optString("_year"));
            JSONObject x = id.isEmpty() ? new JSONObject() : Tmdb.extras(a, tv, id);
            JSONObject v = new JSONObject();
            v.put("time", System.currentTimeMillis());
            v.put("providers", x.optJSONArray("providers") == null ? new JSONArray() : x.optJSONArray("providers"));
            v.put("link", x.optString("link"));
            v.put("trailer", x.optString("trailer"));
            synchronized (WhereToWatch.class) { all(a).put(keyOf(tv, poster), v); }
            return v;
        } catch (Throwable e) { return null; }
    }

    /** One short line for a poster card: "Netflix • subscription", "+2" when there are more; "" when unknown. */
    static String cardLine(JSONObject w) {
        JSONArray p = w == null ? null : w.optJSONArray("providers");
        if (p == null) return "";
        if (p.length() == 0) return "Not streaming yet";
        JSONObject first = p.optJSONObject(0);
        String line = first.optString("name") + "  •  " + first.optString("kinds");
        return p.length() > 1 ? line + "  +" + (p.length() - 1) : line;
    }

    /** A fuller line for the spotlight: "Netflix (subscription), Prime Video (rent, buy)…". */
    static String longLine(JSONObject w) {
        JSONArray p = w == null ? null : w.optJSONArray("providers");
        if (p == null) return "";
        if (p.length() == 0) return "not on a streaming service here yet";
        StringBuilder b = new StringBuilder("Watch on ");
        for (int i = 0; i < p.length() && i < 3; i++) {
            JSONObject o = p.optJSONObject(i);
            if (i > 0) b.append(", ");
            b.append(o.optString("name")).append(" (").append(o.optString("kinds")).append(")");
        }
        if (p.length() > 3) b.append(" +").append(p.length() - 3);
        return b.toString();
    }

    /**
     * The "Where to watch" pop-up: "In your playlists" first when a playlist has it (opens the details page, where
     * Search Playlists plays it), then each service with how it's offered. Choosing a service opens its app.
     */
    static void show(MainActivity a, boolean tv, JSONObject poster) {
        String title = poster.optString("_title");
        android.app.AlertDialog wait = new Dialogs.Builder(a).setTitle(title).setMessage("Looking up where it's available…").setNegativeButton("Cancel", null).show();
        new Thread(() -> {
            JSONObject w = lookup(a, tv, poster);
            store(a);
            a.runOnUiThread(() -> {
                if (a.isFinishing() || a.isDestroyed() || !wait.isShowing()) return;
                wait.dismiss();
                List<String> labels = new ArrayList<>();
                List<Runnable> actions = new ArrayList<>();
                if (poster.optBoolean("_local")) {
                    labels.add("▶  In your playlists");
                    actions.add(() -> PosterDetails.open(a, tv ? "series" : "vod", poster, true));
                }
                JSONArray p = w == null ? null : w.optJSONArray("providers");
                for (int i = 0; p != null && i < p.length(); i++) {
                    JSONObject o = p.optJSONObject(i);
                    String name = o.optString("name");
                    labels.add(name + "  •  " + o.optString("kinds"));
                    actions.add(() -> open(a, name));
                }
                Dialogs.Builder b = new Dialogs.Builder(a);
                b.setTitle(title + "  •  where to watch  •  data from JustWatch");
                if (labels.isEmpty()) {
                    b.setMessage(w == null ? "Couldn't look it up right now. Check the internet connection."
                            : "No streaming services list it in your country yet." + (tv ? "" : " New movies often reach rental and streaming services a few weeks after the cinema."));
                } else {
                    b.setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run());
                }
                b.setPositiveButton("▷  Trailer", (d, x) -> Showcase.trailer(a, tv, poster))
                        .setNegativeButton("Close", null);
                b.show();
                if (!labels.isEmpty()) Toast.makeText(a, "Services from JustWatch, via TMDb. OK on one opens its app.", Toast.LENGTH_SHORT).show();
            });
        }, "where-to-watch").start();
    }

    // ------------------------------------------------------------------ opening a service's own app

    /** Android TV (and phone) apps of the common services, by the service's name with letters and digits only. */
    private static final String[][] APPS = {
            {"netflix", "com.netflix.ninja", "com.netflix.mediaclient"},
            {"primevideo", "com.amazon.amazonvideo.livingroom", "com.amazon.avod.thirdpartyclient"},
            {"amazonprimevideo", "com.amazon.amazonvideo.livingroom", "com.amazon.avod.thirdpartyclient"},
            {"amazonvideo", "com.amazon.amazonvideo.livingroom", "com.amazon.avod.thirdpartyclient"},
            {"disneyplus", "com.disney.disneyplus"},
            {"hulu", "com.hulu.livingroomplus", "com.hulu.plus"},
            {"max", "com.wbd.stream", "com.hbo.hbonow"},
            {"hbomax", "com.wbd.stream", "com.hbo.hbonow"},
            {"tubi", "com.tubitv"},
            {"tubitv", "com.tubitv"},
            {"plutotv", "tv.pluto.android"},
            {"peacock", "com.peacocktv.peacockandroid"},
            {"peacockpremium", "com.peacocktv.peacockandroid"},
            {"peacockpremiumplus", "com.peacocktv.peacockandroid"},
            {"paramountplus", "com.cbs.ott", "com.cbs.app"},
            {"appletv", "com.apple.atve.androidtv.appletv", "com.apple.atve.amazon.appletv"},
            {"appletvplus", "com.apple.atve.androidtv.appletv", "com.apple.atve.amazon.appletv"},
            {"youtube", "com.google.android.youtube.tv", "com.google.android.youtube"},
            {"youtubepremium", "com.google.android.youtube.tv", "com.google.android.youtube"},
            {"youtubetv", "com.google.android.youtube.tvunplugged"},
            {"googleplaymovies", "com.google.android.videos"},
            {"googletv", "com.google.android.videos"},
            {"plex", "com.plexapp.android"},
            {"crunchyroll", "com.crunchyroll.crunchyroid"},
            {"slingtv", "com.sling"},
            {"fandangoathome", "air.com.vudu.air.DownloaderTablet"},
            {"vudu", "air.com.vudu.air.DownloaderTablet"},
    };

    static String keyOf(String name) {
        String k = name == null ? "" : name.toLowerCase(Locale.ROOT).replace("+", "plus").replaceAll("[^a-z0-9]", "");
        for (String tail : new String[]{"standardwithads", "basicwithads", "withads"})
            if (k.endsWith(tail) && k.length() > tail.length() + 2) return k.substring(0, k.length() - tail.length());
        return k;
    }

    /** The app to open for a service: a channel inside another service (e.g. "… Amazon Channel") opens that service. */
    private static String[] packagesFor(String name) {
        String k = keyOf(name);
        if (k.contains("amazonchannel")) k = "primevideo";
        else if (k.contains("appletvchannel")) k = "appletv";
        else if (k.contains("rokupremiumchannel") || k.contains("rokuchannel")) k = "therokuchannel";
        else if (k.contains("youtubechannel")) k = "youtube";
        for (String[] app : APPS) if (app[0].equals(k)) return java.util.Arrays.copyOfRange(app, 1, app.length);
        return new String[0];
    }

    /** Opens the service's own app when it's on this device; otherwise says where to get it. */
    static void open(MainActivity a, String name) {
        PackageManager pm = a.getPackageManager();
        Intent launch = null;
        for (String pkg : packagesFor(name)) {
            launch = launchFor(pm, pkg);
            if (launch != null) break;
        }
        if (launch == null) launch = byLabel(pm, name);
        if (launch == null) {
            Toast.makeText(a, name + " isn't on this device. Get it from your TV's app store, then open it there.", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(launch);
        } catch (Throwable e) {
            Toast.makeText(a, "Couldn't open " + name + ".", Toast.LENGTH_SHORT).show();
        }
    }

    private static Intent launchFor(PackageManager pm, String pkg) {
        try {
            Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (i == null) i = pm.getLaunchIntentForPackage(pkg);
            return i;
        } catch (Throwable e) { return null; }
    }

    /** An installed app whose name matches the service's (e.g. "Netflix"), from the TV and phone app lists. */
    private static Intent byLabel(PackageManager pm, String name) {
        String want = keyOf(name);
        if (want.length() < 3) return null;
        for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            try {
                Intent q = new Intent(Intent.ACTION_MAIN).addCategory(category);
                for (ResolveInfo r : pm.queryIntentActivities(q, 0)) {
                    String label = keyOf(String.valueOf(r.loadLabel(pm)));
                    if (label.length() < 3) continue;
                    if (label.equals(want) || want.startsWith(label) || label.startsWith(want)) {
                        Intent i = launchFor(pm, r.activityInfo.packageName);
                        if (i != null) return i;
                    }
                }
            } catch (Throwable ignored) { }
        }
        return null;
    }
}
