package com.wygtv.tv;

import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Main screen option 1 (the default): popular movies and series right now, in rows of posters to scroll through,
 * from public sources that need no key (Rotten Tomatoes, Apple, TVmaze: see PopularSources). The rows don't depend
 * on any playlist. Choosing a poster opens its details page straight away (like Movies and Series), which then
 * looks for the title in your playlists; ▶ Play plays it from there (see {@link PosterDetails}). A row of shortcuts
 * at the top has the classic Home's items (Live TV, TV Guide, Movies, Series, Search, antenna TV, Playlists,
 * Settings, Exit); they're in the side menu too.
 * Option 2 is the classic Home with its tiles; Settings > Appearance > Main screen picks one.
 */
final class Showcase {
    private Showcase() { }

    static final String PREF = "home_style";
    static final String[] LABELS = {"Option 1: Popular movies & series (default)", "Option 2: Classic (Live TV, Movies, Series and Search tiles)"};

    /** Whether the main screen is option 1 (this screen). */
    static boolean on(SharedPreferences p) { return !"classic".equals(p.getString(PREF, "showcase")); }

    static final int PER_ROW = 30;
    /** Which titles the rows show: Popular, Trending or New (Settings-free: the chips above the rows pick it). */
    static final String LIST_PREF = "home_list";
    static final String[] LISTS = {"popular", "trending", "new"};
    static final String[] LIST_LABELS = {"★  Popular", "↗  Trending", "✦  New"};
    /** How long the popular rows are reused before they're looked up again. */
    static final long KEEP_MS = 6L * 60 * 60 * 1000;

    private static boolean loading;
    /** The main screen waiting for the look-up in progress. */
    private static Spot waiting;

