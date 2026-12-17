package com.wygtv.tv;

import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Settings → Manage app → Online backup. Saves the same backup as "Back up playlists" to wyglaf.com under a code
 * (e.g. K7QM-4XHT-9RPB). Family and friends type the code on their own TV to restore it, and can back up to the
 * same code again. The backup is encrypted with the code on the TV first (see {@link OnlineCode}); the server
 * (backup-server/ in the repo) only stores scrambled bytes and never sees the code.
 */
final class OnlineBackup {
    static final String SERVER = "https://wyglaf.com/tvbackup/";
    static final String PREF_CODE = Backup.ONLINE + "code", PREF_NAME = Backup.ONLINE + "name", PREF_WHEN = Backup.ONLINE + "when";
    private static final SecureRandom RANDOM = new SecureRandom();

    private OnlineBackup() { }

    /** The Settings row's second line. */
    static String status(MainActivity a) {
        String code = a.saved(PREF_CODE);
        if (code.isEmpty()) return "save your backup online with a code that family and friends can restore from  •  press OK";
        String name = a.saved(PREF_NAME), when = a.saved(PREF_WHEN);
        return "Code " + code + (name.isEmpty() ? "" : " (" + name + ")") + (when.isEmpty() ? "" : "  •  last saved " + when) + "  •  press OK";
    }

    /** The Online backup menu. {@code after} redraws Settings. */
    static void open(MainActivity a, Runnable after) {
        String code = a.saved(PREF_CODE);
        List<String> items = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (code.isEmpty()) {
            items.add("Make a new online backup (gives you a code)"); actions.add(() -> askName(a, after));
            items.add("Restore with a code (replaces everything)"); actions.add(() -> askCode(a));
            items.add("Add playlists from a code"); actions.add(() -> askCode(a, true));
        } else {
            items.add("Back up now to " + code); actions.add(() -> upload(a, code, a.saved(PREF_NAME), false, after));
            items.add("Restore from " + code + " (replaces everything)"); actions.add(() -> download(a, code, false));
            items.add("Add playlists from " + code); actions.add(() -> download(a, code, true));
            items.add("Show the code to share"); actions.add(() -> showCode(a, code, a.saved(PREF_NAME), null));
            items.add("Restore or switch to a different code"); actions.add(() -> askCode(a));
            items.add("Add playlists from a different code"); actions.add(() -> askCode(a, true));
            items.add("Make a new code"); actions.add(() -> askName(a, after));
            items.add("Stop using this code on this TV"); actions.add(() -> { forget(a); after.run(); });
            items.add("Delete this online backup"); actions.add(() -> confirmDelete(a, code, after));
        }
        new Dialogs.Builder(a).setTitle("☁  Online backup")
                .setItems(items.toArray(new String[0]), (d, w) -> actions.get(w).run())
                .setNegativeButton("Close", null).show();
    }

    // ------------------------------------------------------------------ back up

    private static void askName(MainActivity a, Runnable after) {
        LinearLayout box = box(a, "Give this backup a name so people know whose it is when they restore it, e.g. Smith family. "
                + "You'll get a code to share with family and friends.");
        EditText name = field(a, box, "Backup name (e.g. Smith family)", a.saved(PREF_NAME));
        new Dialogs.Builder(a).setTitle("New online backup").setView(box)
                .setPositiveButton("Back up", (d, w) -> upload(a, OnlineCode.create(RANDOM), name.getText().toString().trim(), true, after))
                .setNegativeButton("Cancel", null).show();
        name.requestFocus();
    }

