package com.wygtv.tv;

import android.app.AlertDialog;
import android.graphics.Typeface;
import android.text.InputType;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;

/**
 * Playlists, first-time setup, Settings and Recently watched: the setup side of the app,
 * organised the way IPTVnator does it (a playlist manager you start from, then a settings page).
 */
final class Menus {

    static final String[] START_KEYS = {"home", "live", "guide", "last", "favorites", "recent"};
    static final String[] START_LABELS = {"Home", "Live TV", "TV Guide", "Last channel watched (CH+/CH- go through Favorites)", "Favorites", "Recently watched"};
    /** In Live TV only mode the app starts on the guide or straight on the last channel. */
    static final String[] START_KEYS_LIVE = {"guide", "last"};
    static final String[] START_LABELS_LIVE = {"TV Guide", "Last channel watched (CH+/CH- go through Favorites)"};
    static final String[] FORMAT_KEYS = {"auto", "ts", "m3u8"};
    static final String[] FORMAT_LABELS = {"Automatic (provider default)", "MPEG-TS (.ts)", "HLS (.m3u8)"};

    private Menus() { }

    // ------------------------------------------------------------------ first-time setup

    static void setup(MainActivity a) {
        a.mode = "setup";
        a.screenGeneration++;
        FrameLayout scene = new FrameLayout(a);
        scene.setBackground(new SteampunkBackdrop(a.getResources(), R.drawable.steampunk_home, true));
        a.setContentView(scene);
        LinearLayout center = new LinearLayout(a);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        center.setPadding(a.dp(80), a.dp(20), a.dp(80), a.dp(20));
        scene.addView(center, new FrameLayout.LayoutParams(-1, -1));
        TextView small = a.label("WELCOME TO WYGTV", 15);
        small.setTextColor(Theme.ACCENT);
        small.setLetterSpacing(.18f);
        small.setGravity(Gravity.CENTER);
        center.addView(small, new LinearLayout.LayoutParams(-1, a.dp(35)));
        TextView heading = a.label("Add your first playlist", 30);
        heading.setTypeface(null, Typeface.BOLD);
        heading.setGravity(Gravity.CENTER);
        center.addView(heading, new LinearLayout.LayoutParams(-1, a.dp(56)));
        TextView hint = a.label("Pick how your provider gave you access, or restore a WygTV backup. You can add more playlists later from the menu.", 16);
        hint.setTextColor(Theme.MUTED);
        hint.setGravity(Gravity.CENTER);
        center.addView(hint, new LinearLayout.LayoutParams(-1, a.dp(40)));
        LinearLayout tiles = new LinearLayout(a);
        tiles.setGravity(Gravity.CENTER);
        center.addView(tiles, new LinearLayout.LayoutParams(-1, a.dp(170)));
        TextView xtream = a.homeTile("⚙", "Xtream Codes\nserver + username", tiles, () -> xtreamForm(a, null, null));
        a.homeTile("☰", "M3U link\nplaylist URL", tiles, () -> m3uForm(a, null));
        a.homeTile("▤", "Stalker portal\nportal URL + MAC", tiles, () -> stalkerForm(a, null));
        a.homeTile("📡", "HDHomeRun\nantenna TV tuner", tiles, () -> hdhrForm(a, null));
        a.homeTile("🌐", "Free TV\nIPTV-org (GitHub)", tiles, () -> FreeTv.add(a, () -> { if (!a.library.isEmpty()) a.firstScreen(); }));
        a.homeTile("↺", "Restore\nfrom a backup", tiles, () -> Backup.restore(a));
        for (int i = 0; i < tiles.getChildCount(); i++) ((TextView) tiles.getChildAt(i)).setTextSize(21);
        xtream.requestFocus();
    }

    // ------------------------------------------------------------------ playlists manager

    static void playlists(MainActivity a) {
        boolean fromSettings = playlistsFromSettings;
        a.mode = "playlists";
        a.shell(fromSettings ? "SETTINGS  •  PLAYLISTS" : "PLAYLISTS");
        TreeMenu.clear(); // full width; Back returns to Settings > Manage playlists when opened from there
        LinearLayout list = column(a);
        note(a, list, "Every playlist that is on is ready to watch at once in Live TV, Movies, Series, the TV guide and Search. Press OK on a playlist to turn it on or off, edit it, refresh it or delete it.");
        JSONArray all = a.library.all();
        View focus = null;
        for (int i = 0; i < all.length(); i++) {
            JSONObject p = all.optJSONObject(i);
            if (p == null || Library.isSeparate(p)) continue; // tuners and Free TV lists are managed in Settings
            boolean on = a.library.isOn(p);
            String updated = on ? AutoRefresh.playlistLine(a, p) : "";
            TextView row = a.button((on ? "☑  " : "☐  ") + p.optString("title", "Playlist") + (on ? "" : "   (off)") + "\n      " + describe(p) + (updated.isEmpty() ? "" : "  •  " + updated), list, () -> playlistActions(a, p));
            row.setTextSize(19);
            if (!on) row.setTextColor(Theme.MUTED);
            if (focus == null) focus = row;
        }
        if (all.length() > 1) a.button("☑  Select Active Playlists…", list, () -> Manage.playlistsOnOff(a, () -> playlists(a)));
        TextView addX = a.button("+  Add an Xtream Codes login", list, () -> xtreamForm(a, null, null));
        a.button("+  Add an M3U playlist link", list, () -> m3uForm(a, null));
        a.button("+  Add a Stalker portal (portal URL + MAC address)", list, () -> stalkerForm(a, null));
        int extraCount = a.library.extras.urls().size();
        a.button("▦  TV guides (EPG)" + "\n      " + (extraCount == 0 ? "extra XMLTV guide links, free guides by country, which guide wins" : extraCount + (extraCount == 1 ? " extra guide link" : " extra guide links")), list, () -> extraGuides(a, () -> playlists(a)));
        a.button("⟳  Update playlists and guides now\n      " + AutoRefresh.summary(a), list, () -> {
            if (AutoRefresh.running()) { Toast.makeText(a, "Already updating. The status line at the bottom shows how it's going.", Toast.LENGTH_LONG).show(); return; }
            boolean wait = AutoRefresh.waits(a.prefs);
            AutoRefresh.updateAll(a, wait ? () -> playlists(a) : null);
            if (!wait) playlists(a);
        });
        (focus == null ? addX : focus).requestFocus();
    }

    static String describe(JSONObject p) {
        StringBuilder s = new StringBuilder();
        if (Library.isHdhr(p)) {
            s.append("HDHomeRun tuner");
            int n = p.optInt("count", -1);
            if (n >= 0) s.append("  •  ").append(n).append(n == 1 ? " channel" : " channels");
            s.append("  •  ").append(hostOf(p.optString("url")));
            int t = p.optInt("tuners", 0);
            if (t > 0) s.append("  •  ").append(t).append(t == 1 ? " tuner" : " tuners");
        } else if (Library.M3U.equals(p.optString("type"))) {
            s.append("M3U playlist");
            int n = p.optInt("count", -1);
            if (n >= 0) s.append("  •  ").append(n).append(n == 1 ? " channel" : " channels");
            s.append("  •  ").append(hostOf(p.optString("url")));
        } else if (Stalker.is(p)) {
            s.append("Stalker portal  •  ").append(hostOf(Stalker.root(p.optString("portal")))).append("  •  ").append(p.optString("mac"));
            String exp = expiryText(p.optString("expiry"));
            if (!exp.isEmpty()) s.append("  •  ").append(exp);
        } else {
            s.append("Xtream Codes  •  ").append(hostOf(p.optString("host"))).append("  •  ").append(p.optString("user"));
            String exp = expiryText(p.optString("expiry"));
            if (!exp.isEmpty()) s.append("  •  ").append(exp);
        }
        if (!p.optString("epg").isEmpty()) s.append("  •  own TV guide");
        return s.toString();
    }

    static String hostOf(String url) {
        try { String h = new URI(url).getHost(); return h == null ? url : h; } catch (Exception e) { return url; }
    }

    /** Xtream gives a unix time (or null/"Unknown"); show it as a date. */
    static String expiryText(String exp) {
        if (exp == null || exp.isEmpty() || exp.equals("null") || exp.equalsIgnoreCase("unknown")) return "";
        try {
            long t = Long.parseLong(exp.trim()) * 1000L;
            return "expires " + java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(new java.util.Date(t));
        } catch (NumberFormatException e) {
            return "expires " + exp;
        }
    }

    private static void playlistActions(MainActivity a, JSONObject p) {
        boolean on = a.library.isOn(p);
        String[] items = {on ? "Turn off (skip it in menus, guides, Search and updates)" : "Turn on (show it everywhere again)", "Edit", "Refresh now", "Manage categories (hide or show)", "TV guide (EPG) link" + (p.optString("epg").isEmpty() ? "" : "  •  " + hostOf(p.optString("epg"))), "Delete"};
        new Dialogs.Builder(a).setTitle(p.optString("title", "Playlist") + (on ? "" : "   (off)")).setItems(items, (d, which) -> {
            if (which == 0) setOn(a, p, !on);
            else if (which == 1) { if (Library.isHdhr(p)) hdhrForm(a, p); else if (Library.M3U.equals(p.optString("type"))) m3uForm(a, p); else if (Stalker.is(p)) stalkerForm(a, p); else xtreamForm(a, p, null); }
            else if (which == 2) refresh(a, p);
            else if (which == 3) Manage.categories(a, p, () -> playlists(a));
            else if (which == 4) guideSource(a, p, () -> playlists(a));
            else new Dialogs.Builder(a).setTitle("Delete “" + p.optString("title", "Playlist") + "”?")
                        .setMessage("Its favorites stay saved, so they come back if you add the same playlist again.")
                        .setPositiveButton("Delete", (d2, w2) -> {
                            a.library.remove(p.optString("id"));
                            a.forgetPlaylistData();
                            if (a.library.isEmpty()) setup(a); else playlists(a);
                        }).setNegativeButton("Cancel", null).show();
        }).show();
    }

    /** Turns one playlist on or off (at least one stays on), then redraws the playlists screen. */
    private static void setOn(MainActivity a, JSONObject p, boolean on) {
        java.util.Set<String> off = new java.util.HashSet<>(a.library.offIds());
        if (on) off.remove(p.optString("id")); else off.add(p.optString("id"));
        if (!on && off.size() >= a.library.all().length()) { Toast.makeText(a, "Keep at least one playlist on.", Toast.LENGTH_LONG).show(); return; }
        a.prefs.edit().putStringSet(Library.OFF, off).apply();
        Manage.applyPlaylistsOnOff(a);
        Toast.makeText(a, p.optString("title", "Playlist") + (on ? " is on." : " is off. It is skipped until you turn it back on."), Toast.LENGTH_LONG).show();
        playlists(a);
    }

