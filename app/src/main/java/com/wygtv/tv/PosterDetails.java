package com.wygtv.tv;

import android.graphics.Typeface;
import android.text.TextUtils;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The details page of a poster on the main screen (option 1), laid out like the Movies and Series details page.
 * It opens straight away with what the popular list knows (and TMDb / OMDb when a key is set). Nothing is searched
 * until ⌕ Search Playlists is pressed; then it looks for the title in every switched-on playlist in the background,
 * one playlist at a time. When it's found, ▶ Play (movies)
 * or ☰ Episodes (series) plays it from that playlist; with several copies (other playlists, HD / 4K) it asks which.
 */
final class PosterDetails {
    private PosterDetails() { }

    /** What each title's search found, so coming back from the player doesn't search again. */
    private static final Map<String, Found> FOUND = new HashMap<>();

    private static final class Found {
        final List<JSONObject> copies = new ArrayList<>();
        final List<String> problems = new ArrayList<>();
    }

    /** Forgets earlier searches (playlists changed). */
    static void forget() { FOUND.clear(); }

    private static String keyOf(String type, JSONObject poster) {
        return type + "|" + poster.optString("_title") + "|" + poster.optString("_year");
    }

    static void open(MainActivity a, String type, JSONObject poster) { open(a, type, poster, false); }

