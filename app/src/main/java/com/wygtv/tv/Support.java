package com.wygtv.tv;

import android.app.AlertDialog;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * "☕ Support WygTV" in Settings > Manage app: a QR code for Eddie's PayPal page that people scan with
 * their phone (a TV has no good browser for paying). The QR is drawn in the app (QrCode), no outside service.
 * Not in the store builds: Google Play wants tips inside apps to go through Play Billing.
 */
final class Support {
    /** PayPal.me name; the link is https://paypal.me/NAME. */
    static final String PAYPAL_USER = "wyglaf";
    static final String LINK = "https://paypal.me/" + PAYPAL_USER;
    /** What the person reads under the QR code (no https://, easier to type). */
    static final String LINK_LABEL = "paypal.me/" + PAYPAL_USER;

    private Support() { }

    /** Shown only in the sideloaded builds. */
    static boolean shown() { return !Brand.STORE; }

    static void open(MainActivity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(a.dp(24), a.dp(12), a.dp(24), a.dp(4));
        TextView why = a.label(Brand.NAME + " is free, with no ads. If you enjoy it and want to help keep it going, "
                + "you can send a tip with PayPal. Thank you!", 16);
        why.setGravity(Gravity.CENTER);
        why.setPadding(0, 0, 0, a.dp(12));
        box.addView(why);
        ImageView qr = new ImageView(a);
        qr.setImageBitmap(PhoneEntry.bitmap(LINK, a.dp(220)));
        qr.setContentDescription("QR code for " + LINK_LABEL);
        box.addView(qr, new LinearLayout.LayoutParams(a.dp(220), a.dp(220)));
        TextView steps = a.label("Scan this with your phone's camera to open PayPal.", 16);
        steps.setGravity(Gravity.CENTER);
        steps.setPadding(0, a.dp(12), 0, a.dp(6));
        box.addView(steps);
        TextView link = a.label("No camera? Open " + LINK_LABEL + " in any browser.", 15);
        link.setTextColor(Theme.MUTED);
        link.setGravity(Gravity.CENTER);
        box.addView(link);
        AlertDialog d = new Dialogs.Builder(a).setTitle("☕  Support " + Brand.NAME).setView(box).setNegativeButton("Close", null).create();
        d.show();
    }
}