    /** Refresh now: the playlist's channels (or account) and its guide, shown in the status line or on the progress screen. */
    private static void refresh(MainActivity a, JSONObject p) {
        boolean tuner = Library.isHdhr(p);
        if (Stalker.is(p)) StalkerServer.forget(p.optString("id"));
        AutoRefresh.updateOne(a, p, () -> { if (tuner) backToTuners(a); else playlists(a); });
    }

    /**
     * After a playlist sent from the phone is saved and loaded: Manage channels opens on it, to hide or show its
     * categories; OK on Save (or leaving the page) goes on to the first screen.
     */
    private static void afterPhoneAdd(MainActivity a, JSONObject p) {
        if (a.isFinishing() || a.isDestroyed()) return;
        Toast.makeText(a, "Saved. Hide or show its categories, then press OK on Save.", Toast.LENGTH_LONG).show();
        Manage.categories(a, p, a::firstScreen);
    }

    // ------------------------------------------------------------------ add / edit forms

    /** Xtream login form. {@code prefill} = {server, user, pass} from a pasted get.php link. */
    static void xtreamForm(MainActivity a, JSONObject existing, String[] prefill) {
        a.mode = "login";
        a.shell(existing == null ? "ADD XTREAM CODES LOGIN" : "EDIT PLAYLIST");
        LinearLayout form = column(a);
        form.setPadding(a.dp(80), a.dp(4), a.dp(80), 0);
        LinearLayout phoneSlot = phoneSlot(a, form); // "Type it on your phone" goes first, at the top
        EditText title = a.field(form, "Playlist name (e.g. Living room)", existing == null ? "" : existing.optString("title"));
        EditText host = a.field(form, "Server URL (http://host:port) or a full get.php link", prefill != null ? prefill[0] : existing == null ? "" : existing.optString("host"));
        EditText user = a.field(form, "Username", prefill != null ? prefill[1] : existing == null ? "" : existing.optString("user"));
        EditText pass = a.field(form, "Password", prefill != null ? prefill[2] : existing == null ? "" : existing.optString("pass"));
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText epg = a.field(form, "TV guide (XMLTV) link, optional: leave empty to use the provider's", existing == null ? "" : existing.optString("epg"));
        final boolean[] fromPhone = {false};
        TextView save = a.button("Save & connect", form, () -> {
            String h = host.getText().toString().trim();
            String[] fromLink = M3u.xtreamLogin(h);
            if (fromLink != null) { h = fromLink[0]; user.setText(fromLink[1]); pass.setText(fromLink[2]); host.setText(h); }
            h = h.replaceAll("/+$", "");
            String u = user.getText().toString().trim(), pw = pass.getText().toString();
            if (!XtreamProtocol.validLogin(h, u, pw)) { alert(a, "Enter an http:// or https:// server address, a username and a password."); return; }
            final String server = h;
            a.fetch(h + "/player_api.php?username=" + a.enc(u) + "&password=" + a.enc(pw), data -> {
                JSONObject info = data.optJSONObject("user_info");
                if (info == null || info.optInt("auth", 0) != 1 || !"Active".equalsIgnoreCase(info.optString("status"))) {
                    alert(a, "Login rejected or account inactive. Nothing was saved.");
                    return;
                }
                JSONObject p = existing != null ? existing : Library.newPlaylist(Library.XTREAM);
                String name = title.getText().toString().trim();
                try {
                    p.put("title", name.isEmpty() ? hostOf(server) : name).put("host", server).put("user", u).put("pass", pw)
                            .put("expiry", info.optString("exp_date", "")).put("epg", epg.getText().toString().trim());
                } catch (JSONException ignored) { }
                a.library.put(p);
                a.switchPlaylist(p);
                Toast.makeText(a, "Connected to " + p.optString("title"), Toast.LENGTH_SHORT).show();
                AutoRefresh.added(a, p, fromPhone[0] ? () -> afterPhoneAdd(a, p) : a::firstScreen);
            }, "Connection failed");
        });
        TextView phone = a.button("📱  Type it on your phone", phoneSlot, () -> PhoneEntry.open(a, "Xtream Codes login",
                "The server can also be a full get.php link: the username and password are then taken from it.",
                new PhoneEntry.Field[]{
                        new PhoneEntry.Field("title", "Playlist name (e.g. Living room)", title.getText().toString(), "text"),
                        new PhoneEntry.Field("host", "Server URL (http://host:port) or a full get.php link", host.getText().toString(), "url"),
                        new PhoneEntry.Field("user", "Username", user.getText().toString(), "text"),
                        new PhoneEntry.Field("pass", "Password", "", "password"),
                        new PhoneEntry.Field("epg", "TV guide (XMLTV) link, optional", epg.getText().toString(), "url")},
                v -> {
                    fillFromPhone(title, v.get("title"));
                    fillFromPhone(host, v.get("host"));
                    fillFromPhone(user, v.get("user"));
                    fillFromPhone(pass, v.get("pass"));
                    fillFromPhone(epg, v.get("epg"));
                    fromPhone[0] = true;
                    filledFromPhone(a, save);
                }));
        a.button("Cancel", form, () -> a.leaveForm());
        (existing == null ? phone : host).requestFocus();
    }

    /**
     * Stalker / Ministra portal form: portal URL + MAC address (optional serial number and device ID for portals
     * that check them). It is saved as an Xtream-style playlist whose server is the app's own {@link StalkerServer}.
     */
    static void stalkerForm(MainActivity a, JSONObject existing) {
        a.mode = "login";
        a.shell(existing == null ? "ADD STALKER PORTAL" : "EDIT PLAYLIST");
        LinearLayout form = column(a);
        form.setPadding(a.dp(80), a.dp(4), a.dp(80), 0);
        LinearLayout phoneSlot = phoneSlot(a, form);
        EditText title = a.field(form, "Playlist name (e.g. Living room)", existing == null ? "" : existing.optString("title"));
        EditText portal = a.field(form, "Portal URL (e.g. http://host:8080/c/)", existing == null ? "" : existing.optString("portal"));
        portal.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText mac = a.field(form, "MAC address (00:1A:79:XX:XX:XX)", existing == null ? Stalker.DEFAULT_MAC_PREFIX : existing.optString("mac"));
        EditText sn = a.field(form, "Serial number, optional: only if your provider gave you one", existing == null ? "" : existing.optString("sn"));
        EditText dev = a.field(form, "Device ID, optional: only if your provider gave you one", existing == null ? "" : existing.optString("device_id"));
        EditText epg = a.field(form, "TV guide (XMLTV) link, optional: leave empty to use the portal's", existing == null ? "" : existing.optString("epg"));
        note(a, form, "Stalker portals (MAG box logins) give you Live TV with the portal's TV guide, plus Movies and Series when the portal has them.");
        final boolean[] fromPhone = {false};
        TextView save = a.button("Save & connect", form, () -> {
            String url = portal.getText().toString().trim();
            String m = Stalker.normalizeMac(mac.getText().toString());
            if (url.isEmpty() || url.contains(" ")) { alert(a, "Enter the portal URL your provider gave you, like http://host:8080/c/."); return; }
            if (m.isEmpty()) { alert(a, "Enter the MAC address your provider registered, like 00:1A:79:12:34:56."); return; }
            if (!url.matches("(?i)^https?://.*")) url = "http://" + url;
            JSONObject p;
            try { p = existing != null ? new JSONObject(existing.toString()) : Library.newPlaylist(Library.XTREAM); } catch (JSONException e) { return; }
            String name = title.getText().toString().trim();
            try {
                p.put("stalker", true).put("portal", url).put("mac", m).put("sn", sn.getText().toString().trim()).put("device_id", dev.getText().toString().trim())
                        .put("title", name.isEmpty() ? hostOf(Stalker.root(url)) : name).put("host", Stalker.hostFor(p.optString("id")))
                        .put("user", m).put("pass", "stalker").put("epg", epg.getText().toString().trim());
            } catch (JSONException ignored) { }
            StalkerServer.pending(p);
            a.status.setText("Connecting to the portal…");
            Toast.makeText(a, "Connecting to the portal…", Toast.LENGTH_SHORT).show();
            final int gen = a.screenGeneration;
            String test = p.optString("host") + "/player_api.php?username=" + a.enc(m) + "&password=stalker";
            new Thread(() -> {
                JSONObject info = null;
                try { info = new JSONObject(Library.download(test, 90000).trim()).optJSONObject("user_info"); } catch (Exception ignored) { }
                final JSONObject got = info;
                a.runOnUiThread(() -> {
                    StalkerServer.donePending(p.optString("id"));
                    if (a.isFinishing() || a.isDestroyed() || gen != a.screenGeneration) return;
                    a.status.setText("");
                    if (got == null || got.optInt("auth", 0) != 1) {
                        alert(a, "The portal didn't accept this MAC address, or didn't answer. Check the portal URL and MAC address. Nothing was saved.");
                        return;
                    }
                    try { p.put("expiry", got.optString("exp_date", "")); } catch (JSONException ignored) { }
                    a.library.put(p);
                    a.switchPlaylist(p);
                    Toast.makeText(a, "Connected to " + p.optString("title"), Toast.LENGTH_SHORT).show();
                    AutoRefresh.added(a, p, fromPhone[0] ? () -> afterPhoneAdd(a, p) : a::firstScreen);
                });
            }).start();
        });
        TextView phone = a.button("📱  Type it on your phone", phoneSlot, () -> PhoneEntry.open(a, "Stalker portal",
                "The MAC address is the one your provider registered for you (it usually starts with 00:1A:79).",
                new PhoneEntry.Field[]{
                        new PhoneEntry.Field("title", "Playlist name (e.g. Living room)", title.getText().toString(), "text"),
                        new PhoneEntry.Field("portal", "Portal URL (e.g. http://host:8080/c/)", portal.getText().toString(), "url"),
                        new PhoneEntry.Field("mac", "MAC address (00:1A:79:XX:XX:XX)", mac.getText().toString(), "text"),
                        new PhoneEntry.Field("sn", "Serial number, optional", sn.getText().toString(), "text"),
                        new PhoneEntry.Field("device_id", "Device ID, optional", dev.getText().toString(), "text"),
                        new PhoneEntry.Field("epg", "TV guide (XMLTV) link, optional", epg.getText().toString(), "url")},
                v -> {
                    fillFromPhone(title, v.get("title"));
                    fillFromPhone(portal, v.get("portal"));
                    fillFromPhone(mac, v.get("mac"));
                    fillFromPhone(sn, v.get("sn"));
                    fillFromPhone(dev, v.get("device_id"));
                    fillFromPhone(epg, v.get("epg"));
                    fromPhone[0] = true;
                    filledFromPhone(a, save);
                }));
        a.button("Cancel", form, () -> a.leaveForm());
        (existing == null ? phone : portal).requestFocus();
    }