    /** searchNow starts the playlist search straight away (used by "Search again"). */
    static void open(MainActivity a, String type, JSONObject poster, boolean searchNow) {
        boolean series = type.equals("series");
        String name = poster.optString("_title", poster.optString("name", "Untitled"));
        Runnable reopen = () -> open(a, type, poster);

        a.detailsType = type;
        a.mode = "details";
        a.detailsBack = a::home;
        a.shell(series ? "SERIES" : "MOVIES");
        final int generation = a.screenGeneration;

        FrameLayout stage = new FrameLayout(a);
        a.body.addView(stage, new LinearLayout.LayoutParams(0, -1, 1));
        ImageView backdrop = new ImageView(a);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backdrop.setAlpha(.28f);
        stage.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout row = new LinearLayout(a);
        row.setPadding(a.dp(12), a.dp(4), a.dp(12), 0);
        stage.addView(row, new FrameLayout.LayoutParams(-1, -1));
        ImageView posterView = new ImageView(a);
        posterView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        posterView.setBackground(a.bg(a.PANEL));
        posterView.setClipToOutline(true);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(a.dp(220), a.dp(330));
        plp.setMargins(0, a.dp(6), a.dp(28), 0);
        row.addView(posterView, plp);

        ScrollView sv = new ScrollView(a);
        sv.setFillViewport(true);
        row.addView(sv, new LinearLayout.LayoutParams(0, -1, 1));
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        sv.addView(col);

        // Small list on the right while searching: each playlist with how far the search has got, and every copy
        // found so far (OK on one plays it straight away, without waiting for the other playlists).
        ScrollView sideScroll = new ScrollView(a);
        sideScroll.setFillViewport(true);
        sideScroll.setVisibility(android.view.View.GONE);
        sideScroll.setBackground(Skin.plate(a.getResources(), a.dp(1), new int[]{Theme.alpha(Theme.PANEL, 0xe0), Theme.alpha(Theme.mix(Theme.PANEL, Theme.BG, 0.55f), 0xe0)}, 1, Theme.edge(false), true));
        LinearLayout side = new LinearLayout(a);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10));
        sideScroll.addView(side);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(a.dp(250), -1);
        slp.setMargins(a.dp(16), a.dp(6), 0, a.dp(6));
        row.addView(sideScroll, slp);

        TextView title = Details.text(a, col, 32, Theme.TEXT);
        title.setTypeface(null, Typeface.BOLD);
        TextView facts = Details.text(a, col, 17, Theme.MUTED);
        TextView genres = Details.text(a, col, 16, Theme.ACCENT);

        LinearLayout buttons = new LinearLayout(a);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
        blp.setMargins(0, a.dp(10), 0, a.dp(8));
        col.addView(buttons, blp);
        Found[] found = {FOUND.get(keyOf(type, poster))};
        boolean[] searching = {false};
        Runnable[] startSearch = {null};
        TextView play = Details.action(a, buttons, "⌕  Search Playlists", () -> {
            Found f = found[0];
            if (f == null) {
                if (searching[0]) Toast.makeText(a, "Still looking for it in your playlists…", Toast.LENGTH_SHORT).show();
                else startSearch[0].run();
                return;
            }
            if (f.copies.isEmpty()) { notFound(a, name, f, () -> { FOUND.remove(keyOf(type, poster)); open(a, type, poster, true); }); return; }
            if (f.copies.size() == 1) { start(a, type, f.copies.get(0), reopen); return; }
            List<String> labels = new ArrayList<>();
            for (JSONObject o : f.copies)
                labels.add(Library.nameOf(a.library.find(o.optString("playlist"))) + "  •  " + o.optString("name", name));
            new Dialogs.Builder(a).setTitle(name + "  •  pick a copy")
                    .setItems(labels.toArray(new String[0]), (d, w) -> start(a, type, f.copies.get(w), reopen))
                    .setNegativeButton("Cancel", null).show();
        });
        Details.action(a, buttons, "▷  Trailer", () -> Showcase.trailer(a, series, poster));
        if (!Tmdb.key(a).isEmpty()) Details.action(a, buttons, "◎  Where to watch", () -> Showcase.whereToWatch(a, series, poster));

        TextView found1 = Details.text(a, col, 16, Theme.ACCENT);
        TextView plot = Details.text(a, col, 19, Theme.TEXT);
        plot.setLineSpacing(0, 1.12f);
        plot.setFocusable(true);
        plot.setPadding(a.dp(8), a.dp(6), a.dp(8), a.dp(6));
        plot.setOnFocusChangeListener((v, f) -> plot.setBackgroundColor(f ? Theme.alpha(Theme.FOCUS, 0x40) : 0));
        TextView director = Details.text(a, col, 17, Theme.TEXT);
        TextView cast = Details.text(a, col, 17, Theme.TEXT);
        TextView source = Details.text(a, col, 13, Theme.HINT);
        source.setPadding(a.dp(8), a.dp(14), a.dp(8), a.dp(10));

        // What the popular list knows, in the details page's own fields.
        JSONObject base = new JSONObject();
        try {
            base.put("title", name).put("year", poster.optString("_year")).put("plot", poster.optString("_overview"))
                    .put("poster", poster.optString("_poster")).put("backdrop", poster.optString("_backdrop"))
                    .put("tmdb_id", poster.optString("_tmdb"));
        } catch (org.json.JSONException ignored) { }
        JSONObject[] shown = {base};
        Runnable render = () -> {
            JSONObject m = shown[0];
            boolean extra = m != base;
            title.setText(m.optString("title", name));
            String f = extra ? Details.facts(m, series) : "";
            if (f.isEmpty()) {
                List<String> parts = new ArrayList<>();
                parts.add(series ? "Series" : "Movie");
                if (!poster.optString("_year").isEmpty()) parts.add(poster.optString("_year"));
                if (!poster.optString("_rating").isEmpty()) parts.add(poster.optString("_rating"));
                f = TextUtils.join("   •   ", parts);
            }
            facts.setText(f);
            Details.show(genres, m.optString("genres"));
            Details.show(plot, m.optString("plot"));
            plot.setFocusable(!m.optString("plot").isEmpty());
            Details.show(director, m.optString("director").isEmpty() ? "" : m.optString("director_label", "Director") + ":  " + m.optString("director"));
            Details.show(cast, m.optString("cast").isEmpty() ? "" : "Cast:  " + m.optString("cast"));
            String from = poster.optString("_source").isEmpty() ? "" : "Popular on " + poster.optString("_source") + ".  ";
            source.setText(from + (extra ? Details.sourceLine(a, m) : Tmdb.enabled(a) ? "" : "Add a free TMDb or OMDb API key in Settings for plots, cast and IMDb ratings."));
            String art = m.optString("poster");
            if (!art.isEmpty()) Details.image(posterView, art, a.dp(220), generation, a);
            String wide = m.optString("backdrop");
            if (!wide.isEmpty()) Details.image(backdrop, wide, a.dp(640), generation, a);
        };
        Progress prog = new Progress();
        Runnable showFound = () -> {
            Found f = found[0];
            if (f == null) {
                String spin = searching[0] ? SPIN[prog.frame % SPIN.length] + "  " : "";
                play.setText(searching[0] ? spin + "Looking in your playlists…" : "⌕  Search Playlists");
                if (!searching[0]) found1.setText("Press Search Playlists to look for it in your switched-on playlists.");
                else if (prog.names.isEmpty()) found1.setText("Getting ready to search your playlists…");
                else {
                    int at = Math.min(prog.at, prog.names.size() - 1);
                    found1.setText("Checking " + prog.names.get(at) + "  (" + (at + 1) + " of " + prog.names.size() + ")"
                            + (prog.copies.isEmpty() ? "" : "  •  " + prog.copies.size() + " found so far — pick one on the right to play now"));
                }
                return;
            }
            String trouble = f.problems.isEmpty() ? "" : "  (couldn't check " + TextUtils.join(", ", f.problems) + ")";
            if (f.copies.isEmpty()) {
                play.setText("✕  Not in your playlists");
                found1.setText("Not found in your playlists." + trouble + "  Press OK on the button to search again.");
                return;
            }
            String where = Library.nameOf(a.library.find(f.copies.get(0).optString("playlist")));
            if (f.copies.size() == 1) play.setText((series ? "☰  Episodes" : "▶  Play") + "  •  " + where);
            else play.setText((series ? "☰  Episodes" : "▶  Play") + "  •  " + f.copies.size() + " copies");
            List<String> names = new ArrayList<>();
            for (JSONObject o : f.copies) {
                String n = Library.nameOf(a.library.find(o.optString("playlist")));
                if (!names.contains(n)) names.add(n);
            }
            found1.setText("In your playlists:  " + TextUtils.join(", ", names) + trouble);
        };
        render.run();
        showFound.run();
        play.requestFocus();

        if (Tmdb.enabled(a)) {
            new Thread(() -> {
                JSONObject t = null;
                try { t = Tmdb.enrich(a, type, base, name); } catch (Throwable ignored) { }
                final JSONObject got = t;
                a.runOnUiThread(() -> {
                    if (got == null || generation != a.screenGeneration || a.isFinishing() || a.isDestroyed()) return;
                    shown[0] = got;
                    render.run();
                });
            }, "poster-details").start();
        }
        Runnable drawSide = () -> {
            side.removeAllViews();
            TextView head = Details.text(a, side, 15, Theme.ACCENT);
            head.setTypeface(null, Typeface.BOLD);
            head.setText(searching[0] ? SPIN[prog.frame % SPIN.length] + "  Searching playlists" : "Search finished");
            prog.head = searching[0] ? head : null;
            prog.nowLine = null;
            for (int i = 0; i < prog.names.size(); i++) {
                TextView t = Details.text(a, side, 14, Theme.TEXT);
                String st = prog.state.get(i);
                boolean now = searching[0] && i == prog.at && st.isEmpty();
                t.setText((now ? SPIN[prog.frame % SPIN.length] : st.isEmpty() ? "·" : st.startsWith("✕") ? "✕" : st.startsWith("–") ? "–" : "✓")
                        + "  " + prog.names.get(i) + (now ? "  checking…" : st.isEmpty() ? "  waiting" : "  " + st.replaceFirst("^[✓✕–]\\s*", "")));
                t.setTextColor(now ? Theme.ACCENT : st.isEmpty() ? Theme.MUTED : Theme.TEXT);
                if (now) { prog.nowLine = t; prog.nowName = prog.names.get(i); }
            }
            if (!prog.copies.isEmpty()) {
                TextView h2 = Details.text(a, side, 15, Theme.ACCENT);
                h2.setTypeface(null, Typeface.BOLD);
                h2.setText("Found (" + prog.copies.size() + ")");
                h2.setPadding(0, a.dp(10), 0, a.dp(2));
                for (JSONObject o : new ArrayList<>(prog.copies)) {
                    String where = Library.nameOf(a.library.find(o.optString("playlist")));
                    TextView b = a.button((series ? "☰  " : "▶  ") + o.optString("name", name) + "\n" + where, side, () -> start(a, type, o, reopen));
                    b.setTextSize(14);
                    b.setMaxLines(3);
                    b.setEllipsize(TextUtils.TruncateAt.END);
                }
            }
        };
        android.os.Handler ticker = new android.os.Handler(android.os.Looper.getMainLooper());
        Runnable[] tick = {null};
        tick[0] = () -> {
            if (!searching[0] || generation != a.screenGeneration || a.isFinishing() || a.isDestroyed()) return;
            prog.frame++;
            showFound.run();
            // Only the spinner characters change; the list itself is rebuilt when a playlist finishes.
            String sp = SPIN[prog.frame % SPIN.length];
            if (prog.head != null) prog.head.setText(sp + "  Searching playlists");
            if (prog.nowLine != null) prog.nowLine.setText(sp + "  " + prog.nowName + "  checking…");
            ticker.postDelayed(tick[0], 180);
        };
        startSearch[0] = () -> {
            if (searching[0] || found[0] != null) return;
            searching[0] = true;
            prog.reset(order(a));
            sideScroll.setVisibility(android.view.View.VISIBLE);
            showFound.run();
            drawSide.run();
            ticker.postDelayed(tick[0], 180);
            new Thread(() -> {
                Found f = search(a, type, poster, generation, (i, state, got) -> a.runOnUiThread(() -> {
                    if (generation != a.screenGeneration) return;
                    prog.at = i;
                    if (state != null) prog.state.set(i, state);
                    if (got != null) prog.copies.addAll(got);
                    showFound.run();
                    // Rebuild the list, keeping the highlight on the same found copy if it was in the list.
                    android.view.View fo = a.getCurrentFocus();
                    int keep = fo != null && fo.getParent() == side ? side.indexOfChild(fo) : -1;
                    drawSide.run();
                    if (keep >= 0) {
                        // Copies sit at the end in the order found, they stay put while the list grows
                        android.view.View again = side.getChildAt(Math.min(keep, side.getChildCount() - 1));
                        if (again != null && again.isFocusable()) again.requestFocus();
                    }
                }));
                if (f == null) return; // left the page before it finished
                a.runOnUiThread(() -> {
                    FOUND.put(keyOf(type, poster), f);
                    if (generation != a.screenGeneration || a.isFinishing() || a.isDestroyed()) return;
                    searching[0] = false;
                    found[0] = f;
                    showFound.run();
                    drawSide.run();
                    // Nothing found anywhere: the list has nothing to pick, so it goes away again.
                    if (f.copies.isEmpty()) sideScroll.setVisibility(android.view.View.GONE);
                });
            }, "poster-find").start();
        };
        if (searchNow) startSearch[0].run();
    }

    /**
     * Looks for the title in every switched-on playlist (the active one first), one at a time, reading each
     * playlist's saved movie or series list from a file. Null if the page was left before it finished.
     */
    private static Found search(MainActivity a, String type, JSONObject poster, int generation, Step step) {
        Found f = new Found();
        String title = poster.optString("_title");
        String tmdbId = poster.optString("_tmdb"), year = poster.optString("_year");
        String key = XtreamProtocol.searchKey(title), alt = XtreamProtocol.searchKey(poster.optString("_original"));
        if (alt.equals(key)) alt = "";
        List<JSONObject> order = order(a);
        for (int n = 0; n < order.size(); n++) {
            JSONObject p = order.get(n);
            if (generation != a.screenGeneration) return null;
            step.at(n, null, null); // now checking this one
            List<JSONObject> here = new ArrayList<>();
            String state;
            try {
                JSONArray got = a.library.findVod(p, type, tmdbId, key, alt, year, 8);
                for (int i = 0; i < got.length(); i++) here.add(got.optJSONObject(i));
                f.copies.addAll(here);
                state = here.isEmpty() ? "– not here" : "✓ " + here.size() + (here.size() == 1 ? " copy" : " copies");
            } catch (OutOfMemoryError e) { System.gc(); f.problems.add(Library.nameOf(p)); state = "✕ couldn't check"; }
            catch (Throwable e) { f.problems.add(Library.nameOf(p)); state = "✕ couldn't check"; }
            step.at(n, state, here);
        }
        return f;
    }

    /** The switched-on playlists with movie and series lists (not M3U), the playing one first: the order searched. */
    private static List<JSONObject> order(MainActivity a) {
        JSONArray pls = a.library.inUse();
        String active = a.library.activeId();
        List<JSONObject> order = new ArrayList<>();
        for (int i = 0; i < pls.length(); i++) {
            JSONObject p = pls.optJSONObject(i);
            if (p == null || Library.M3U.equals(p.optString("type"))) continue; // M3U playlists have no movie or series lists
            if (p.optString("id").equals(active)) order.add(0, p); else order.add(p);
        }
        return order;
    }

    /** Progress from the search thread: playlist {@code i} is being checked (state null) or done (its state and copies). */
    private interface Step { void at(int i, String state, List<JSONObject> got); }

    /** How far the search on the page has got, for the ticker line and the list on the right. */
    private static final class Progress {
        final List<String> names = new ArrayList<>();
        final List<String> state = new ArrayList<>();
        final List<JSONObject> copies = new ArrayList<>();
        int at, frame;
        TextView head, nowLine;
        String nowName = "";
        void reset(List<JSONObject> order) {
            names.clear(); state.clear(); copies.clear(); at = 0;
            for (JSONObject p : order) { names.add(Library.nameOf(p)); state.add(""); }
        }
    }

    private static final String[] SPIN = {"◐", "◓", "◑", "◒"};

    private static void notFound(MainActivity a, String name, Found f, Runnable again) {
        String trouble = f.problems.isEmpty() ? "" : "\n\nCouldn't check: " + TextUtils.join(", ", f.problems) + ".";
        new Dialogs.Builder(a).setTitle(name)
                .setMessage("It isn't in your switched-on playlists (or it's in a category you've hidden)." + trouble)
                .setPositiveButton("Search again", (d, w) -> again.run())
                .setNegativeButton("Close", null).show();
    }

    /** Plays a found copy (episodes for a series), switching to its playlist first; Back comes back to this page. */
    private static void start(MainActivity a, String type, JSONObject item, Runnable reopen) {
        String pid = item.optString("playlist");
        if (!pid.isEmpty() && !pid.equals(a.library.activeId())) {
            JSONObject p = a.library.find(pid);
            if (p == null) { Menus.alert(a, "This title's playlist was removed."); return; }
            a.switchPlaylist(p);
        }
        if (type.equals("series")) {
            a.episodesBack = reopen;
            Episodes.show(a, item.optString("series_id"), item.optString("name", "Series"));
            return;
        }
        a.playerReturn = reopen;
        JSONArray list = new JSONArray();
        list.put(item);
        a.zapList = list;
        a.play("vod", item.optString("stream_id"), item.optString("container_extension", "mp4"), item.optString("name", "Movie"));
    }
}
