package com.wygtv.tv;

import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Parental controls: a PIN, and per playlist the Live TV / Movies / Series categories and the live channels that
 * need it. Locked categories ask for the PIN before they open; locked channels and anything in a locked category ask
 * before they play, show no live preview, and are skipped by channel up/down. One correct PIN unlocks everything
 * until WygTV is closed or sent to the background, or "Lock again now" is chosen.
 *
 * Saved as sets next to the hidden ones: {@code <playlist prefix>locked_categories_<live|vod|series>} and
 * {@code <playlist prefix>locked_channels_live}. The PIN itself is only kept as a salted SHA-256.
 */
final class Parental {
    private Parental() { }

    static final String PIN = "parental_pin", SALT = "parental_salt";
    private static boolean unlocked;

    // ---------------------------------------------------------------- state

    static boolean on(MainActivity a) { return !a.prefs.getString(PIN, "").isEmpty(); }

    static boolean open(MainActivity a) { return !on(a) || unlocked; }

    /** Called when WygTV leaves the screen: locked things need the PIN again. */
    static void relock() { unlocked = false; }

    static String catKey(String prefix, String section) { return prefix + "locked_categories_" + section; }

    static String chanKey(String prefix) { return prefix + "locked_channels_live"; }

    static Set<String> set(MainActivity a, String key) { return a.prefs.getStringSet(key, Collections.<String>emptySet()); }

    /** Locked for this playlist prefix: the category, or (live) the channel itself. */
    static boolean locked(MainActivity a, String prefix, String section, String categoryId, String streamId) {
        if (!on(a)) return false;
        if (categoryId != null && !categoryId.isEmpty() && set(a, catKey(prefix, section)).contains(categoryId)) return true;
        return "live".equals(section) && streamId != null && !streamId.isEmpty() && set(a, chanKey(prefix)).contains(streamId);
    }

    /** The playlist prefix of a list item: its "playlist" tag, else the playlist in use. */
    static String prefixOf(MainActivity a, JSONObject item) {
        String pid = item == null ? "" : item.optString("playlist");
        JSONObject p = pid.isEmpty() || pid.equals(a.library.activeId()) ? null : a.library.find(pid);
        return p == null ? a.accountPrefix() : Library.prefixOf(p);
    }

    /** True when this channel / movie / series item is locked right now (PIN set and not unlocked). */
    static boolean lockedItem(MainActivity a, JSONObject item, String section) {
        if (item == null || open(a)) return false;
        String id = item.optString("live".equals(section) ? "stream_id" : "series".equals(section) ? "series_id" : "stream_id");
        return locked(a, prefixOf(a, item), section, item.optString("category_id"), id);
    }

    /** A category of the playlist in use is locked right now. */
    static boolean lockedCategory(MainActivity a, String section, String categoryId) {
        return !open(a) && locked(a, a.accountPrefix(), section, categoryId, null);
    }

    /**
     * Before play(): a live channel (or its category, looked up in the lists already loaded) of the playlist in use,
     * or a movie / episode in a locked category of the list on screen.
     */
    static boolean lockedStream(MainActivity a, String type, String id) {
        if (open(a)) return false;
        String section = type.equals("live") || type.equals("catchup") ? "live" : type.equals("series") ? "series" : "vod";
        String pre = a.accountPrefix();
        if (section.equals("live") && set(a, chanKey(pre)).contains(id)) return true;
        String cat = categoryIn(a.items, id);
        if (cat == null && section.equals("live")) cat = categoryIn(a.activeLive, id);
        if (cat == null && !section.equals("live") && a.category != null && !a.category.isEmpty()) cat = a.category;
        return cat != null && set(a, catKey(pre, section)).contains(cat);
    }