    static void m3uForm(MainActivity a, JSONObject existing) {
        a.mode = "login";
        a.shell(existing == null ? "ADD M3U PLAYLIST" : "EDIT PLAYLIST");
        LinearLayout form = column(a);
        form.setPadding(a.dp(80), a.dp(4), a.dp(80), 0);
        LinearLayout phoneSlot = phoneSlot(a, form);
        EditText title = a.field(form, "Playlist name (e.g. Free channels)", existing == null ? "" : existing.optString("title"));
        EditText url = a.field(form, "M3U / M3U8 link (http://…)", existing == null ? "" : existing.optString("url"));
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText epg = a.field(form, "TV guide (XMLTV) link, optional: leave empty to use the playlist's own", existing == null ? "" : existing.optString("epg"));
        note(a, form, "M3U playlists give you Live TV, grouped the way the playlist groups them.");
        final boolean[] fromPhone = {false};
        TextView save = a.button("Save & load", form, () -> {
            String link = url.getText().toString().trim();
            if (!(link.startsWith("http://") || link.startsWith("https://"))) { alert(a, "Enter a link that starts with http:// or https://."); return; }
            String[] xt = M3u.xtreamLogin(link);
            if (xt != null && existing == null) {
                new Dialogs.Builder(a).setTitle("This is an Xtream Codes link")
                        .setMessage("Adding it as Xtream Codes also gives you Movies, Series and the provider's TV guide.")
                        .setPositiveButton("Add as Xtream", (d, w) -> xtreamForm(a, null, xt))
                        .setNegativeButton("Keep as M3U", (d, w) -> loadM3u(a, existing, title.getText().toString().trim(), link, epg.getText().toString().trim(), fromPhone[0]))
                        .show();
                return;
            }
            loadM3u(a, existing, title.getText().toString().trim(), link, epg.getText().toString().trim(), fromPhone[0]);
        });
        TextView phone = a.button("📱  Type it on your phone", phoneSlot, () -> PhoneEntry.open(a, "M3U playlist", "",
                new PhoneEntry.Field[]{
                        new PhoneEntry.Field("title", "Playlist name (e.g. Free channels)", title.getText().toString(), "text"),
                        new PhoneEntry.Field("url", "M3U / M3U8 link (http://…)", url.getText().toString(), "url"),
                        new PhoneEntry.Field("epg", "TV guide (XMLTV) link, optional", epg.getText().toString(), "url")},
                v -> {
                    fillFromPhone(title, v.get("title"));
                    fillFromPhone(url, v.get("url"));
                    fillFromPhone(epg, v.get("epg"));
                    fromPhone[0] = true;
                    filledFromPhone(a, save);
                }));
        a.button("Cancel", form, () -> a.leaveForm());
        (existing == null ? phone : url).requestFocus();
    }

    private static void loadM3u(MainActivity a, JSONObject existing, String name, String link, String epg, boolean fromPhone) {
        a.status.setText("Downloading playlist…");
        Toast.makeText(a, "Downloading playlist…", Toast.LENGTH_SHORT).show();
        final int gen = a.screenGeneration;
        new Thread(() -> {
            M3u.Playlist m = null;
            try { m = a.library.downloadM3u(link); } catch (Exception ignored) { }
            final M3u.Playlist loaded = m;
            a.runOnUiThread(() -> {
                if (a.isFinishing() || a.isDestroyed() || gen != a.screenGeneration) return;
                if (loaded == null || loaded.channels.isEmpty()) {
                    a.status.setText("");
                    alert(a, loaded == null ? "Couldn't download a playlist from that link. Check it and your network." : "That playlist has no channels.");
                    return;
                }
                JSONObject p = existing != null ? existing : Library.newPlaylist(Library.M3U);
                try {
                    p.put("title", name.isEmpty() ? hostOf(link) : name).put("url", link).put("epg", epg).put("count", loaded.channels.size());
                } catch (JSONException ignored) { }
                a.library.put(p);
                a.switchPlaylist(p);
                Toast.makeText(a, loaded.channels.size() + " channels in " + loaded.groups.size() + " groups", Toast.LENGTH_LONG).show();
                AutoRefresh.added(a, p, fromPhone ? () -> afterPhoneAdd(a, p) : a::firstScreen);
            });
        }).start();
    }

    /** An empty row at the top of a form, filled in later with the "Type it on your phone" button. */
    private static LinearLayout phoneSlot(MainActivity a, LinearLayout form) {
        LinearLayout slot = new LinearLayout(a);
        slot.setOrientation(LinearLayout.VERTICAL);
        form.addView(slot, new LinearLayout.LayoutParams(-1, -2));
        return slot;
    }

    /** A value sent from the phone; an empty one leaves what is already typed on the TV. */
    private static void fillFromPhone(EditText field, String value) {
        if (value != null && !value.trim().isEmpty()) field.setText(field.getInputType() == (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD) ? value : value.trim());
    }

    /** Saves and loads right away; if something is missing or the login fails, the form stays open to fix it. */
    private static void filledFromPhone(MainActivity a, TextView save) {
        save.requestFocus();
        Toast.makeText(a, "Got it from your phone. Saving and loading…", Toast.LENGTH_SHORT).show();
        save.performClick();
    }

    // ------------------------------------------------------------------ HDHomeRun tuners

    /**
     * Add or edit an HDHomeRun tuner. The address starts as hdhomerun.local (the name every tuner answers to
     * on a home network); "Find tuners" searches the network, and any IP address can be typed instead.
     */
    static void hdhrForm(MainActivity a, JSONObject existing) {
        a.mode = "hdhr";
        a.shell(existing == null ? "ADD HDHOMERUN TUNER" : "EDIT TUNER");
        LinearLayout form = column(a);
        form.setPadding(a.dp(80), a.dp(4), a.dp(80), 0);
        EditText title = a.field(form, "Name (shows in Live TV)", existing == null ? Antenna.DEFAULT_NAME : Antenna.nameOf(existing));
        String addr = existing == null ? Hdhr.DEFAULT_HOST : hostAndPort(Hdhr.baseOfLineup(existing.optString("url")));
        EditText host = a.field(form, "Tuner address: hdhomerun.local or its IP, e.g. 192.168.1.50", addr);
        host.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText epg = a.field(form, "TV guide (XMLTV) link, optional: leave empty to use the HDHomeRun guide", existing == null ? "" : existing.optString("epg"));
        if (Brand.OTA) note(a, form, "WygOTA needs an HDHomeRun or comparable network TV tuner, connected to an antenna and working on the same network as this device. It has no channels without one.");
        note(a, form, "Channels come from the tuner's lineup (the same list as http://hdhomerun.local/lineup.html), grouped by channel number. "
                + "The TV guide comes from SiliconDust's free HDHomeRun guide. If hdhomerun.local isn't found, press Find tuners or type the tuner's IP address "
                + "(shown in your router, or at my.hdhomerun.com).");
        TextView connect = a.button("Save & load channels", form, () -> connectTuner(a, existing, title.getText().toString().trim(), host.getText().toString(), epg.getText().toString().trim()));
        a.button("⌕  Find tuners on my network", form, () -> findTuners(a, existing, title, host, epg));
        a.button("Cancel", form, () -> { if (!a.library.isEmpty()) backToTuners(a); else if (Brand.OTA) a.finish(); else setup(a); });
        (existing == null ? connect : host).requestFocus();
    }

    /** Settings > HDHomeRun antenna TV once a tuner is added: pick a tuner, or add another. */
    private static void tunerList(MainActivity a) {
        java.util.List<JSONObject> tuners = hdhrTuners(a);
        String[] names = new String[tuners.size() + 1];
        for (int i = 0; i < tuners.size(); i++) names[i] = Antenna.nameOf(tuners.get(i)) + (a.library.isOn(tuners.get(i)) ? "" : "  (off)") + "  •  " + describe(tuners.get(i));
        names[tuners.size()] = "+  Add another tuner";
        new Dialogs.Builder(a).setTitle("HDHomeRun antenna TV").setItems(names, (d, w) -> {
            if (w == tuners.size()) hdhrForm(a, null); else tunerActions(a, tuners.get(w));
        }).setNegativeButton("Close", null).show();
    }

    private static void tunerActions(MainActivity a, JSONObject t) {
        new Dialogs.Builder(a).setTitle(Antenna.nameOf(t)).setItems(new String[]{"Manage channels (hide or show)", "Edit name or address", "Refresh channels (after a channel scan)", "Remove"}, (d, w) -> {
            if (w == 0) Manage.antennaChannels(a, t, () -> backToTuners(a));
            else if (w == 1) hdhrForm(a, t);
            else if (w == 2) refresh(a, t);
            else new Dialogs.Builder(a).setTitle("Remove “" + Antenna.nameOf(t) + "”?")
                        .setMessage(Antenna.nameOf(t) + " disappears from Live TV. Its favorites stay saved, so they come back if you add the same tuner again.")
                        .setPositiveButton("Remove", (d2, w2) -> {
                            a.library.remove(t.optString("id"));
                            a.forgetPlaylistData();
                            if (a.library.isEmpty()) setup(a); else backToTuners(a);
                        }).setNegativeButton("Cancel", null).show();
        }).show();
    }

    /** "http://192.168.1.50:80" → "192.168.1.50", "http://x:5004" → "x:5004". */
    static String hostAndPort(String base) {
        try {
            URI u = new URI(base);
            if (u.getHost() == null) return base;
            return u.getPort() < 0 || u.getPort() == 80 ? u.getHost() : u.getHost() + ":" + u.getPort();
        } catch (Exception e) {
            return base;
        }
    }

    private static void findTuners(MainActivity a, JSONObject existing, EditText title, EditText host, EditText epg) {
        a.status.setText("Looking for HDHomeRun tuners…");
        Toast.makeText(a, "Looking for HDHomeRun tuners…", Toast.LENGTH_SHORT).show();
        final int gen = a.screenGeneration;
        new Thread(() -> {
            java.util.List<Hdhr.Device> found = Hdhr.discoverAll();
            a.runOnUiThread(() -> {
                if (a.isFinishing() || a.isDestroyed() || gen != a.screenGeneration) return;
                a.status.setText("");
                if (found.isEmpty()) {
                    alert(a, "No HDHomeRun tuner answered. Check that it's powered on and on the same network as this device, then type its IP address instead.");
                    return;
                }
                String[] names = new String[found.size()];
                for (int i = 0; i < names.length; i++) names[i] = found.get(i).summary();
                new Dialogs.Builder(a).setTitle(found.size() == 1 ? "Found 1 tuner" : "Found " + found.size() + " tuners").setItems(names, (d, w) -> {
                    Hdhr.Device dev = found.get(w);
                    host.setText(hostAndPort(dev.base));
                    if (title.getText().toString().trim().isEmpty() && !dev.name.isEmpty()) title.setText(dev.name);
                    connectTuner(a, existing, title.getText().toString().trim(), hostAndPort(dev.base), epg.getText().toString().trim());
                }).setNegativeButton("Cancel", null).show();
            });
        }).start();
    }