    /** Builds the screen and fills the rows (from the saved rows straight away, refreshed when they're old). */
    static void show(MainActivity a) {
        a.mode = "home";
        a.screenGeneration++;
        a.listGeneration++;
        final int generation = a.screenGeneration;
        FrameLayout scene = new FrameLayout(a);
        View frame = NavRail.wrap(a, scene, "home");
        frame.setBackground(new SteampunkBackdrop(a.getResources(), R.drawable.steampunk_home, true));
        a.setContentView(frame);

        // The highlighted title's picture fills the back of the screen.
        ImageView backdrop = new ImageView(a);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backdrop.setAlpha(.30f);
        scene.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout layout = new LinearLayout(a);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(a.dp(28), a.dp(14), a.dp(24), a.dp(8));
        scene.addView(layout, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout header = new LinearLayout(a);
        header.setGravity(Gravity.CENTER_VERTICAL);
        layout.addView(header, new LinearLayout.LayoutParams(-1, a.dp(40)));
        TextView brand = a.label("WygTV", 28);
        brand.setTypeface(null, Typeface.BOLD);
        brand.setTextColor(Theme.ACCENT);
        header.addView(brand, new LinearLayout.LayoutParams(-2, -1));
        a.status = a.label("", 13);
        a.status.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        a.status.setTextColor(Theme.MUTED);
        header.addView(a.status, new LinearLayout.LayoutParams(0, -1, 1));

        // The original Home's items as one row of shortcuts at the top.
        LinearLayout shortcuts = shortcuts(a);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, a.dp(46));
        slp.setMargins(0, a.dp(2), 0, a.dp(8));
        layout.addView(shortcuts, slp);
        shortcuts.getChildAt(0).requestFocus(); // Live TV, as on the classic Home

        // Spotlight: what the highlighted poster is.
        LinearLayout titleRow = new LinearLayout(a);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        layout.addView(titleRow, new LinearLayout.LayoutParams(-1, a.dp(38)));
        TextView title = a.label("Popular this week", 22);
        title.setTypeface(null, Typeface.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, -1, 1));
        // Popular / Trending / New: which titles the rows below show.
        LinearLayout chips = new LinearLayout(a);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(chips, new LinearLayout.LayoutParams(-2, -1));
        TextView facts = a.label("Movies and series people are watching now. Press OK on one for its details.", 13);
        facts.setTextColor(Theme.ACCENT);
        facts.setSingleLine(true);
        layout.addView(facts, new LinearLayout.LayoutParams(-1, -2));
        TextView plot = a.label("", 13);
        plot.setTextColor(Theme.MUTED);
        plot.setMaxLines(2);
        plot.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, a.dp(38));
        plp.bottomMargin = a.dp(4);
        layout.addView(plot, plp);

        ScrollView scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        layout.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout rows = new LinearLayout(a);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows, new FrameLayout.LayoutParams(-1, -2));

        Spot spot = new Spot(a, generation, backdrop, title, facts, plot, shortcuts);
        JSONObject saved = readSaved(a);
        if (saved != null && saved.optJSONObject("lists") == null) saved = null; // saved by an older WygTV
        spot.rows = rows;
        spot.chips = chips;
        for (int i = 0; i < LISTS.length; i++) {
            String list = LISTS[i];
            TextView c = chip(a, chips, LIST_LABELS[i], list.equals(listOf(a)));
            c.setOnClickListener(v -> {
                a.prefs.edit().putString(LIST_PREF, list).apply();
                for (int j = 0; j < chips.getChildCount(); j++) mark(a, (TextView) chips.getChildAt(j), LISTS[j].equals(list), chips.getChildAt(j).hasFocus());
                if (spot.data != null) fill(a, rows, spot.data, spot);
            });
        }
        if (saved != null) fill(a, rows, saved, spot);
        else {
            a.status.setText("Finding this week's popular movies and series…");
            loadingRows(a, rows);
        }
        if (saved == null || System.currentTimeMillis() - saved.optLong("time") > KEEP_MS || !saved.optString("for").equals(sourcesKey(a)))
            refresh(a, generation, rows, spot);
        else AutoRefresh.show(a, a.playlistsLine());
    }

    /** The spotlight texts and picture, updated as posters are highlighted. */
    private static final class Spot {
        final MainActivity a; final int generation; final ImageView backdrop; final TextView title, facts, plot; final View top;
        LinearLayout rows, chips; JSONObject data;
        /** The poster cards on screen, for the playlist and where-to-watch labels filled in after they're drawn. */
        final java.util.List<Card> cards = new java.util.ArrayList<>();
        JSONObject showing; boolean showingSeries;
        Spot(MainActivity a, int generation, ImageView backdrop, TextView title, TextView facts, TextView plot, View top) {
            this.a = a; this.generation = generation; this.backdrop = backdrop; this.title = title; this.facts = facts; this.plot = plot; this.top = top;
        }
        void show(JSONObject it, boolean series) {
            title.setText(it.optString("_title", it.optString("name", "")));
            StringBuilder b = new StringBuilder(series ? "Series" : "Movie");
            if (!it.optString("_year").isEmpty()) b.append("  •  ").append(it.optString("_year"));
            if (!it.optString("_rating").isEmpty()) b.append("  •  ").append(it.optString("_rating"));
            if (it.optBoolean("_local")) b.append("  •  ▶ In your playlists");
            String where = WhereToWatch.longLine(it.optJSONObject("_watch"));
            if (!where.isEmpty()) b.append("  •  ").append(where);
            facts.setText(b);
            showing = it;
            showingSeries = series;
            plot.setText(it.optString("_overview"));
            String art = it.optString("_backdrop");
            if (art.isEmpty()) art = it.optString("_poster"); // no wide picture from this source: the poster, faded behind
            if (!art.isEmpty()) Details.image(backdrop, art, a.getResources().getDisplayMetrics().widthPixels, generation, a);
        }
    }

    /** Looks up the popular titles and matches them to the playlists on a background thread, then redraws the rows. */
    private static void refresh(MainActivity a, int generation, LinearLayout rows, Spot spot) {
        // The screen that gets the rows: the latest one opened, even if a look-up started from an earlier visit is
        // still running (so the loading cards are always replaced).
        waiting = spot;
        if (loading) return;
        loading = true;
        new Thread(() -> {
            JSONObject result = null;
            try { result = build(a); } catch (OutOfMemoryError e) { System.gc(); } catch (Throwable ignored) { }
            final JSONObject got = result;
            a.runOnUiThread(() -> {
                loading = false;
                Spot s = waiting;
                waiting = null;
                if (s == null) return;
                MainActivity m = s.a;
                if (m.isFinishing() || m.isDestroyed()) return;
                if (got != null) save(m, got);
                if (s.generation != m.screenGeneration || !"home".equals(m.mode)) return;
                if (got == null) {
                    m.status.setText("Couldn't load the popular titles right now. They'll be tried again next time.");
                    if (s.data == null) fill(m, s.rows, new JSONObject(), s); // swap the loading cards for the message
                    return;
                }
                fill(m, s.rows, got, s);
                AutoRefresh.show(m, m.playlistsLine());
            });
        }, "showcase").start();
    }

    /** The popular rows, from public sources that need no key (see {@link PopularSources}). */
    private static JSONObject build(MainActivity a) throws Exception {
        JSONObject out = new JSONObject();
        out.put("time", System.currentTimeMillis());
        out.put("for", sourcesKey(a));
        boolean tmdb = !Tmdb.key(a).isEmpty();
        String today = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date());
        String since = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date(System.currentTimeMillis() - 75L * 86_400_000L));
        JSONObject lists = new JSONObject();
        // With a TMDb key the lists come from TMDb (and their titles' services can be looked up straight away);
        // without one, or when TMDb doesn't answer, from the public lists that need no key.
        lists.put("popular", pair(
                tmdb ? Tmdb.list(a, "movie/popular", false, PER_ROW, "TMDb") : null, () -> PopularSources.movies(PER_ROW),
                tmdb ? Tmdb.list(a, "tv/popular", true, PER_ROW, "TMDb") : null, () -> PopularSources.series(PER_ROW)));
        lists.put("trending", pair(
                tmdb ? Tmdb.list(a, "trending/movie/week", false, PER_ROW, "TMDb") : null, () -> PopularSources.trendingMovies(PER_ROW),
                tmdb ? Tmdb.list(a, "trending/tv/week", true, PER_ROW, "TMDb") : null, () -> PopularSources.trendingSeries(PER_ROW)));
        lists.put("new", pair(
                tmdb ? Tmdb.list(a, "discover/movie?sort_by=popularity.desc&with_release_type=4%7C5&release_date.gte=" + since
                        + "&release_date.lte=" + today + "&watch_region=" + Tmdb.country(), false, PER_ROW, "TMDb") : null,
                () -> PopularSources.newMovies(PER_ROW),
                tmdb ? Tmdb.list(a, "tv/on_the_air", true, PER_ROW, "TMDb") : null, () -> PopularSources.newSeries(PER_ROW)));
        out.put("lists", lists);
        return out;
    }

    private interface Source { JSONArray get(); }

    /** {"vod", "series"}: the TMDb list when it has titles, else the public one. */
    private static JSONObject pair(JSONArray movies, Source moviesElse, JSONArray series, Source seriesElse) throws org.json.JSONException {
        JSONObject o = new JSONObject();
        o.put("vod", movies != null && movies.length() > 0 ? movies : moviesElse.get());
        o.put("series", series != null && series.length() > 0 ? series : seriesElse.get());
        return o;
    }

    /** Which playlists the saved rows were made from, so switching playlists on or off looks them up again. */
    private static String sourcesKey(MainActivity a) { return "v2|" + (Tmdb.key(a).isEmpty() ? "public" : "tmdb") + "|" + Tmdb.country(); }

    /** The list the chips picked: "popular" (the default), "trending" or "new". */
    static String listOf(MainActivity a) {
        String l = a.prefs.getString(LIST_PREF, "popular");
        for (String x : LISTS) if (x.equals(l)) return l;
        return "popular";
    }

    private static void fill(MainActivity a, LinearLayout rows, JSONObject data, Spot spot) {
        rows.removeAllViews();
        spot.data = data;
        spot.cards.clear();
        spot.a.listGeneration++;
        String list = listOf(a);
        JSONObject lists = data.optJSONObject("lists");
        JSONObject chosen = lists == null ? null : lists.optJSONObject(list);
        if (chosen == null) chosen = new JSONObject();
        JSONArray movies = chosen.optJSONArray("vod"), series = chosen.optJSONArray("series");
        String[] heads = list.equals("trending") ? new String[]{"Trending movies this week", "Trending series this week"}
                : list.equals("new") ? new String[]{"New movies to watch at home", "New series and seasons"}
                : new String[]{"Popular movies", "Popular series"};
        View first = null;
        if (movies != null && movies.length() > 0) first = row(a, rows, heads[0] + from(movies), "vod", movies, spot);
        if (series != null && series.length() > 0) { View f = row(a, rows, heads[1] + from(series), "series", series, spot); if (first == null) first = f; }
        annotate(a, spot);
        if (rows.getChildCount() == 0) {
            TextView none = a.label("Couldn't load what's popular right now. Check the internet connection; it's tried again next time. Movies and Series are in the side menu.", 16);
            none.setTextColor(Theme.MUTED);
            none.setPadding(0, a.dp(20), 0, 0);
            rows.addView(none);
        }
        // The rows load after the screen opens: don't pull the highlight off the shortcuts row or the chips.
        if (first != null && !a.isFinishing() && !spot.top.hasFocus() && !spot.chips.hasFocus()) first.requestFocus();
    }

    /**
     * Shown the first time the main screen opens, before any posters are saved: a spinning ring with
     * "Getting movies and shows…" and two rows of empty poster cards that pulse in a wave until the real rows arrive.
     */
    private static void loadingRows(MainActivity a, LinearLayout rows) {
        rows.removeAllViews();
        LinearLayout banner = new LinearLayout(a);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        banner.setPadding(a.dp(14), a.dp(8), a.dp(18), a.dp(8));
        banner.setBackground(Skin.tile(a, false));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
        blp.setMargins(a.dp(4), a.dp(6), 0, a.dp(8));
        rows.addView(banner, blp);
        android.widget.ProgressBar ring = new android.widget.ProgressBar(a);
        ring.setIndeterminate(true);
        ring.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Theme.ACCENT));
        banner.addView(ring, new LinearLayout.LayoutParams(a.dp(30), a.dp(30)));
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(a.dp(12), 0, 0, 0);
        banner.addView(words, new LinearLayout.LayoutParams(-2, -2));
        TextView big = a.label("Getting movies and shows…", 18);
        big.setTypeface(null, Typeface.BOLD);
        big.setTextColor(Theme.ACCENT);
        words.addView(big);
        TextView small = a.label("Looking up what's popular, trending and new. This only takes a moment.", 13);
        small.setTextColor(Theme.MUTED);
        words.addView(small);

        java.util.List<android.animation.Animator> pulses = new java.util.ArrayList<>();
        String[] heads = {"Movies", "Series"};
        for (int r = 0; r < heads.length; r++) {
            TextView h = a.label(heads[r] + "   •   loading…", 17);
            h.setTypeface(null, Typeface.BOLD);
            h.setTextColor(Theme.alpha(Theme.ACCENT, 0xAA));
            h.setPadding(a.dp(4), a.dp(4), 0, a.dp(2));
            rows.addView(h, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout strip = new LinearLayout(a);
            strip.setPadding(a.dp(2), a.dp(4), 0, a.dp(6));
            rows.addView(strip, new LinearLayout.LayoutParams(-1, -2));
            for (int i = 0; i < 9; i++) {
                LinearLayout card = new LinearLayout(a);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setPadding(a.dp(4), a.dp(4), a.dp(4), a.dp(4));
                card.setBackground(Skin.tile(a, false));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.dp(112), -2);
                lp.setMargins(a.dp(5), a.dp(4), a.dp(5), a.dp(4));
                strip.addView(card, lp);
                View art = new View(a);
                art.setBackgroundColor(Theme.alpha(Theme.TEXT, 0x22));
                card.addView(art, new LinearLayout.LayoutParams(-1, a.dp(156)));
                View line = new View(a);
                line.setBackgroundColor(Theme.alpha(Theme.TEXT, 0x22));
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(a.dp(70), a.dp(10));
                llp.setMargins(a.dp(2), a.dp(8), 0, a.dp(4));
                card.addView(line, llp);
                // A soft wave across the cards: each one brightens and dims a little after the one before it.
                android.animation.ObjectAnimator p = android.animation.ObjectAnimator.ofFloat(card, "alpha", .35f, .9f);
                p.setDuration(700);
                p.setStartDelay((long) (i + r * 2) * 110);
                p.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                p.setRepeatMode(android.animation.ValueAnimator.REVERSE);
                card.setAlpha(.35f);
                p.start();
                pulses.add(p);
            }
        }
        // Stop the pulsing once the real rows replace these cards (or the screen changes).
        banner.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { }
            @Override public void onViewDetachedFromWindow(View v) { for (android.animation.Animator p : pulses) p.cancel(); }
        });
    }

    /** "  •  TMDb": where a row's titles come from. */
    private static String from(JSONArray items) {
        JSONObject o = items.optJSONObject(0);
        String s = o == null ? "" : o.optString("_source");
        return s.isEmpty() ? "" : "   •   " + s;
    }

    /** A poster card's views, so the labels can be filled in once they're known. */
    static final class Card {
        final JSONObject it; final boolean series; final TextView line; final ImageView logo;
        Card(JSONObject it, boolean series, TextView line, ImageView logo) { this.it = it; this.series = series; this.line = line; this.logo = logo; }
    }

    /** Shows what's known on a card: "▶ In your playlists" first, else the first service and how it's offered. */
    private static void label(MainActivity a, Card c, int generation) {
        JSONObject w = c.it.optJSONObject("_watch");
        if (c.it.optBoolean("_local")) {
            c.line.setText("▶  In your playlists");
            c.line.setTextColor(Theme.ACCENT);
        } else {
            c.line.setText(WhereToWatch.cardLine(w));
            c.line.setTextColor(Theme.MUTED);
        }
        JSONArray p = w == null ? null : w.optJSONArray("providers");
        String logo = p == null || p.length() == 0 ? "" : p.optJSONObject(0).optString("logo");
        c.logo.setVisibility(logo.isEmpty() ? View.GONE : View.VISIBLE);
        if (!logo.isEmpty()) Details.image(c.logo, logo, a.dp(28), generation, a);
    }

    /**
     * After the rows are drawn: marks the titles a switched-on playlist has (from the movie and series lists already
     * on this device; nothing is downloaded) and then, with a TMDb key, looks up each title's services one by one.
     */
    private static void annotate(MainActivity a, Spot spot) {
        final int screen = spot.generation, list = a.listGeneration;
        final java.util.List<Card> cards = new java.util.ArrayList<>(spot.cards);
        for (Card c : cards) {
            JSONObject w = WhereToWatch.known(a, c.series, c.it);
            if (w != null) { try { c.it.put("_watch", w); } catch (org.json.JSONException ignored) { } }
            label(a, c, screen);
        }
        new Thread(() -> {
            try {
                for (String type : new String[]{"vod", "series"}) {
                    JSONArray posters = new JSONArray();
                    java.util.List<Card> mine = new java.util.ArrayList<>();
                    for (Card c : cards) if (c.series == type.equals("series")) { posters.put(c.it); mine.add(c); }
                    if (mine.isEmpty()) continue;
                    boolean[] here = a.library.inPlaylists(type, posters);
                    a.runOnUiThread(() -> {
                        if (screen != a.screenGeneration || list != a.listGeneration) return;
                        for (int i = 0; i < mine.size(); i++) {
                            try { mine.get(i).it.put("_local", here[i]); } catch (org.json.JSONException ignored) { }
                            label(a, mine.get(i), screen);
                        }
                        refreshSpot(spot);
                    });
                }
                if (Tmdb.key(a).isEmpty()) return;
                int fresh = 0;
                for (Card c : cards) {
                    if (screen != a.screenGeneration || list != a.listGeneration) break;
                    if (c.it.optJSONObject("_watch") != null) continue;
                    JSONObject w = WhereToWatch.lookup(a, c.series, c.it);
                    if (w == null) continue;
                    if (++fresh % 10 == 0) WhereToWatch.store(a);
                    a.runOnUiThread(() -> {
                        try { c.it.put("_watch", w); } catch (org.json.JSONException ignored) { }
                        if (screen != a.screenGeneration) return;
                        label(a, c, screen);
                        if (spot.showing == c.it) refreshSpot(spot);
                    });
                }
                if (fresh > 0) WhereToWatch.store(a);
            } catch (Throwable ignored) { }
        }, "showcase-where").start();
    }

    private static void refreshSpot(Spot spot) { if (spot.showing != null) spot.show(spot.showing, spot.showingSeries); }

    /** One of the Popular / Trending / New chips. */
    private static TextView chip(MainActivity a, LinearLayout row, String text, boolean on) {
        TextView t = a.label(text, 14);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(null, Typeface.BOLD);
        t.setSingleLine(true);
        t.setPadding(a.dp(14), 0, a.dp(14), 0);
        t.setFocusable(true);
        t.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, a.dp(32));
        lp.setMargins(a.dp(4), 0, a.dp(4), 0);
        row.addView(t, lp);
        mark(a, t, on, false);
        t.setOnFocusChangeListener((v, focused) -> {
            int i = row.indexOfChild(t);
            mark(a, t, i >= 0 && LISTS[i].equals(listOf(a)), focused);
            t.animate().scaleX(focused ? 1.06f : 1f).scaleY(focused ? 1.06f : 1f).setDuration(120).start();
        });
        return t;
    }

    private static void mark(MainActivity a, TextView t, boolean on, boolean focused) {
        t.setBackground(Skin.tile(a, focused || on));
        t.setTextColor(focused || on ? Theme.INK : Theme.MUTED);
        t.setAlpha(focused || on ? 1f : .85f);
    }

    /**
     * The classic Home's items, small, in one row: Live TV, TV Guide, Movies, Series, Search, a 📡 tile for each
     * antenna tuner, Playlists, Settings and Exit. Live TV is highlighted when the screen opens.
     */
    private static LinearLayout shortcuts(MainActivity a) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        shortcut(a, row, "▣  Live TV", () -> a.browse("live"));
        shortcut(a, row, "▦  TV Guide", () -> a.openGuide(null));
        if (a.library.hasVod()) {
            shortcut(a, row, "▶  Movies", () -> a.browseVod("vod"));
            shortcut(a, row, "▤  Series", () -> a.browseVod("series"));
        }
        shortcut(a, row, "⌕  Search", () -> MasterSearch.show(a));
        for (JSONObject t : Antenna.tuners(a)) {
            String aid = Antenna.PREFIX + t.optString("id");
            shortcut(a, row, "📡  " + Antenna.nameOf(t), () -> a.showGuide(aid, null, true));
        }
        if (TabloApp.isOn(a.prefs)) shortcut(a, row, "📡  " + TabloApp.nameOf(a.prefs), () -> TabloApp.open(a));
        shortcut(a, row, "☰  Playlists", () -> { Menus.playlistsFromSettings = false; a.playlists(); });
        shortcut(a, row, "⚙  Settings", a::settings);
        if (MenuOrder.homeExit(a.prefs)) shortcut(a, row, "⏻  Exit", a::confirmExit);
        return row;
    }

    private static TextView shortcut(MainActivity a, LinearLayout row, String text, Runnable action) {
        TextView t = a.label(text, 15);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(null, Typeface.BOLD);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(a.dp(6), 0, a.dp(6), 0);
        t.setFocusable(true);
        t.setClickable(true);
        t.setBackground(Skin.tile(a, false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
        lp.setMargins(a.dp(4), a.dp(3), a.dp(4), a.dp(3));
        row.addView(t, lp);
        t.setOnClickListener(v -> action.run());
        t.setOnFocusChangeListener((v, focused) -> {
            t.setBackground(Skin.tile(a, focused));
            t.setTextColor(focused ? Theme.INK : Theme.TEXT);
            t.animate().scaleX(focused ? 1.05f : 1f).scaleY(focused ? 1.05f : 1f).setDuration(120).start();
        });
        return t;
    }

    /** One titled row of posters that scrolls sideways. Returns its first poster. */
    private static View row(MainActivity a, LinearLayout rows, String heading, String type, JSONArray items, Spot spot) {
        TextView h = a.label(heading, 17);
        h.setTypeface(null, Typeface.BOLD);
        h.setTextColor(Theme.ACCENT);
        h.setPadding(a.dp(4), a.dp(4), 0, a.dp(2));
        rows.addView(h, new LinearLayout.LayoutParams(-1, -2));
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipToPadding(false);
        rows.addView(hs, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout strip = new LinearLayout(a);
        strip.setPadding(a.dp(2), a.dp(4), a.dp(40), a.dp(6));
        hs.addView(strip, new FrameLayout.LayoutParams(-2, -2));
        View first = null;
        for (int i = 0; i < items.length(); i++) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) continue;
            View t = tile(a, strip, type, it, items, spot);
            if (first == null) first = t;
        }
        return first;
    }

    private static View tile(MainActivity a, LinearLayout strip, String type, JSONObject it, JSONArray items, Spot spot) {
        boolean series = type.equals("series");
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setFocusable(true);
        t.setClickable(true);
        t.setPadding(a.dp(4), a.dp(4), a.dp(4), a.dp(4));
        t.setBackground(Skin.tile(a, false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.dp(112), -2);
        lp.setMargins(a.dp(5), a.dp(4), a.dp(5), a.dp(4));
        strip.addView(t, lp);
        String name = it.optString("_title", it.optString("name", "Untitled"));
        FrameLayout art = new FrameLayout(a);
        t.addView(art, new LinearLayout.LayoutParams(-1, a.dp(156)));
        TextView placeholder = a.label(name, 13);
        placeholder.setGravity(Gravity.CENTER);
        placeholder.setTextColor(Theme.MUTED);
        placeholder.setPadding(a.dp(4), 0, a.dp(4), 0);
        art.addView(placeholder, new FrameLayout.LayoutParams(-1, -1));
        ImageView poster = new ImageView(a);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.addView(poster, new FrameLayout.LayoutParams(-1, -1));
        String url = it.optString("_poster");
        if (url.isEmpty()) url = it.optString(series ? "cover" : "stream_icon");
        Details.image(poster, url, a.dp(112), spot.generation, a);
        // The first service's logo in the corner of the poster, once it's known.
        ImageView logo = new ImageView(a);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setClipToOutline(true);
        logo.setBackground(a.bg(a.PANEL));
        logo.setVisibility(View.GONE);
        FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(a.dp(28), a.dp(28), Gravity.END | Gravity.BOTTOM);
        llp.setMargins(0, 0, a.dp(4), a.dp(4));
        art.addView(logo, llp);
        TextView label = a.label(name, 12);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setPadding(a.dp(2), a.dp(4), a.dp(2), 0);
        t.addView(label, new LinearLayout.LayoutParams(-1, -2));
        // Where to watch it: "▶ In your playlists", or the first service and how (subscription, free, rent, buy).
        TextView line = a.label("", 10);
        line.setSingleLine(true);
        line.setEllipsize(TextUtils.TruncateAt.END);
        line.setTextColor(Theme.MUTED);
        line.setPadding(a.dp(2), 0, a.dp(2), 0);
        t.addView(line, new LinearLayout.LayoutParams(-1, a.dp(14)));
        spot.cards.add(new Card(it, series, line, logo));
        t.setOnFocusChangeListener((v, focused) -> {
            t.setBackground(Skin.tile(a, focused));
            t.setScaleX(focused ? 1.06f : 1f);
            t.setScaleY(focused ? 1.06f : 1f);
            if (focused) spot.show(it, series);
        });
        t.setOnClickListener(v -> open(a, type, it, items));
        return t;
    }

    /**
     * OK on a poster: opens its details page straight away, like Movies and Series, which then looks for the title
     * in your playlists (see {@link PosterDetails}).
     */
    private static void open(MainActivity a, String type, JSONObject poster, JSONArray row) { PosterDetails.open(a, type, poster); }

    /**
     * Plays the title's trailer: TMDb's when a TMDb key is set, else (or when none is found) a YouTube search for
     * "title year trailer", which needs no key.
     */
    static void trailer(MainActivity a, boolean series, JSONObject poster) {
        Toast.makeText(a, "Finding the trailer…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String key = "";
            try {
                String id = poster.optString("_tmdb");
                if (id.isEmpty()) id = Tmdb.findId(a, series, poster.optString("_title"), poster.optString("_year"));
                if (!id.isEmpty()) key = Tmdb.extras(a, series, id).optString("trailer");
            } catch (Throwable ignored) { }
            final String k = key;
            a.runOnUiThread(() -> {
                if (a.isFinishing() || a.isDestroyed()) return;
                JSONObject m = new JSONObject();
                try { m.put("trailer", k).put("title", poster.optString("_title")).put("year", poster.optString("_year")); } catch (org.json.JSONException ignored) { }
                Details.trailer(a, m, poster.optString("_title"));
            });
        }, "showcase-trailer").start();
    }

    /** Lists where the title can be watched: your playlists, then the official services in this country (see {@link WhereToWatch}). */
    static void whereToWatch(MainActivity a, boolean series, JSONObject poster) { WhereToWatch.show(a, series, poster); }

    private static File file(MainActivity a) { return new File(a.getFilesDir(), "showcase.json"); }

    private static JSONObject readSaved(MainActivity a) {
        File f = file(a);
        if (!f.exists() || f.length() > 4_000_000) return null;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            return new JSONObject(new String(b, 0, n, StandardCharsets.UTF_8));
        } catch (Throwable e) { return null; }
    }

    private static void save(MainActivity a, JSONObject data) {
        try (FileOutputStream out = new FileOutputStream(file(a))) { out.write(data.toString().getBytes(StandardCharsets.UTF_8)); } catch (Throwable ignored) { }
    }

    /** Forgets the saved rows (e.g. when playlists update), so the next visit looks them up again. */
    static void forget(MainActivity a) { file(a).delete(); PosterDetails.forget(); }
}
