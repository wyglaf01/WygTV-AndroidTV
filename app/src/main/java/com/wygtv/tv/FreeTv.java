package com.wygtv.tv;

import android.app.AlertDialog;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Free TV from iptv-org on GitHub (from WygIPTV, now WygFreeTv). Each chosen country, language or category list is saved like an
 * M3U playlist, but kept apart like an antenna tuner: it gets its own 🌐 entry in the side menu, on Home and in the
 * TV guide's Showing list, stays out of the Playlists screen, and is added and managed in Settings > Free TV
 * (IPTV-org) or from first-time setup. See {@link Library#isFree} and {@link Antenna#sources}.
 */
final class FreeTv {
    private FreeTv() { }

    static final String US = "https://iptv-org.github.io/iptv/countries/us.m3u";
    static final String WORLD = "https://iptv-org.github.io/iptv/index.category.m3u";

    // ---------------------------------------------------------------- Settings > Free TV (IPTV-org)

    static void manage(MainActivity a, Runnable back) {
        List<JSONObject> lists = Antenna.freeLists(a, a.library.all());
        if (lists.isEmpty()) { add(a, back); return; }
        String[] names = new String[lists.size() + 1];
        for (int i = 0; i < lists.size(); i++) names[i] = "🌐  " + Antenna.nameOf(lists.get(i)) + (a.library.isOn(lists.get(i)) ? "" : "   (off)");
        names[lists.size()] = "+  Add more Free TV";
        new Dialogs.Builder(a).setTitle("🌐  Free TV (IPTV-org)").setItems(names, (d, w) -> {
            if (w == lists.size()) add(a, () -> manage(a, back)); else actions(a, lists.get(w), () -> manage(a, back), back);
        }).setNegativeButton("Close", (d, w) -> back.run()).setOnCancelListener(d -> back.run()).show();
    }

    private static void actions(MainActivity a, JSONObject p, Runnable list, Runnable settings) {
        boolean on = a.library.isOn(p);
        String id = Antenna.PREFIX + p.optString("id");
        String[] items = {"Watch (TV guide)", on ? "Turn off (skip it in menus, guides, Search and updates)" : "Turn on", "Refresh now", "Manage channels (hide or show)", "Manage categories (hide or show)", "Remove"};
        new Dialogs.Builder(a).setTitle("🌐  " + Antenna.nameOf(p)).setItems(items, (d, w) -> {
            if (w == 0) { if (!on) setOn(a, p, true); a.showGuide(id, null, true); }
            else if (w == 1) { setOn(a, p, !on); list.run(); }
            else if (w == 2) AutoRefresh.updateOne(a, p, list);
            else if (w == 3) Manage.antennaChannels(a, p, settings);
            else if (w == 4) Manage.categories(a, p, settings);
            else new Dialogs.Builder(a).setTitle("Remove “" + Antenna.nameOf(p) + "”?")
                        .setMessage("Its channels disappear from WygTV. Favorites from it stay saved, so they come back if you add the same list again.")
                        .setPositiveButton("Remove", (d2, w2) -> {
                            a.library.remove(p.optString("id"));
                            a.forgetPlaylistData();
                            if (a.library.isEmpty()) Menus.setup(a); else list.run();
                        }).setNegativeButton("Cancel", (d2, w2) -> list.run()).show();
        }).setNegativeButton("Back", (d, w) -> list.run()).setOnCancelListener(d -> list.run()).show();
    }

    private static void setOn(MainActivity a, JSONObject p, boolean on) {
        Set<String> off = new HashSet<>(a.library.offIds());
        if (on) off.remove(p.optString("id")); else off.add(p.optString("id"));
        if (!on && off.size() >= a.library.all().length()) { Toast.makeText(a, "Keep at least one playlist on.", Toast.LENGTH_LONG).show(); return; }
        a.prefs.edit().putStringSet(Library.OFF, off).apply();
        Manage.applyPlaylistsOnOff(a);
    }

    // ---------------------------------------------------------------- adding

    /** Pick what to add: countries or languages from iptv-org's catalog, U.S. Free TV, or worldwide by category. */
    static void add(MainActivity a, Runnable after) {
        new Dialogs.Builder(a).setTitle("🌐  Add Free TV (IPTV-org on GitHub)")
                .setItems(new String[]{"Choose countries or languages", "U.S. Free TV", "Worldwide by category"}, (d, w) -> {
                    if (w == 0) Picker.open(a, after);
                    else save(a, w == 1 ? new String[][]{{"Free TV • United States", US}} : new String[][]{{"Free TV • Worldwide by category", WORLD}}, after);
                }).setNegativeButton("Cancel", null).show();
    }

    /** Saves {title, url} lists that aren't saved yet, turns them on, and loads the first. */
    static void save(MainActivity a, String[][] lists, Runnable after) {
        JSONArray all = a.library.all();
        Set<String> have = new HashSet<>();
        for (int i = 0; i < all.length(); i++) { JSONObject p = all.optJSONObject(i); if (Library.isFree(p)) have.add(p.optString("url")); }
        JSONObject first = null;
        int added = 0;
        for (String[] l : lists) {
            if (!have.add(l[1])) continue;
            JSONObject p = Library.newPlaylist(Library.M3U);
            try { p.put("title", l[0]).put("url", l[1]); } catch (JSONException e) { continue; }
            all.put(p);
            added++;
            if (first == null) first = p;
        }
        if (first == null) { Toast.makeText(a, "Those Free TV lists are already added.", Toast.LENGTH_LONG).show(); after.run(); return; }
        a.library.saveAll(all);
        boolean wasEmpty = a.library.activeId().isEmpty();
        if (wasEmpty) a.switchPlaylist(first);
        Toast.makeText(a, added == 1 ? Antenna.nameOf(first) + " added. It has its own 🌐 entry in the side menu and on Home."
                : added + " Free TV lists added. Each has its own 🌐 entry in the side menu and on Home.", Toast.LENGTH_LONG).show();
        AutoRefresh.added(a, first, after);
    }

    // ---------------------------------------------------------------- the country / language picker (from WygIPTV, now WygFreeTv)

    static final class Picker {
        private final MainActivity a;
        private final Runnable after;
        private final List<FreeTvCatalog.Source> countries = new ArrayList<>(), languages = new ArrayList<>();
        private final Set<String> selected = new HashSet<>();

        private Picker(MainActivity a, List<FreeTvCatalog.Source> sources, Runnable after) {
            this.a = a;
            this.after = after;
            for (FreeTvCatalog.Source s : sources) (s.path.startsWith("countries/") ? countries : languages).add(s);
        }

        static void open(MainActivity a, Runnable after) {
            int screen = a.screenGeneration;
            AlertDialog loading = new Dialogs.Builder(a).setTitle("Free TV")
                    .setMessage("Loading countries and languages from iptv-org…")
                    .setNegativeButton("Cancel", null).show();
            new Thread(() -> {
                List<FreeTvCatalog.Source> sources;
                try { sources = FreeTvCatalog.parse(Library.download(FreeTvCatalog.INDEX, 12000)); }
                catch (Exception e) { sources = java.util.Collections.emptyList(); }
                List<FreeTvCatalog.Source> catalog = sources;
                a.runOnUiThread(() -> {
                    if (!loading.isShowing()) return;
                    loading.dismiss();
                    if (a.isFinishing() || a.isDestroyed() || screen != a.screenGeneration) return;
                    if (catalog.isEmpty()) {
                        new Dialogs.Builder(a).setTitle("Couldn't load the Free TV list")
                                .setMessage("Check your internet connection and try again.")
                                .setPositiveButton("Retry", (d, w) -> open(a, after))
                                .setNegativeButton("Back", null).show();
                        return;
                    }
                    new Picker(a, catalog, after).show();
                });
            }, "FreeTV-Catalog").start();
        }

        private int count(List<FreeTvCatalog.Source> choices) {
            int n = 0;
            for (FreeTvCatalog.Source s : choices) if (selected.contains(s.path)) n++;
            return n;
        }

        private void show() {
            String[] rows = {"Countries  •  " + count(countries) + " selected", "Languages  •  " + count(languages) + " selected"};
            Dialogs.Builder d = new Dialogs.Builder(a);
            d.setTitle("🌐  Choose Free TV lists");
            d.setItems(rows, (x, w) -> choose(w == 0 ? "Countries" : "Languages", w == 0 ? countries : languages));
            if (!selected.isEmpty()) d.setPositiveButton("Add " + selected.size(), (x, w) -> save());
            d.setNegativeButton("Cancel", null).show();
        }

        private void choose(String title, List<FreeTvCatalog.Source> choices) {
            Set<String> saved = new HashSet<>();
            for (JSONObject p : Antenna.freeLists(a, a.library.all())) { String path = FreeTvCatalog.pathOf(p.optString("url")); if (!path.isEmpty()) saved.add(path); }
            String[] labels = new String[choices.size()];
            boolean[] checked = new boolean[choices.size()];
            for (int i = 0; i < choices.size(); i++) {
                FreeTvCatalog.Source s = choices.get(i);
                labels[i] = s.name + (saved.contains(s.path) ? "  •  added" : "");
                checked[i] = selected.contains(s.path);
            }
            new Dialogs.Builder(a).setTitle(title)
                    .setMultiChoiceItems(labels, checked, (d, w, on) -> checked[w] = on)
                    .setPositiveButton("Done", (d, w) -> {
                        for (int i = 0; i < choices.size(); i++) { String path = choices.get(i).path; if (checked[i]) selected.add(path); else selected.remove(path); }
                        show();
                    })
                    .setNegativeButton("Back", (d, w) -> show()).setOnCancelListener(d -> show()).show();
        }

        private void save() {
            List<String[]> lists = new ArrayList<>();
            List<FreeTvCatalog.Source> all = new ArrayList<>(countries);
            all.addAll(languages);
            for (FreeTvCatalog.Source s : all) if (selected.contains(s.path)) lists.add(new String[]{s.title(), s.url()});
            FreeTv.save(a, lists.toArray(new String[0][]), after);
        }
    }
}