    /** Reads the tuner's discover.json and lineup, then saves it as a playlist and opens Home. */
    private static void connectTuner(MainActivity a, JSONObject existing, String name, String address, String epg) {
        String base = Hdhr.baseFromInput(address);
        if (base.isEmpty()) { alert(a, "Enter the tuner's address, like hdhomerun.local or 192.168.1.50."); return; }
        a.status.setText("Connecting to the tuner…");
        Toast.makeText(a, "Connecting to " + hostAndPort(base) + "…", Toast.LENGTH_SHORT).show();
        final int gen = a.screenGeneration;
        new Thread(() -> {
            Hdhr.Device dev = null;
            M3u.Playlist m = null;
            String problem = null;
            try { dev = Hdhr.describe(base); } catch (Exception e) {
                problem = "No HDHomeRun tuner answered at " + hostAndPort(base) + ". Check the address, or press Find tuners."
                        + (base.contains(".local") ? " Some devices can't look up hdhomerun.local: use the tuner's IP address instead." : "");
            }
            if (dev != null) {
                try { m = a.library.downloadM3u(dev.lineupUrl); } catch (Exception e) { problem = "The tuner answered but its channel list couldn't be read."; }
                if (m != null && m.channels.isEmpty()) problem = "The tuner has no channels yet. Run a channel scan in the HDHomeRun app or at " + hostAndPort(dev.base) + ", then try again.";
            }
            final Hdhr.Device device = dev;
            final M3u.Playlist loaded = m;
            final String error = problem;
            a.runOnUiThread(() -> {
                if (a.isFinishing() || a.isDestroyed() || gen != a.screenGeneration) return;
                a.status.setText("");
                if (error != null) { alert(a, error); return; }
                JSONObject p = existing != null ? existing : Library.newPlaylist(Library.M3U);
                if (existing != null && !existing.optString("url").equals(device.lineupUrl)) {
                    // A new address gives new channel links: drop the old cached copy.
                    a.library.m3uFile(existing.optString("url")).delete();
                }
                try {
                    p.put("title", name.isEmpty() ? Antenna.DEFAULT_NAME : name)
                            .put("url", device.lineupUrl).put("epg", epg).put("count", loaded.channels.size())
                            .put("hdhr", true).put("device_id", device.id).put("model", device.model).put("tuners", device.tuners);
                } catch (JSONException ignored) { }
                boolean first = a.library.isEmpty();
                a.library.put(p);
                if (first || p.optString("id").equals(a.library.activeId())) a.switchPlaylist(p);
                Toast.makeText(a, loaded.channels.size() + " antenna channels added. Find them in Live TV under " + p.optString("title") + ".", Toast.LENGTH_LONG).show();
                if (first) a.firstScreen(); else backToTuners(a);
            });
        }).start();
    }

    /** Saved HDHomeRun tuners. */
    private static java.util.List<JSONObject> hdhrTuners(MainActivity a) { return Antenna.allTuners(a); }

    // ------------------------------------------------------------------ settings

    /**
     * Settings is four groups on the top page (plus an "Update playlists and guides now" row); each group opens its own
     * page. Subtitles is a page inside Manage player and Appearance a page inside Manage app. "" = the top page.
     */
    static final String GROUP_PLAYLISTS = "playlists", GROUP_GUIDES = "guides", GROUP_PLAYER = "player", GROUP_SUBTITLES = "subtitles", GROUP_APPEARANCE = "appearance", GROUP_BACKUP = "backup";
    static final String[] GROUPS = {GROUP_PLAYLISTS, GROUP_GUIDES, GROUP_PLAYER, GROUP_BACKUP};
    static String settingsGroup = "";

    /** The group page a sub-page (Subtitles, Appearance) sits in, or "" for a top-level group. */
    static String parentGroup(String group) {
        if (GROUP_SUBTITLES.equals(group)) return GROUP_PLAYER;
        if (GROUP_APPEARANCE.equals(group)) return GROUP_BACKUP;
        return "";
    }

    /** Row of the sub-page entry (Subtitles / Appearance) on its parent page, so Back lands on it. */
    private static int subEntryRow;

    /** Opens Settings from Home or the side menu: the top page listing the groups; OK on one opens its page. */
    static void settings(MainActivity a) { settingsTop(a); }

    /** "All settings" in the group column: the top page that lists the five groups as big rows. */
    static void settingsTop(MainActivity a) { settingsGroup = ""; settings(a, 0); }

    /**
     * Back (or Left at the edge) on a Settings group page: up to the top Settings page, on this group's row; from the
     * top page, out of Settings.
     */
    static boolean settingsBack(MainActivity a) {
        if (settingsGroup.isEmpty()) return false;
        String parent = parentGroup(settingsGroup);
        if (!parent.isEmpty()) {
            settingsGroup = parent;
            settings(a, subEntryRow);
            return true;
        }
        int row = java.util.Arrays.asList(GROUPS).indexOf(settingsGroup);
        settingsGroup = "";
        settings(a, Math.max(0, row));
        return true;
    }

    /** Opens one Settings group page. */
    static void settingsGroup(MainActivity a, String group) { settingsGroup = group; settings(a, 0); }