    private static void upload(MainActivity a, String code, String name, boolean isNew, Runnable after) {
        Toast.makeText(a, "Saving the online backup…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String error = null;
            try {
                JSONObject backup = Backup.export(a.prefs).put("name", name);
                // The name also goes along unlocked, so the owner page on wyglaf.com can say whose backup it is.
                String sealed = new JSONObject(OnlineCode.seal(code, backup.toString(), RANDOM)).put("name", name).toString();
                int status = send("PUT", OnlineCode.id(code), sealed);
                if (status != 200) error = "The backup server answered " + status + ".";
            } catch (Exception e) { error = "Couldn't reach the backup server. Check the internet connection and try again."; }
            final String problem = error;
            a.runOnUiThread(() -> {
                if (problem != null) { Menus.alert(a, "Online backup failed. " + problem); return; }
                remember(a, code, name);
                if (after != null) after.run();
                if (isNew) showCode(a, code, name, "Backup saved");
                else Toast.makeText(a, "Online backup saved to " + code, Toast.LENGTH_LONG).show();
            });
        }).start();
    }

    private static void showCode(MainActivity a, String code, String name, String title) {
        new Dialogs.Builder(a).setTitle(title != null ? title : "Your online backup code")
                .setMessage("Code:  " + code + (name.isEmpty() ? "" : "\nName:  " + name)
                        + "\n\nTo use it on another TV: Settings → Manage app → Online backup → Restore with a code (or Restore on the first screen)."
                        + "\n\nAnyone with this code can restore your playlists and logins and back up over them, so only give it to people you trust.")
                .setPositiveButton("OK", null).show();
    }

    // ------------------------------------------------------------------ restore

    /** Asks for a code, then restores that backup. Also used from Restore on the first screen. */
    static void askCode(MainActivity a) { askCode(a, false); }

    /**
     * Asks for a code, then restores that backup, or with {@code add} only adds its playlists to the ones on this TV
     * (like Local backups → Add playlists from a backup): nothing else changes and this TV keeps its own code.
     */
    static void askCode(MainActivity a, boolean add) {
        LinearLayout box = box(a, "Type the 12-character code you were given, e.g. K7QM-4XHT-9RPB. Dashes and capitals don't matter.");
        EditText input = field(a, box, "Backup code", "");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        new Dialogs.Builder(a).setTitle(add ? "Add playlists from a code" : "Restore with a code").setView(box)
                .setPositiveButton(add ? "Get playlists" : "Restore", (d, w) -> {
                    String code = OnlineCode.normalize(input.getText().toString());
                    if (code == null) { Menus.alert(a, "That isn't a backup code. It has 12 letters and numbers, like K7QM-4XHT-9RPB."); return; }
                    download(a, OnlineCode.pretty(code), add);
                })
                .setNegativeButton("Cancel", null).show();
        input.requestFocus();
    }

    private static void download(MainActivity a, String code, boolean add) {
        Toast.makeText(a, "Getting the online backup…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            JSONObject backup = null;
            String error = null;
            try {
                HttpURLConnection c = connect("GET", OnlineCode.id(code));
                int status = c.getResponseCode();
                if (status == 404) error = "There's no online backup with the code " + code + ". Check the code and try again.";
                else if (status != 200) error = "The backup server answered " + status + ".";
                else {
                    String sealed = read(c.getInputStream());
                    try { backup = new JSONObject(OnlineCode.open(code, sealed)); }
                    catch (Exception e) { error = "That backup couldn't be opened with this code."; }
                }
                c.disconnect();
            } catch (Exception e) { error = "Couldn't reach the backup server. Check the internet connection and try again."; }
            final JSONObject found = backup;
            final String problem = error;
            a.runOnUiThread(() -> {
                if (problem != null) { Menus.alert(a, problem); return; }
                String name = found.optString("name");
                String label = (name.isEmpty() ? "online backup " + code : "\"" + name + "\"") + " from " + found.optString("created", "?");
                if (add) Backup.confirmAdd(a, found, label, null);
                else Backup.confirm(a, found, label, () -> remember(a, code, name));
            });
        }).start();
    }

    // ------------------------------------------------------------------ delete

    private static void confirmDelete(MainActivity a, String code, Runnable after) {
        new Dialogs.Builder(a).setTitle("Delete online backup " + code + "?")
                .setMessage("The backup is removed from the server and the code stops working for everyone. What's on this TV stays as it is.")
                .setPositiveButton("Delete", (d, w) -> new Thread(() -> {
                    int status;
                    try { status = send("DELETE", OnlineCode.id(code), null); } catch (Exception e) { status = -1; }
                    final boolean ok = status == 200;
                    a.runOnUiThread(() -> {
                        if (!ok) { Menus.alert(a, "Couldn't delete the online backup. Check the internet connection and try again."); return; }
                        forget(a);
                        after.run();
                        Toast.makeText(a, "Online backup deleted", Toast.LENGTH_LONG).show();
                    });
                }).start())
                .setNegativeButton("Cancel", null).show();
    }

    // ------------------------------------------------------------------ helpers

    private static void remember(MainActivity a, String code, String name) {
        a.prefs.edit().putString(PREF_CODE, OnlineCode.pretty(code)).putString(PREF_NAME, name)
                .putString(PREF_WHEN, new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date())).commit();
    }

    private static void forget(MainActivity a) {
        a.prefs.edit().remove(PREF_CODE).remove(PREF_NAME).remove(PREF_WHEN).apply();
    }

    private static HttpURLConnection connect(String method, String id) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(SERVER + id).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", Brand.NAME);
        return c;
    }

    private static int send(String method, String id, String body) throws Exception {
        HttpURLConnection c = connect(method, id);
        if (body != null) {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out = c.getOutputStream()) { out.write(bytes); }
        }
        int status = c.getResponseCode();
        c.disconnect();
        return status;
    }

    private static String read(InputStream in) throws Exception {
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = s.read(buf)) != -1) { out.write(buf, 0, n); if (out.size() > 10_000_000) throw new IllegalStateException("too big"); }
            return out.toString("UTF-8");
        }
    }

    private static LinearLayout box(MainActivity a, String help) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(a.dp(20), a.dp(8), a.dp(20), 0);
        TextView t = a.label(help, 15);
        t.setTextColor(Theme.MUTED);
        box.addView(t, new LinearLayout.LayoutParams(-1, -2));
        return box;
    }

    private static EditText field(MainActivity a, LinearLayout box, String hint, String value) {
        EditText f = new EditText(a);
        f.setSingleLine(true);
        f.setHint(hint);
        f.setText(value);
        f.setTextColor(Theme.TEXT);
        f.setHintTextColor(Theme.HINT);
        box.addView(f, new LinearLayout.LayoutParams(-1, -2));
        return f;
    }
}
