package com.wygtv.tv;

import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.ref.SoftReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Movies → All movies and Series → All series: every title of every switched-on playlist in one poster grid, newest
 * first. Each playlist's saved list (the file Search uses, kept for 6 hours) is read item by item on a background thread,
 * leaving out hidden categories and titles already found in an earlier playlist (the playing playlist goes first). To
 * stay light on low-memory boxes the list stops at a size that fits the app's memory, and the finished list is only
 * softly kept for coming back from a details page, so Android can take it back whenever it needs the room.
 */
final class VodAll {
    static final String CATEGORY = "all";
    private static final Handler UI = new Handler(Looper.getMainLooper());
    /** The last finished list per section ("vod" / "series"), with the playlists it was made from. */
    private static final Map<String, SoftReference<JSONArray>> KEPT = new HashMap<>();
    private static final Map<String, String> KEPT_FROM = new HashMap<>();
    private static final Map<String, String> NOTES = new HashMap<>();
    /** The current load; a newer one stops older ones. */
    private static int run;

    private VodAll() { }

    /** How many titles at most: about one title per 12 KB of the app's memory, between 3,000 and 40,000. */
    static int cap() {
        long kb = Runtime.getRuntime().maxMemory() / 1024;
        return (int) Math.max(3000, Math.min(40000, kb / 12));
    }

    static void show(MainActivity a) {
        String type = a.mode;
        a.listGeneration++;
        a.category = CATEGORY;
        final int list = a.listGeneration;
        List<JSONObject> order = playlists(a);
        String from = signature(a, order);
        SoftReference<JSONArray> ref = KEPT.get(type);
        JSONArray kept = ref == null ? null : ref.get();
        if (kept != null && from.equals(KEPT_FROM.get(type))) { showList(a, kept, false); return; }

        a.detail.removeAllViews();
        a.items = new JSONArray();
        TextView status = a.label("", 18);
        status.setTextColor(Theme.MUTED);
        status.setGravity(Gravity.START | Gravity.TOP);
        status.setPadding(a.dp(12), a.dp(12), a.dp(12), 0);
        a.detail.addView(status, new android.widget.LinearLayout.LayoutParams(-1, -2));
        String noun = type.equals("series") ? "series" : "movies";
        if (order.isEmpty()) { status.setText("None of your switched-on playlists has " + noun + "."); return; }

        final int mine = ++run;
        final int max = cap();
        final String[] spin = {"◐", "◓", "◑", "◒"};
        final String[] line = {"Loading all " + noun + "…"};
        final boolean[] done = {false};
        final int[] frame = {0};
        Runnable[] tick = {null};
        tick[0] = () -> {
            if (done[0] || mine != run || !current(a, type, list)) return;
            status.setText(spin[++frame[0] % spin.length] + "  " + line[0]);
            UI.postDelayed(tick[0], 180);
        };
        status.setText(spin[0] + "  " + line[0]);
        UI.postDelayed(tick[0], 180);

        new Thread(() -> {
            List<JSONObject> all = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            List<String> problems = new ArrayList<>();
            boolean capped = false;
            for (int i = 0; i < order.size(); i++) {
                if (mine != run) return;
                JSONObject p = order.get(i);
                String name = Library.nameOf(p);
                final int n = i, sofar = all.size();
                UI.post(() -> line[0] = "Loading " + name + (order.size() > 1 ? " (" + (n + 1) + " of " + order.size() + ")" : "") + "…  " + sofar + " " + noun + " so far");
                try {
                    JSONArray got = a.library.allVodIn(p, type, max - all.size(), seen);
                    for (int k = 0; k < got.length(); k++) { JSONObject o = got.optJSONObject(k); if (o != null) all.add(o); }
                } catch (OutOfMemoryError e) { System.gc(); problems.add(name + " (not enough memory)"); capped = true; break; }
                catch (Throwable e) { problems.add(name); }
                if (all.size() >= max) { capped = true; break; }
            }
            seen.clear();
            if (mine != run) return;
            // Newest first ("added" is when the provider added it; titles without one go last).
            java.util.Collections.sort(all, (x, y) -> Long.compare(added(y), added(x)));
            JSONArray result = new JSONArray(all);
            all.clear();
            final boolean full = capped;
            UI.post(() -> {
                done[0] = true;
                if (mine != run) return;
                KEPT.put(type, new SoftReference<>(result));
                KEPT_FROM.put(type, from);
                NOTES.put(type, (full ? "Showing the newest " + result.length() + " (the most this device has room for)" : "")
                        + (problems.isEmpty() ? "" : (full ? "  •  " : "") + "couldn't load: " + android.text.TextUtils.join(", ", problems)));
                if (current(a, type, list)) showList(a, result, true);
            });
        }, "vod-all").start();
    }

    private static void showList(MainActivity a, JSONArray items, boolean fresh) {
        a.items = items;
        a.showItems();
        String note = NOTES.get(a.mode);
        if (fresh && note != null && !note.isEmpty()) android.widget.Toast.makeText(a, note, android.widget.Toast.LENGTH_LONG).show();
    }

    private static boolean current(MainActivity a, String type, int list) {
        return list == a.listGeneration && CATEGORY.equals(a.category) && type.equals(a.mode) && !a.isFinishing() && !a.isDestroyed();
    }

    private static long added(JSONObject o) {
        try { return Long.parseLong(o.optString("added", "0").trim()); } catch (NumberFormatException e) { return 0; }
    }

    /** The switched-on playlists that have movies and series (not M3U or HDHomeRun), the playing one first. */
    private static List<JSONObject> playlists(MainActivity a) {
        List<JSONObject> order = new ArrayList<>();
        String activeId = a.library.activeId();
        JSONObject act = a.library.find(activeId);
        if (act != null && !Library.M3U.equals(act.optString("type")) && !Library.isHdhr(act)) order.add(act);
        JSONArray pls = a.library.inUse();
        for (int i = 0; i < pls.length(); i++) {
            JSONObject p = pls.optJSONObject(i);
            if (p != null && !p.optString("id").equals(activeId) && !Library.M3U.equals(p.optString("type")) && !Library.isHdhr(p)) order.add(p);
        }
        return order;
    }

    /** Which playlists (and their hidden categories) a list was made from, so a change loads it again. */
    private static String signature(MainActivity a, List<JSONObject> order) {
        StringBuilder b = new StringBuilder();
        for (JSONObject p : order) b.append(p.optString("id")).append(':')
                .append(a.prefs.getStringSet(Library.prefixOf(p) + "hidden_categories_" + a.mode, new HashSet<>()).hashCode()).append(',');
        return b.toString();
    }
}