    /** Draws the current Settings page (top or a group) and focuses row {@code focusIndex}. */
    static void settings(MainActivity a, int focusIndex) {
        a.mode = "settings";
        String g = settingsGroup;
        String parent = parentGroup(g);
        a.shell(g.isEmpty() ? "SETTINGS" : "SETTINGS  •  " + (parent.isEmpty() ? "" : groupTitle(parent).toUpperCase(java.util.Locale.ROOT) + "  •  ")
                + groupTitle(g).toUpperCase(java.util.Locale.ROOT));
        // A group's page fills the screen (no column of the other groups); Back returns to the top Settings page.
        TreeMenu.clear();
        LinearLayout list = column(a);
        boolean m3u = a.library.activeIsM3u();
        JSONObject active = a.library.find(a.library.activeId());
        boolean liveOnly = a.liveOnly();
        if (g.isEmpty()) {
            row(a, list, groupIcon(GROUP_PLAYLISTS) + "  " + groupTitle(GROUP_PLAYLISTS), "playlists, HDHomeRun, manage categories, hide and show channels, channel groups, automatic updates", () -> settingsGroup(a, GROUP_PLAYLISTS));
            int extras = a.library.extras.urls().size();
            row(a, list, groupIcon(GROUP_GUIDES) + "  " + groupTitle(GROUP_GUIDES), "TV guide link for each playlist, extra XMLTV guides, free guides by country, which guide wins"
                    + (extras == 0 ? "" : "  •  " + extras + (extras == 1 ? " extra guide" : " extra guides")), () -> settingsGroup(a, GROUP_GUIDES));
            row(a, list, groupIcon(GROUP_PLAYER) + "  " + groupTitle(GROUP_PLAYER), "WygTV player or version 2, live stream format, buffer, video decoder, watched series, play next, subtitles and closed captions", () -> settingsGroup(a, GROUP_PLAYER));
            row(a, list, groupIcon(GROUP_BACKUP) + "  " + groupTitle(GROUP_BACKUP), "appearance (theme, app mode, start-up screen, side menu, guide rows), " + (Brand.STORE ? "back up, restore  •  " : "back up, restore, check for updates  •  ") + Brand.NAME + " " + Updater.installedName(a), () -> settingsGroup(a, GROUP_BACKUP));
            updateNowRow(a, list);
        } else if (g.equals(GROUP_GUIDES)) {
            guideRows(a, list, active, m3u);
        } else if (g.equals(GROUP_PLAYLISTS)) {
            if (!Brand.OTA) row(a, list, "Manage playlists", Manage.playlistSummary(a) + "  •  press OK to add, edit, refresh, delete or turn playlists on and off", () -> { playlistsFromSettings = true; playlists(a); });
            final int onOffRow = list.getChildCount();
            if (!Brand.OTA) row(a, list, "Select Active Playlists", Manage.playlistSummary(a) + "  •  press OK to tick the playlists to use. Unticked ones are skipped in menus, guides, Search and updates",
                    () -> Manage.playlistsOnOff(a, () -> settings(a, onOffRow)));
            java.util.List<JSONObject> tuners = hdhrTuners(a);
            row(a, list, "HDHomeRun antenna TV", tuners.isEmpty()
                    ? "not added  •  press OK to add your tuner. Its channels show in Live TV as " + Antenna.DEFAULT_NAME
                    : (tuners.size() == 1 ? describe(tuners.get(0)) : tuners.size() + " tuners") + "  •  press OK to manage channels, add, edit, refresh or remove",
                    () -> { if (tuners.isEmpty()) hdhrForm(a, null); else tunerList(a); });
            final int freeRow = list.getChildCount();
            if (!Brand.OTA) {
                java.util.List<JSONObject> free = Antenna.freeLists(a, a.library.all());
                row(a, list, "Free TV (IPTV-org)", free.isEmpty()
                        ? "not added  •  press OK to add free channels by country, language or category from iptv-org on GitHub"
                        : (free.size() == 1 ? Antenna.nameOf(free.get(0)) : free.size() + " lists") + "  •  press OK to manage channels or categories, add, refresh or remove",
                        () -> FreeTv.manage(a, () -> settings(a, freeRow)));
            }
            final int catsRow = list.getChildCount();
            row(a, list, "Manage channels", Manage.categorySummary(a) + "  •  press OK to tick the categories to show, playlist by playlist (HDHomeRun tuners: their channels)",
                    () -> Manage.categories(a, () -> settings(a, catsRow)));
            final int groupsRow = list.getChildCount();
            row(a, list, "Channel groups", VirtualCategories.all(a).length() + " in Live TV and the side menu  •  press OK to make a New Channel Group, or pick its channels, rename or delete one", () ->
                    VirtualCategories.manage(a, () -> settings(a, groupsRow)));
            // TV guide links, extra guides and Reload TV guide are on Settings > TV guide (EPG); Update now is on the top page.
            updateRows(a, list);
            final int recentRow = list.getChildCount();
            int recent = a.library.recent().length();
            row(a, list, "Recently watched", recent == 0 ? "empty" : recent + " items  •  press OK to clear", () -> {
                if (a.library.recent().length() == 0) return;
                new Dialogs.Builder(a).setTitle("Clear Recently watched?").setPositiveButton("Clear", (d, w) -> { a.library.clearRecent(); settings(a, recentRow); })
                        .setNegativeButton("Cancel", null).show();
            });
        } else if (g.equals(GROUP_PLAYER)) {
            final int playerRow = list.getChildCount();
            row(a, list, "Player", ExternalPlayer.label(a) + "  •  press OK to choose " + ExternalPlayer.NAME + " or " + ExternalPlayer.NAME_V2, () -> choosePlayer(a, playerRow));
            if (!ExternalPlayer.choice(a.prefs).isEmpty()) {
                final int forRow = list.getChildCount();
                row(a, list, "Use " + ExternalPlayer.NAME_V2 + " for", ExternalPlayer.FOR_LABELS[ExternalPlayer.forIndex(ExternalPlayer.forKey(a.prefs))] + "  •  everything else plays in " + ExternalPlayer.NAME, () ->
                        choose(a, "Use " + ExternalPlayer.NAME_V2 + " for", ExternalPlayer.FOR_LABELS, ExternalPlayer.forIndex(ExternalPlayer.forKey(a.prefs)), i -> {
                            a.prefs.edit().putString(ExternalPlayer.PREF_FOR, ExternalPlayer.FOR_KEYS[i]).apply();
                            settings(a, forRow);
                        }));
            }
            final int formatRow = list.getChildCount();
            if (!m3u) {
                row(a, list, "Live stream format", FORMAT_LABELS[indexOf(FORMAT_KEYS, a.prefs.getString("live_format", "auto"))], () ->
                        choose(a, "Live stream format (try HLS if channels stutter or won't start)", FORMAT_LABELS, indexOf(FORMAT_KEYS, a.prefs.getString("live_format", "auto")), i -> {
                            a.prefs.edit().putString("live_format", FORMAT_KEYS[i]).apply();
                            settings(a, formatRow);
                        }));
            }
            final int bufferRow = list.getChildCount();
            final String bufferKey = a.prefs.getString(Players.PREF_BUFFER, Players.BUFFER_DEFAULT);
            row(a, list, "Buffer", Players.BUFFER_LABELS[Math.max(0, indexOf(Players.BUFFER_KEYS, bufferKey))] + "  •  more buffer rides out a shaky connection but takes longer to start a channel", () ->
                    choose(a, "Buffer before playing", Players.BUFFER_LABELS, Math.max(0, indexOf(Players.BUFFER_KEYS, bufferKey)), i -> {
                        a.prefs.edit().putString(Players.PREF_BUFFER, Players.BUFFER_KEYS[i]).apply();
                        settings(a, bufferRow);
                    }));
            final int decoderRow = list.getChildCount();
            final String decoderKey = a.prefs.getString(Players.PREF_DECODER, Players.DECODER_DEFAULT);
            row(a, list, "Video decoder", Players.DECODER_LABELS[Math.max(0, indexOf(Players.DECODER_KEYS, decoderKey))] + "  •  try Software first if a channel freezes, shows green blocks or won't play", () ->
                    choose(a, "Video decoder", Players.DECODER_LABELS, Math.max(0, indexOf(Players.DECODER_KEYS, decoderKey)), i -> {
                        a.prefs.edit().putString(Players.PREF_DECODER, Players.DECODER_KEYS[i]).apply();
                        settings(a, decoderRow);
                    }));
            if (!liveOnly) {
                final int watchedRow = list.getChildCount();
                row(a, list, "Watched series", (Watch.hideWatched(a) ? "Hide" : "Show with ✓") + "  •  series with every episode watched. Mark episodes, seasons or a whole series in its episode list", () -> {
                    a.prefs.edit().putBoolean(Watch.PREF_HIDE_WATCHED, !Watch.hideWatched(a)).apply();
                    settings(a, watchedRow);
                });
                final int skipRow = list.getChildCount();
                row(a, list, "Play next episode", (Watch.skipWatched(a) ? "Skip watched episodes" : "Always the very next episode") + "  •  press OK to switch", () -> {
                    a.prefs.edit().putBoolean(Watch.PREF_SKIP_WATCHED, !Watch.skipWatched(a)).apply();
                    settings(a, skipRow);
                });
            }
            subEntryRow = list.getChildCount();
            row(a, list, groupIcon(GROUP_SUBTITLES) + "  " + groupTitle(GROUP_SUBTITLES), "subtitles and closed captions on or off, language, text size  •  press OK to open", () -> settingsGroup(a, GROUP_SUBTITLES));
        } else if (g.equals(GROUP_SUBTITLES)) {
            final int subsOnRow = list.getChildCount();
            final String[] startLabels = liveOnly ? new String[]{"Off", "On"} : new String[]{"Off", "Live TV only", "Movies and Series only", "Live TV, Movies and Series"};
            boolean onLive = Subtitles.defaultOn(a.prefs, true), onVod = Subtitles.defaultOn(a.prefs, false);
            final int startAt = liveOnly ? (onLive ? 1 : 0) : (onLive ? (onVod ? 3 : 1) : (onVod ? 2 : 0));
            row(a, list, "Subtitles", startLabels[startAt] + "  •  start subtitles and closed captions switched on. CC on the remote, or MENU > Subtitles in the player, turns them on and off any time", () ->
                    choose(a, "Start with subtitles on for", startLabels, startAt, i -> {
                        boolean l = liveOnly ? i == 1 : i == 1 || i == 3, v = liveOnly ? onVod : i == 2 || i == 3;
                        a.prefs.edit().putBoolean(Subtitles.PREF_LIVE, l).putBoolean(Subtitles.PREF_VOD, v).apply();
                        settings(a, subsOnRow);
                    }));
            final int subsLangRow = list.getChildCount();
            row(a, list, "Subtitle language", SubSources.langLabels()[Math.max(0, indexOf(SubSources.LANG_CODES, a.prefs.getString(SubSources.PREF_LANG, "")))] + "  •  picked first when a stream has several" + (liveOnly ? "" : ", and used to find subtitles online"), () ->
                    choose(a, "Subtitle language", SubSources.langLabels(), Math.max(0, indexOf(SubSources.LANG_CODES, a.prefs.getString(SubSources.PREF_LANG, ""))), i -> {
                        a.prefs.edit().putString(SubSources.PREF_LANG, SubSources.LANG_CODES[i]).apply();
                        settings(a, subsLangRow);
                    }));
            final int subsSizeRow = list.getChildCount();
            row(a, list, "Subtitle text size", SubSources.SIZE_LABELS[SubSources.sizeIndex(a.prefs)], () ->
                    choose(a, "Subtitle text size", SubSources.SIZE_LABELS, SubSources.sizeIndex(a.prefs), i -> {
                        a.prefs.edit().putString(SubSources.PREF_SIZE, SubSources.SIZE_KEYS[i]).apply();
                        settings(a, subsSizeRow);
                    }));
            note(a, list, "Nothing to sign up for. " + Brand.NAME + " shows the subtitles a stream already carries: TV closed captions (CC1, CC3, 708), DVB and HLS subtitle tracks, and subtitles inside movies and episodes."
                    + (liveOnly ? "" : " A movie or episode without any can get them free from OpenSubtitles, or from a file or a link: in the player, MENU > Subtitles."));
        } else if (g.equals(GROUP_APPEARANCE)) {
            final int themeRow = list.getChildCount();
            row(a, list, "Theme", Theme.LABELS[Theme.indexOf(a.prefs.getString("theme", Theme.DEFAULT))], () ->
                    choose(a, "Theme", Theme.LABELS, Theme.indexOf(a.prefs.getString("theme", Theme.DEFAULT)), i -> {
                        a.prefs.edit().putString("theme", Theme.KEYS[i]).apply();
                        a.applyTheme();
                        settings(a, themeRow);
                    }));
            final int modeRow = list.getChildCount();
            if (!Brand.OTA) row(a, list, "App mode", liveOnly ? "Live TV only  •  opens on the TV guide; press OK for the full app" : "Full  •  press OK for Live TV only (opens on the TV guide, hides Movies and Series)", () -> {
                a.prefs.edit().putBoolean("live_only", !a.liveOnly()).apply();
                Toast.makeText(a, a.liveOnly() ? "Live TV only. Settings stays in the side menu to switch back." : "Full app is back.", Toast.LENGTH_LONG).show();
                settings(a, modeRow);
            });
            final int startRow = list.getChildCount();
            final String[] startKeys = liveOnly ? START_KEYS_LIVE : START_KEYS, startLabels = liveOnly ? START_LABELS_LIVE : START_LABELS;
            row(a, list, "Open at start-up", startLabels[indexOf(startKeys, a.prefs.getString("start_screen", "home"))], () ->
                    choose(a, "Open at start-up", startLabels, indexOf(startKeys, a.prefs.getString("start_screen", "home")), i -> {
                        a.prefs.edit().putString("start_screen", startKeys[i]).apply();
                        settings(a, startRow);
                    }));
            if (!liveOnly) {
                final int homeRow = list.getChildCount();
                row(a, list, "Main screen", Showcase.LABELS[Showcase.on(a.prefs) ? 0 : 1] + "  •  press OK to choose", () ->
                        choose(a, "Main screen", Showcase.LABELS, Showcase.on(a.prefs) ? 0 : 1, i -> {
                            a.prefs.edit().putString(Showcase.PREF, i == 0 ? "showcase" : "classic").apply();
                            settings(a, homeRow);
                        }));
            }
            final int orderRow = list.getChildCount();
            row(a, list, "Side menu order", "press OK to move side menu items up and down", () -> MenuOrder.edit(a, () -> settings(a, orderRow)));
            if (!liveOnly) {
                final int exitRow = list.getChildCount();
                row(a, list, "Exit button on Home", (MenuOrder.homeExit(a.prefs) ? "On" : "Off") + "  •  a small Exit at the bottom of the Home screen. The side menu always has one. Press OK to switch", () -> {
                    a.prefs.edit().putBoolean(MenuOrder.PREF_HOME_EXIT, !MenuOrder.homeExit(a.prefs)).apply();
                    settings(a, exitRow);
                });
            }
            final int guideRowsRow = list.getChildCount();
            final String[] guideRows = {"3", "4", "5"};
            row(a, list, "Live TV guide rows", a.prefs.getInt("guide_rows", 4) + " channels  •  more rows make the preview smaller", () ->
                    choose(a, "Channel rows in the Live TV guide", new String[]{"3 rows", "4 rows", "5 rows"}, indexOf(guideRows, String.valueOf(a.prefs.getInt("guide_rows", 4))), i -> {
                        a.prefs.edit().putInt("guide_rows", 3 + i).apply();
                        settings(a, guideRowsRow);
                    }));
            final int orderChRow = list.getChildCount();
            row(a, list, "Channel order", ChannelOrder.label(a.prefs) + "  •  how channels line up in the TV guide, Live TV and CH+/CH-", () ->
                    choose(a, "Channel order in the guides", ChannelOrder.LABELS, ChannelOrder.index(ChannelOrder.key(a.prefs)), i -> {
                        a.prefs.edit().putString(ChannelOrder.PREF, ChannelOrder.KEYS[i]).apply();
                        settings(a, orderChRow);
                    }));
            final int previewRow = list.getChildCount();
            row(a, list, "Live preview switches", PreviewDelay.label(a.prefs) + "  •  Live preview guide change delay", () ->
                    choose(a, "Change the live preview", PreviewDelay.LABELS, Menus.indexOf(PreviewDelay.KEYS, PreviewDelay.key(a.prefs)), i -> {
                        a.prefs.edit().putString(PreviewDelay.PREF, PreviewDelay.KEYS[i]).apply();
                        settings(a, previewRow);
                    }));
            final int tmdbRow = list.getChildCount();
            if (!Brand.OTA) keyRow(a, list, "Movie & series info (TMDb)", Tmdb.PREF_KEY, Tmdb.builtInKey(), "TMDb", "posters, plots, cast and ratings", tmdbRow);
            final int omdbRow = list.getChildCount();
            if (!Brand.OTA) keyRow(a, list, "IMDb ratings (OMDb)", Omdb.PREF_KEY, Omdb.builtInKey(), "OMDb", "IMDb, Rotten Tomatoes and Metacritic ratings, plus plots and cast", omdbRow);
        } else {
            // Check for updates comes first on Manage app (the Galaxy Store / Play builds update through the store, so they have no update rows).
            if (!Brand.STORE) row(a, list, "Check for updates", Brand.NAME + " " + Updater.installedName(a) + "  •  press OK to look for a newer version and install it over this one", () -> Updater.check(a, true));
            subEntryRow = list.getChildCount();
            row(a, list, groupIcon(GROUP_APPEARANCE) + "  " + groupTitle(GROUP_APPEARANCE), "theme, app mode, main screen, start-up screen, side menu order, Exit button, guide rows, channel order, live preview, movie and series info, IMDb ratings  •  press OK to open", () -> settingsGroup(a, GROUP_APPEARANCE));
            final int localRow = list.getChildCount();
            row(a, list, "💾  Local backups", Backup.localStatus(a), () -> Backup.localMenu(a, () -> settings(a, localRow)));
            final int onlineRow = list.getChildCount();
            row(a, list, "☁  Online backup", OnlineBackup.status(a), () -> OnlineBackup.open(a, () -> settings(a, onlineRow)));
            if (!Brand.STORE) {
                final int autoRow = list.getChildCount();
                boolean auto = a.prefs.getBoolean(Updater.PREF_AUTO, true);
                row(a, list, "Look for updates at start-up", auto ? "On  •  offers new versions when " + Brand.NAME + " opens" : "Off", () -> {
                    a.prefs.edit().putBoolean(Updater.PREF_AUTO, !a.prefs.getBoolean(Updater.PREF_AUTO, true)).apply();
                    settings(a, autoRow);
                });
            }
            final int returnRow = list.getChildCount();
            row(a, list, "When you come back to the app", ReturnTo.label(a) + "  •  what shows after you leave " + Brand.NAME + " (Home button, another app) and come back", () ->
                    choose(a, "When you come back to the app", ReturnTo.LABELS, indexOf(ReturnTo.KEYS, a.prefs.getString(ReturnTo.PREF, "stay")), i -> {
                        a.prefs.edit().putString(ReturnTo.PREF, ReturnTo.KEYS[i]).apply();
                        settings(a, returnRow);
                    }));
            if (Support.shown()) row(a, list, "☕  Support " + Brand.NAME, "send a tip with PayPal  •  shows a QR code to scan with your phone", () -> Support.open(a));
            String version = Updater.installedName(a);
            final String about = Brand.NAME + " " + version + (Brand.OTA ? "  •  free antenna TV from your HDHomeRun tuner" : " for Android TV");
            row(a, list, "About", about + "  •  made by Wyglaf", () -> aboutDialog(a, about));
        }
        int i = Math.max(0, Math.min(focusIndex, list.getChildCount() - 1));
        list.getChildAt(i).requestFocus();
    }