    private static String categoryIn(JSONArray list, String id) {
        if (list == null) return null;
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o != null && (id.equals(o.optString("stream_id")) || id.equals(o.optString("series_id")))) return o.optString("category_id");
        }
        return null;
    }

    /** Runs {@code ok} at once when nothing is locked or it's unlocked already, else after the right PIN. */
    static void guard(MainActivity a, String what, Runnable ok) {
        if (open(a)) { ok.run(); return; }
        askPin(a, "🔒  " + what + " is locked", "Enter the parental PIN.", ok, null);
    }

    /** {@code cancel} (may be null) runs on Cancel, Back or a wrong PIN. */
    private static void askPin(MainActivity a, String title, String message, Runnable ok, Runnable cancel) {
        EditText pin = pinField(a);
        new Dialogs.Builder(a).setTitle(title).setMessage(message).setView(wrap(a, pin))
                .setPositiveButton("Unlock", (d, w) -> {
                    if (matches(a, pin.getText().toString())) { unlocked = true; ok.run(); }
                    else { Toast.makeText(a, "Wrong PIN.", Toast.LENGTH_LONG).show(); if (cancel != null) cancel.run(); }
                })
                .setNegativeButton("Cancel", (d, w) -> { if (cancel != null) cancel.run(); })
                .setOnCancelListener(d -> { if (cancel != null) cancel.run(); }).show();
        pin.requestFocus();
    }

    // ---------------------------------------------------------------- PIN

    static String hash(String salt, String pin) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest((salt + ":" + pin).getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (byte x : h) b.append(String.format(java.util.Locale.ROOT, "%02x", x & 0xFF));
            return b.toString();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    static boolean validPin(String pin) { return pin != null && pin.matches("\\d{4,8}"); }

    private static boolean matches(MainActivity a, String pin) {
        return on(a) && hash(a.prefs.getString(SALT, ""), pin.trim()).equals(a.prefs.getString(PIN, ""));
    }

    private static void savePin(MainActivity a, String pin) {
        byte[] s = new byte[16];
        new SecureRandom().nextBytes(s);
        StringBuilder salt = new StringBuilder();
        for (byte x : s) salt.append(String.format(java.util.Locale.ROOT, "%02x", x & 0xFF));
        a.prefs.edit().putString(SALT, salt.toString()).putString(PIN, hash(salt.toString(), pin)).apply();
        unlocked = true; // the person who just set it is the parent
    }

    private static EditText pinField(MainActivity a) {
        EditText e = new EditText(a);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setHint("PIN (4 to 8 digits)");
        e.setTextColor(Theme.TEXT);
        e.setHintTextColor(Theme.HINT);
        return e;
    }

    private static LinearLayout wrap(MainActivity a, android.view.View v) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(a.dp(24), a.dp(8), a.dp(24), 0);
        box.addView(v, new LinearLayout.LayoutParams(-1, -2));
        return box;
    }

    /** New PIN, typed twice. */
    private static void createPin(MainActivity a, Runnable done) {
        EditText first = pinField(a), second = pinField(a);
        second.setHint("The same PIN again");
        LinearLayout box = wrap(a, first);
        box.addView(second, new LinearLayout.LayoutParams(-1, -2));
        new Dialogs.Builder(a).setTitle("🔒  Choose a parental PIN")
                .setMessage("4 to 8 digits. Locked categories and channels will ask for it. Keep it somewhere safe: without it, the locks can only be removed by clearing WygTV's data.")
                .setView(box)
                .setPositiveButton("Save PIN", (d, w) -> {
                    String p = first.getText().toString().trim();
                    if (!validPin(p)) { Toast.makeText(a, "Use 4 to 8 digits.", Toast.LENGTH_LONG).show(); createPin(a, done); return; }
                    if (!p.equals(second.getText().toString().trim())) { Toast.makeText(a, "The two PINs don't match. Try again.", Toast.LENGTH_LONG).show(); createPin(a, done); return; }
                    savePin(a, p);
                    Toast.makeText(a, "Parental PIN saved.", Toast.LENGTH_SHORT).show();
                    done.run();
                })
                .setNegativeButton("Cancel", (d, w) -> done.run())
                .setOnCancelListener(d -> done.run()).show();
        first.requestFocus();
    }

    // ---------------------------------------------------------------- the menu (from Manage channels)

    /** Parental controls for one playlist. Needs the PIN to open once one is set. */
    static void menu(MainActivity a, JSONObject p, Runnable back) {
        if (on(a) && !unlocked) { askPin(a, "🔒  Parental controls", "Enter the parental PIN to change the locks.", () -> menu(a, p, back), back); return; }
        String pre = Library.prefixOf(p);
        boolean m3u = Library.M3U.equals(p.optString("type"));
        int cats = set(a, catKey(pre, "live")).size() + (m3u ? 0 : set(a, catKey(pre, "vod")).size() + set(a, catKey(pre, "series")).size());
        int chans = set(a, chanKey(pre)).size();
        List<String> items = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        Runnable again = () -> menu(a, p, back);
        if (!on(a)) {
            items.add("Turn on parental controls (choose a PIN)");
            actions.add(() -> createPin(a, again));
        } else {
            items.add("Lock categories" + (cats == 0 ? "" : "   (" + cats + " locked)"));
            actions.add(() -> lockCategories(a, p, again));
            items.add("Lock channels" + (chans == 0 ? "" : "   (" + chans + " locked)"));
            actions.add(() -> lockChannels(a, p, again));
            items.add("Change PIN");
            actions.add(() -> createPin(a, again));
            items.add("Lock again now");
            actions.add(() -> { unlocked = false; Toast.makeText(a, "Locked. The PIN is needed again.", Toast.LENGTH_SHORT).show(); back.run(); });
            items.add("Turn off parental controls");
            actions.add(() -> new Dialogs.Builder(a).setTitle("Turn off parental controls?")
                    .setMessage("The PIN is removed and nothing asks for it. Your locked lists are kept, so they work again if you turn parental controls back on.")
                    .setPositiveButton("Turn off", (d, w) -> { a.prefs.edit().remove(PIN).remove(SALT).apply(); unlocked = false; again.run(); })
                    .setNegativeButton("Cancel", (d, w) -> again.run())
                    .setOnCancelListener(d -> again.run()).show());
        }
        new Dialogs.Builder(a).setTitle("🔒  Parental controls  •  " + Library.nameOf(p))
                .setItems(items.toArray(new String[0]), (d, w) -> actions.get(w).run())
                .setNegativeButton("Close", (d, w) -> back.run())
                .setOnCancelListener(d -> back.run()).show();
    }

    /** The tick page for this playlist's categories: ticked = locked. */
    private static void lockCategories(MainActivity a, JSONObject p, Runnable after) {
        String pre = Library.prefixOf(p);
        boolean m3u = Library.M3U.equals(p.optString("type"));
        int n = a.liveOnly() || m3u ? 1 : Manage.SECTIONS.length;
        List<Manage.Group> groups = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String section = Manage.SECTIONS[i], name = Manage.SECTION_NAMES[i];
            Manage.Group g = new Manage.Group("🔒  " + name + " categories", catKey(pre, section), true,
                    got -> Manage.fetchCategories(a, p, section, got, "This playlist has no " + name + " categories."));
            g.name = name + " categories";
            groups.add(g);
        }
        Manage.Page page = new Manage.Page(a, "LOCK CATEGORIES  •  " + Library.nameOf(p).toUpperCase(java.util.Locale.ROOT), "categories", groups, 0, after);
        page.ticked = true;
        page.onWord = "locked";
        page.offWord = "open";
        page.open();
    }

    /** The tick page for this playlist's live channels, by category: ticked = locked. */
    private static void lockChannels(MainActivity a, JSONObject p, Runnable after) {
        String key = chanKey(Library.prefixOf(p));
        Manage.fetchCategories(a, p, "live", (catIds, catNames, empty) -> {
            JSONArray[] all = new JSONArray[1];
            List<Manage.Group> groups = new ArrayList<>();
            Manage.Page[] page = new Manage.Page[1];
            groups.add(new Manage.Group("🔒  Locked channels", key, true, got -> channelsOf(a, p, all, null, page[0].original(key), got, "No channels are locked.")));
            for (int i = 0; i < catIds.size(); i++) {
                String cid = catIds.get(i), cname = catNames.get(i);
                groups.add(new Manage.Group("›  " + cname, key, false, got -> channelsOf(a, p, all, cid, null, got, "No channels in " + cname + ".")));
            }
            page[0] = new Manage.Page(a, "LOCK CHANNELS  •  " + Library.nameOf(p).toUpperCase(java.util.Locale.ROOT), "channels", groups, catIds.isEmpty() ? 0 : 1, after);
            page[0].ticked = true;
            page[0].onWord = "locked";
            page[0].offWord = "open";
            page[0].open();
        }, "This playlist has no Live TV categories.");
    }

    /** One category's channels (or only {@code onlyThese}), from the playlist's whole channel list, read once per page. */
    private static void channelsOf(MainActivity a, JSONObject p, JSONArray[] cache, String categoryId, Set<String> onlyThese, Manage.Got got, String empty) {
        new Thread(() -> {
            JSONArray list = cache[0];
            if (list == null) {
                try { list = a.library.liveSearchList(p); } catch (Throwable e) { list = new JSONArray(); }
                cache[0] = list;
            }
            List<String> ids = new ArrayList<>(), names = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < list.length(); i++) {
                JSONObject c = list.optJSONObject(i);
                if (c == null) continue;
                String id = c.optString("stream_id");
                if (id.isEmpty() || !seen.add(id)) continue;
                if (categoryId != null && !categoryId.equals(c.optString("category_id"))) continue;
                if (onlyThese != null && !onlyThese.contains(id)) continue;
                ids.add(id);
                names.add(c.optString("name", "Channel"));
            }
            a.runOnUiThread(() -> { if (!a.isFinishing()) got.run(ids, names, empty); });
        }).start();
    }
}