    /** Icon shown for each Settings group, on the top page and in the collapsed tree column. */
    static String groupIcon(String group) {
        switch (group) {
            case GROUP_PLAYLISTS: return "▤";
            case GROUP_GUIDES: return "▦";
            case GROUP_PLAYER: return "▶";
            case GROUP_SUBTITLES: return "💬";
            case GROUP_APPEARANCE: return "◐";
            default: return "⟳";
        }
    }

    /** True while the Playlists page was opened from Settings > Manage playlists (Back returns there). */
    static boolean playlistsFromSettings;

    /** Back on the Playlists page: to Settings > Manage playlists when it was opened from there. */
    static boolean playlistsBack(MainActivity a) {
        if (!playlistsFromSettings) return false;
        playlistsFromSettings = false;
        settingsGroup(a, GROUP_PLAYLISTS);
        return true;
    }

    /** Back to Settings > Manage playlists, on the HDHomeRun row (after a tuner form or change). */
    static void backToTuners(MainActivity a) { settingsGroup = GROUP_PLAYLISTS; settings(a, 2); }

    static String groupTitle(String group) {
        switch (group) {
            case GROUP_PLAYLISTS: return "Manage playlists";
            case GROUP_GUIDES: return "TV guide (EPG)";
            case GROUP_PLAYER: return "Manage player";
            case GROUP_SUBTITLES: return "Subtitles";
            case GROUP_APPEARANCE: return "Appearance";
            default: return "Manage app";
        }
    }

    private static void keyRow(MainActivity a, LinearLayout list, String name, String pref, String builtIn, String service, String what, int row) {
        String mine = a.saved(pref).trim();
        row(a, list, name, !mine.isEmpty() ? "On  •  your " + service + " key …" + mine.substring(Math.max(0, mine.length() - 4)) + "  •  press OK to change or remove it"
                : !builtIn.isEmpty() ? "On  •  built-in key  •  press OK to use your own"
                : "Off  •  press OK to add a free " + service + " API key for " + what, () -> apiKey(a, row, pref, service));
    }

    /** Settings → TMDb / OMDb: type, test and save an API key. */
    private static void apiKey(MainActivity a, int focusRow, String pref, String service) {
        boolean tmdb = service.equals("TMDb");
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(a.dp(20), a.dp(8), a.dp(20), 0);
        TextView help = a.label(tmdb
                ? "Get a free key at themoviedb.org → Settings → API, then type the \"API Key\" here. Movie and series pages then show TMDb posters, plots, cast, ratings and age ratings."
                : "Get a free key at omdbapi.com → API Key (the free plan allows 1,000 lookups a day; WygTV saves each answer for two weeks). Movie and series pages then show IMDb, Rotten Tomatoes and Metacritic ratings.", 15);
        help.setTextColor(Theme.MUTED);
        box.addView(help, new LinearLayout.LayoutParams(-1, -2));
        EditText field = new EditText(a);
        field.setSingleLine(true);
        field.setHint(service + " API key");
        field.setText(a.saved(pref));
        field.setTextColor(Theme.TEXT);
        field.setHintTextColor(Theme.HINT);
        box.addView(field, new LinearLayout.LayoutParams(-1, -2));
        new Dialogs.Builder(a).setTitle(service + " API key").setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    String key = field.getText().toString().replaceAll("\\s+", "");
                    a.prefs.edit().putString(pref, key).apply();
                    settings(a, focusRow);
                    if (key.isEmpty()) return;
                    Toast.makeText(a, "Checking the key with " + service + "…", Toast.LENGTH_SHORT).show();
                    new Thread(() -> {
                        boolean ok = tmdb ? Tmdb.works(key) : Omdb.works(key);
                        a.runOnUiThread(() -> Toast.makeText(a, ok ? service + " key works. Open any movie or series to see its details." : service + " didn't accept that key (or there's no connection). Check it and try again.", Toast.LENGTH_LONG).show());
                    }).start();
                })
                .setNeutralButton("Remove", (d, w) -> { a.prefs.edit().remove(pref).apply(); settings(a, focusRow); })
                .setNegativeButton("Cancel", null).show();
        field.requestFocus();
    }

    private static EditText keyField(MainActivity a, LinearLayout box, String hint, String value) {
        EditText field = new EditText(a);
        field.setSingleLine(true);
        field.setHint(hint);
        field.setText(value);
        field.setTextColor(Theme.TEXT);
        field.setHintTextColor(Theme.HINT);
        box.addView(field, new LinearLayout.LayoutParams(-1, -2));
        return field;
    }

    private static void guideSource(MainActivity a, JSONObject active, Runnable after) {
        if (active == null) return;
        EditText input = new EditText(a);
        input.setSingleLine(true);
        input.setHint("http://…/guide.xml or .xml.gz");
        input.setText(active.optString("epg"));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        boolean m3u = Library.M3U.equals(active.optString("type"));
        new Dialogs.Builder(a).setTitle("TV guide (XMLTV) link for this playlist")
                .setMessage(m3u ? "Leave empty to use the guide the playlist names, if it has one." : "Leave empty to use the provider's own guide.")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    String link = input.getText().toString().trim();
                    if (!link.isEmpty() && !(link.startsWith("http://") || link.startsWith("https://"))) { alert(a, "Enter a link that starts with http:// or https://."); return; }
                    setGuide(a, active, link, after);
                })
                .setNeutralButton("Use default", (d, w) -> setGuide(a, active, "", after))
                .setNegativeButton("Cancel", null).show();
    }

    private static void setGuide(MainActivity a, JSONObject p, String link, Runnable after) {
        try { p.put("epg", link); } catch (JSONException ignored) { }
        a.library.put(p);
        if (p.optString("id").equals(a.library.activeId())) a.library.activate(p);
        new Thread(a.library::dropGuide).start();
        after.run();
    }

    /** Settings top page: "Update playlists and guides now" (downloads every switched-on playlist and guide again). */
    private static void updateNowRow(MainActivity a, LinearLayout list) {
        final int nowRow = list.getChildCount();
        row(a, list, "↻  Update playlists and guides now", AutoRefresh.summary(a), () -> {
            if (AutoRefresh.running()) { Toast.makeText(a, "Already updating. The status line at the bottom shows how it's going.", Toast.LENGTH_LONG).show(); return; }
            boolean wait = AutoRefresh.waits(a.prefs);
            AutoRefresh.updateAll(a, wait ? () -> settings(a, nowRow) : null);
            if (!wait) settings(a, nowRow);
        });
    }

    /**
     * Settings > TV guide (EPG): one row per playlist or tuner for its guide link, extra XMLTV guides (with free guides
     * by country and which guide wins) and Reload TV guide for the active playlist.
     */
    private static void guideRows(MainActivity a, LinearLayout list, JSONObject active, boolean m3u) {
        JSONArray all = a.library.all();
        for (int i = 0; i < all.length(); i++) {
            JSONObject p = all.optJSONObject(i);
            if (p == null || Library.isFree(p)) continue;
            String link = p.optString("epg");
            String own = Library.isHdhr(p) ? "the HDHomeRun guide" : Library.M3U.equals(p.optString("type")) ? "the guide the playlist names" : "the provider's own guide";
            final int row = list.getChildCount();
            row(a, list, "▦  " + (Library.isHdhr(p) ? Antenna.nameOf(p) : p.optString("title", "Playlist")) + (a.library.isOn(p) ? "" : "   (off)"),
                    (link.isEmpty() ? "Uses " + own : "Own guide link  •  " + hostOf(link)) + "  •  press OK to set or change its TV guide (XMLTV) link",
                    () -> guideSource(a, p, () -> settings(a, row)));
        }
        final int extraRow = list.getChildCount();
        int extraCount = a.library.extras.urls().size();
        row(a, list, "Extra TV guides (XMLTV)", extraCount == 0
                ? "none  •  press OK to add guide links or a free guide by country, to fill in channels with no program info"
                : extraCount + (extraCount == 1 ? " link" : " links") + "  •  " + (a.library.extras.first() ? "used first, the playlist's guide fills the rest" : "fill in channels the playlist's guide leaves empty") + "  •  press OK to add, reload, reorder or remove",
                () -> extraGuides(a, () -> settings(a, extraRow)));
        String custom = a.saved("epg_url");
        final int reloadRow = list.getChildCount();
        if ((!custom.isEmpty() || m3u) && active != null) row(a, list, "Reload TV guide", "download this playlist and its guide again now", () ->
                AutoRefresh.updateOne(a, active, () -> settings(a, reloadRow)));
    }

    /** Settings > Manage playlists: how often to update, loading new playlists and guides, wait or background. */
    private static void updateRows(MainActivity a, LinearLayout list) {
        final int everyRow = list.getChildCount();
        int every = indexOf(AutoRefresh.EVERY_KEYS, AutoRefresh.every(a.prefs));
        row(a, list, "Automatic updates", AutoRefresh.EVERY_LABELS[every] + "  •  downloads every playlist and TV guide again, so channels and programs stay current", () ->
                choose(a, "Update playlists and TV guides", AutoRefresh.EVERY_LABELS, every, i -> {
                    a.prefs.edit().putString(AutoRefresh.PREF_EVERY, AutoRefresh.EVERY_KEYS[i]).apply();
                    settings(a, everyRow);
                }));
        final int addRow = list.getChildCount();
        boolean onAdd = AutoRefresh.onAdd(a.prefs);
        row(a, list, "New playlists and guides", (onAdd ? "Load right away" : "Load the first time they're opened") + "  •  press OK to switch", () -> {
            a.prefs.edit().putBoolean(AutoRefresh.PREF_ON_ADD, !AutoRefresh.onAdd(a.prefs)).apply();
            settings(a, addRow);
        });
        final int styleRow = list.getChildCount();
        int style = AutoRefresh.waits(a.prefs) ? 1 : 0;
        row(a, list, "While updating", AutoRefresh.STYLE_LABELS[style] + "  •  the status line at the bottom always shows progress, the last update and any problem", () ->
                choose(a, "While playlists and guides update", AutoRefresh.STYLE_LABELS, style, i -> {
                    a.prefs.edit().putString(AutoRefresh.PREF_STYLE, AutoRefresh.STYLE_KEYS[i]).apply();
                    settings(a, styleRow);
                }));
    }

    /**
     * Settings → Manage player → Player: two choices, "WygTV player" (WygTV's own player, the default) and
     * "WygTV player version 2" (plays in a video app on the TV such as VLC or MX Player: the one already
     * saved if it's still installed, otherwise the best one found).
     */
    private static void choosePlayer(MainActivity a, int focusRow) {
        String current = ExternalPlayer.choice(a.prefs);
        String v2 = !current.isEmpty() && !ExternalPlayer.ASK.equals(current) && isInstalled(a, current) ? current : ExternalPlayer.pick(a);
        String[] labels = {ExternalPlayer.NAME + " (default)",
                ExternalPlayer.NAME_V2 + (v2 == null ? "  (install VLC or MX Player from the store first)" : "  (plays in " + ExternalPlayer.appName(a, v2) + ")")};
        choose(a, "Play videos with", labels, current.isEmpty() ? 0 : 1, i -> {
            if (i == 1 && v2 == null) { alert(a, ExternalPlayer.NAME_V2 + " plays videos in a video app such as VLC or MX Player, and none is installed on this device. Install one from the store, then choose it again."); return; }
            a.prefs.edit().putString(ExternalPlayer.PREF, i == 0 ? "" : v2).apply();
            settings(a, focusRow);
        });
    }

    private static boolean isInstalled(MainActivity a, String pkg) {
        for (android.content.pm.ResolveInfo r : ExternalPlayer.apps(a)) if (pkg.equals(r.activityInfo.packageName)) return true;
        return false;
    }

    // ------------------------------------------------------------------ extra (supplemental) TV guides

    /** Free XMLTV guides by country (epg.pw), offered when adding a link. */
    static final String[] FREE_GUIDE_LABELS = {"USA", "Canada", "United Kingdom", "Ireland", "Australia", "Mexico", "Spain", "Germany", "France", "Italy", "Portugal", "Brazil", "India"};
    static final String[] FREE_GUIDE_CODES = {"US", "CA", "GB", "IE", "AU", "MX", "ES", "DE", "FR", "IT", "PT", "BR", "IN"};

    static String freeGuideUrl(String code) { return "https://epg.pw/xmltv/epg_" + code + ".xml.gz"; }

    /** Settings → Extra TV guides: the saved links, add, priority. */
    static void extraGuides(MainActivity a, Runnable redraw) {
        java.util.List<String> urls = a.library.extras.urls();
        java.util.List<String> labels = new java.util.ArrayList<>();
        for (String u : urls) {
            String st = a.library.extras.status(u);
            labels.add((labels.size() + 1) + ".  " + hostOf(u) + "  " + tail(u) + (st.isEmpty() ? "" : "   (" + st + ")"));
        }
        final int add = labels.size();
        labels.add("+ Add a guide link");
        labels.add("+ Add a free guide by country");
        final int prio = labels.size();
        labels.add(a.library.extras.first() ? "Order: extra guides first, then the playlist's  (press OK to change)"
                : "Order: the playlist's guide first, extra guides fill the gaps  (press OK to change)");
        new Dialogs.Builder(a).setTitle("Extra TV guides")
                .setItems(labels.toArray(new String[0]), (d, w) -> {
                    if (w < add) extraGuide(a, urls.get(w), redraw);
                    else if (w == add) addExtraGuide(a, redraw);
                    else if (w == add + 1) choose(a, "Free guide for which country?", FREE_GUIDE_LABELS, -1, i -> saveExtraGuide(a, freeGuideUrl(FREE_GUIDE_CODES[i]), redraw));
                    else if (w == prio) {
                        a.prefs.edit().putBoolean(ExtraGuides.PREF_FIRST, !a.library.extras.first()).apply();
                        redraw.run();
                        extraGuides(a, redraw);
                    }
                })
                .setNegativeButton("Close", null).show();
    }

    private static String tail(String url) {
        int slash = url.lastIndexOf('/');
        return slash < 0 || slash == url.length() - 1 ? "" : url.substring(slash + 1);
    }

    private static void addExtraGuide(MainActivity a, Runnable redraw) {
        EditText input = new EditText(a);
        input.setSingleLine(true);
        input.setHint("http://…/guide.xml or .xml.gz");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        new Dialogs.Builder(a).setTitle("Add an extra TV guide")
                .setMessage("An XMLTV link. Channels are matched by their guide id (tvg-id), then by name. It is used for every playlist.")
                .setView(input)
                .setPositiveButton("Add", (d, w) -> {
                    String link = input.getText().toString().trim();
                    if (!(link.startsWith("http://") || link.startsWith("https://"))) { alert(a, "Enter a link that starts with http:// or https://."); return; }
                    saveExtraGuide(a, link, redraw);
                })
                .setNegativeButton("Cancel", null).show();
        input.requestFocus();
    }

    private static void saveExtraGuide(MainActivity a, String link, Runnable redraw) {
        java.util.List<String> urls = a.library.extras.urls();
        if (!urls.contains(link)) urls.add(link);
        ExtraGuides.save(a.prefs, urls);
        AutoRefresh.guideAdded(a, link, redraw, false);
    }

    private static void extraGuide(MainActivity a, String url, Runnable redraw) {
        java.util.List<String> urls = a.library.extras.urls();
        int at = urls.indexOf(url);
        String st = a.library.extras.status(url);
        java.util.List<String> opts = new java.util.ArrayList<>();
        opts.add("Reload now");
        if (at > 0) opts.add("Move up (tried earlier)");
        opts.add("Remove");
        new Dialogs.Builder(a).setTitle(url + (st.isEmpty() ? "" : "  •  " + st))
                .setItems(opts.toArray(new String[0]), (d, w) -> {
                    String o = opts.get(w);
                    if (o.startsWith("Reload")) AutoRefresh.guideAdded(a, url, redraw, true);
                    else if (o.startsWith("Move")) {
                        urls.remove(at);
                        urls.add(at - 1, url);
                        ExtraGuides.save(a.prefs, urls);
                        extraGuides(a, redraw);
                    } else {
                        urls.remove(url);
                        ExtraGuides.save(a.prefs, urls);
                        a.library.extras.drop(url);
                        redraw.run();
                        extraGuides(a, redraw);
                    }
                })
                .setNegativeButton("Close", null).show();
    }

    // ------------------------------------------------------------------ recently watched

    static void recent(MainActivity a) {
        a.mode = "recent";
        a.playerReturn = null;
        a.shell("RECENTLY WATCHED");
        LinearLayout list = column(a);
        JSONArray all = a.library.recent();
        if (all.length() == 0) {
            note(a, list, "Nothing yet. Channels, movies and episodes you watch show up here.");
            a.button("▣  Go to Live TV", list, () -> a.browse("live")).requestFocus();
            return;
        }
        note(a, list, "OK plays it again. Hold OK to remove it from this list.");
        JSONArray live = new JSONArray();
        for (int i = 0; i < all.length(); i++) {
            JSONObject o = all.optJSONObject(i);
            if (o == null || !o.optString("type").equals("live")) continue;
            try { live.put(new JSONObject().put("stream_id", o.optString("id")).put("name", o.optString("title")).put("container_extension", o.optString("ext", "ts"))); }
            catch (JSONException ignored) { }
        }
        long now = System.currentTimeMillis();
        for (int i = 0; i < all.length(); i++) {
            JSONObject o = all.optJSONObject(i);
            if (o == null) continue;
            String type = o.optString("type"), id = o.optString("id"), title = o.optString("title", "Untitled"), ext = o.optString("ext");
            String icon = type.equals("live") ? "▣" : type.equals("vod") ? "▶" : "▤";
            String when = DateUtils.getRelativeTimeSpanString(o.optLong("at", now), now, DateUtils.MINUTE_IN_MILLIS).toString();
            TextView row = a.button(icon + "  " + (type.equals("live") ? (a.isFavorite(type, id) ? "★ " : "") : (a.inMyList(type, id) ? "☰ " : "")) + title + "      " + when, list, () -> {
                if (type.equals("live")) a.zapList = live;
                a.play(type, id, ext.isEmpty() ? (type.equals("live") ? "ts" : "mp4") : ext, title);
            });
            row.setTag(id);
            row.setOnLongClickListener(v -> {
                new Dialogs.Builder(a).setTitle(title).setItems(new String[]{"Remove from this list", "Cancel"}, (d, w) -> {
                    if (w == 0) { a.library.removeRecent(type, id); recent(a); }
                }).show();
                return true;
            });
        }
        a.button("Clear the list", list, () -> new Dialogs.Builder(a).setTitle("Clear Recently watched?")
                .setPositiveButton("Clear", (d, w) -> { a.library.clearRecent(); recent(a); }).setNegativeButton("Cancel", null).show());
        if (!a.focusResume(list)) list.getChildAt(1).requestFocus();
    }

    // ------------------------------------------------------------------ helpers

    static LinearLayout column(MainActivity a) {
        ScrollView sv = new ScrollView(a);
        a.body.addView(sv, new LinearLayout.LayoutParams(0, -1, 1));
        TreeMenu.page(sv);
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(a.dp(40), 0, a.dp(40), 0);
        sv.addView(list);
        return list;
    }

    static void note(MainActivity a, LinearLayout parent, String text) {
        TextView t = a.label(text, 15);
        t.setTextColor(Theme.MUTED);
        t.setPadding(a.dp(8), a.dp(4), a.dp(8), a.dp(8));
        parent.addView(t, new LinearLayout.LayoutParams(-1, -2));
    }

    /** About text. The real text lives in docs/about.json on the website (one place for site and apps): "summary" is
     *  the short About here, "story" the full How WygTV started shown on the website and on Show more. About shows the
     *  last copy it got from there, or these until then. */
    static final String ABOUT_URL = "https://wyglaf01.github.io/WygTV-AndroidTV/about.json";
    /** The website's How WygTV started section. */
    static final String SITE_URL = "https://wyglaf01.github.io/WygTV-AndroidTV/#story";
    static final String SITE_LABEL = "wyglaf01.github.io/WygTV-AndroidTV";
    static final String SUMMARY = "WygTV is a tool for watching free over-the-air TV from HDHomeRun network tuners, with a proper channel list and TV guide. It also gives you access to your own media and playlists, side by side with your antenna channels. WygTV is only a player and doesn't come with any channels or media of its own.";
    static final String SUMMARY_OTA = "WygOTA is a tool for watching free over-the-air TV from HDHomeRun network tuners, with a proper channel list and TV guide. It is the antenna tuner part of WygTV on its own. To use WygOTA you need an HDHomeRun or comparable network TV tuner, connected to an antenna and working on your home network. WygOTA doesn't come with any channels of its own; it plays what your tuner receives.";
    static final String STORY = "WygTV began with a simple goal: to bring free over-the-air channels from an HDHomeRun network tuner to the TV, complete with a proper channel list and TV guide. From there it grew into a media player for user-provided playlists, which sit right alongside your antenna channels in one place. WygTV is only a player; it doesn't come with any channels or media of its own. Today WygTV runs on Android TV, Google TV, Fire TV, Android tablets, Windows, macOS and Ubuntu.";

    private static String summaryPref() { return Brand.OTA ? "about_summary_ota" : "about_summary"; }

    /** About: the version, Wyglaf (who makes WygTV) with his framed portrait, a short summary and a link to the website.
     *  Open in browser opens the website; Show more shows the full story here, for TVs without a browser. */
    private static void aboutDialog(MainActivity a, String about) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(android.view.Gravity.CENTER_VERTICAL);
        box.setPadding(a.dp(22), a.dp(16), a.dp(22), a.dp(8));
        android.widget.ImageView pic = new android.widget.ImageView(a);
        pic.setImageResource(R.drawable.wyglaf_avatar);
        pic.setContentDescription("Wyglaf");
        box.addView(pic, new LinearLayout.LayoutParams(a.dp(128), a.dp(144)));
        LinearLayout text = new LinearLayout(a);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(a.dp(18), 0, 0, 0);
        TextView made = a.label(a.prefs.getString("about_maker", "Made by Wyglaf"), 20);
        made.setTypeface(null, android.graphics.Typeface.BOLD);
        made.setTextColor(Theme.ACCENT);
        text.addView(made);
        TextView ver = a.label(about, 15);
        ver.setTextColor(Theme.MUTED);
        text.addView(ver);
        box.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout page = new LinearLayout(a);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(box);
        TextView summary = a.label(a.prefs.getString(summaryPref(), Brand.OTA ? SUMMARY_OTA : SUMMARY), 16);
        summary.setTextColor(Theme.TEXT);
        summary.setLineSpacing(0, 1.2f);
        summary.setPadding(a.dp(22), a.dp(6), a.dp(22), a.dp(8));
        page.addView(summary, new LinearLayout.LayoutParams(-1, -2));
        TextView site = a.label("More about " + Brand.NAME + " and how it started:\n" + SITE_LABEL, 15);
        site.setTextColor(Theme.ACCENT);
        site.setPadding(a.dp(22), a.dp(2), a.dp(22), a.dp(10));
        page.addView(site, new LinearLayout.LayoutParams(-1, -2));
        if (!Brand.OTA) page.addView(credits(a));
        android.widget.ScrollView scroll = new android.widget.ScrollView(a);
        scroll.addView(page);
        new Thread(() -> {
            try {
                org.json.JSONObject j = new org.json.JSONObject(new String(Updater.fetch(ABOUT_URL), "UTF-8"));
                String m = j.optString("maker", ""), st = j.optString("story", ""), su = j.optString(Brand.OTA ? "summary_ota" : "summary", "");
                android.content.SharedPreferences.Editor e = a.prefs.edit();
                if (!st.isEmpty()) e.putString("about_story", st);
                if (!su.isEmpty()) e.putString(summaryPref(), su);
                if (!m.isEmpty()) e.putString("about_maker", m);
                e.apply();
                a.runOnUiThread(() -> { if (!su.isEmpty()) summary.setText(su); if (!m.isEmpty()) made.setText(m); });
            } catch (Exception ignored) { }
        }).start();
        new Dialogs.Builder(a).setTitle("About " + Brand.NAME).setView(scroll)
                .setPositiveButton("OK", null)
                .setNeutralButton("Show more", (d, w) -> aboutMore(a, about))
                .setNegativeButton("Open in browser", (d, w) -> openSite(a, about))
                .show();
    }

    /** Show more: the full How WygTV started, the same text as on the website. */
    private static void aboutMore(MainActivity a, String about) {
        TextView story = a.label(a.prefs.getString("about_story", STORY), 15);
        story.setTextColor(Theme.TEXT);
        story.setLineSpacing(0, 1.2f);
        story.setPadding(a.dp(22), a.dp(12), a.dp(22), a.dp(12));
        story.setFocusable(true);
        android.widget.ScrollView scroll = new android.widget.ScrollView(a);
        scroll.addView(story);
        new Dialogs.Builder(a).setTitle("How " + Brand.NAME + " started").setView(scroll)
                .setPositiveButton("Back", (d, w) -> aboutDialog(a, about))
                .setNegativeButton("Open in browser", (d, w) -> openSite(a, about))
                .show();
    }

    /** Opens the website in the device's browser. Many TVs have none, so then Show more opens instead. */
    private static void openSite(MainActivity a, String about) {
        try {
            a.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(SITE_URL))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            android.widget.Toast.makeText(a, "No web browser on this device. Showing it here instead.", android.widget.Toast.LENGTH_LONG).show();
            aboutMore(a, about);
        }
    }

    /** Data credits in About, as TMDb's terms ask: their logo and notice, and JustWatch for Where to watch. WygOTA shows no TMDb data. */
    static final String TMDB_NOTICE = "This product uses the TMDB API but is not endorsed or certified by TMDB.";
    static final String JUSTWATCH_NOTICE = "Where to watch information is provided by JustWatch.";

    private static LinearLayout credits(MainActivity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(android.view.Gravity.CENTER_VERTICAL);
        box.setPadding(a.dp(22), a.dp(6), a.dp(22), a.dp(12));
        android.widget.ImageView logo = new android.widget.ImageView(a);
        logo.setImageResource(R.drawable.tmdb_logo);
        logo.setAdjustViewBounds(true);
        logo.setContentDescription("TMDB");
        box.addView(logo, new LinearLayout.LayoutParams(a.dp(92), a.dp(12)));
        TextView note = a.label(TMDB_NOTICE + "\n" + JUSTWATCH_NOTICE, 13);
        note.setTextColor(Theme.MUTED);
        note.setPadding(a.dp(14), 0, 0, 0);
        box.addView(note, new LinearLayout.LayoutParams(0, -2, 1));
        return box;
    }

    private static void row(MainActivity a, LinearLayout list, String name, String value, Runnable action) {
        TextView v = a.button(name + "\n      " + value, list, action);
        v.setTextSize(19);
    }

    private static String onOff(boolean on) { return on ? "On" : "Off"; }

    interface Pick { void run(int index); }

    private static void choose(MainActivity a, String title, String[] labels, int current, Pick pick) {
        new Dialogs.Builder(a).setTitle(title).setSingleChoiceItems(labels, current, (d, which) -> { d.dismiss(); pick.run(which); })
                .setNegativeButton("Cancel", null).show();
    }

    static int indexOf(String[] keys, String key) {
        for (int i = 0; i < keys.length; i++) if (keys[i].equals(key)) return i;
        return 0;
    }

    static void alert(MainActivity a, String message) {
        new Dialogs.Builder(a).setMessage(message).setPositiveButton("OK", null).show();
    }
}
