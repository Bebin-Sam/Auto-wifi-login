package com.wifiauto;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    static final int BG = 0xFFF3F5F9, CARD = 0xFFFFFFFF, INK = 0xFF15202B, SUB = 0xFF5B6675,
        ACCENT = 0xFF2563EB, GOOD = 0xFF16A34A, BAD = 0xFFDC2626;

    Store store;
    EditText user, pass, portal;
    TextView status, logView, dot;
    Button toggle, battery;

    final BroadcastReceiver rx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { refresh(); }
    };

    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    GradientDrawable round(int color, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(r));
        return g;
    }

    TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    EditText field(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint); e.setInputType(type); e.setSingleLine(true);
        e.setTextColor(INK); e.setHintTextColor(0xFF9AA3AF); e.setTextSize(16);
        GradientDrawable g = round(0xFFF6F7FA, 12); g.setStroke(dp(1), 0xFFDDE2EA);
        e.setBackground(g);
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        return e;
    }

    Button button(String s, int bg, int fg) {
        Button b = new Button(this);
        b.setText(s); b.setAllCaps(false); b.setTextSize(16); b.setTextColor(fg);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(round(bg, 14));
        b.setStateListAnimator(null);
        b.setPadding(dp(12), dp(14), dp(12), dp(14));
        return b;
    }

    LinearLayout card(LinearLayout parent) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, 18));
        c.setPadding(dp(18), dp(18), dp(18), dp(18));
        c.setElevation(dp(1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(14);
        parent.addView(c, lp);
        return c;
    }

    void gap(LinearLayout l, int h) { l.addView(new View(this), new LinearLayout.LayoutParams(1, dp(h))); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        getWindow().setStatusBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        sv.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(22), dp(18), dp(28));
        // keep it readable on the tablet too
        LinearLayout outer = new LinearLayout(this);
        outer.setGravity(Gravity.CENTER_HORIZONTAL);
        outer.addView(root, new LinearLayout.LayoutParams(Math.min(getResources().getDisplayMetrics().widthPixels, dp(560)), -2));
        sv.addView(outer);
        setContentView(sv);

        root.addView(text("WiFi Auto Login", 26, INK, true));
        TextView sub = text("Signs you back in to the college Wi-Fi whenever it logs you out.", 14, SUB, false);
        sub.setPadding(0, dp(4), 0, 0);
        root.addView(sub);

        // status
        LinearLayout sc = card(root);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        dot = new TextView(this);
        row.addView(dot, new LinearLayout.LayoutParams(dp(12), dp(12)));
        TextView st = text("STATUS", 12, SUB, true);
        st.setLetterSpacing(0.08f);
        st.setPadding(dp(8), 0, 0, 0);
        row.addView(st);
        sc.addView(row);
        status = text("", 17, INK, true);
        status.setPadding(0, dp(8), 0, 0);
        sc.addView(status);
        gap(sc, 14);
        toggle = button("", ACCENT, Color.WHITE);
        sc.addView(toggle, new LinearLayout.LayoutParams(-1, -2));
        gap(sc, 10);
        Button now = button("Sign in now", 0xFFE8EEFC, ACCENT);
        sc.addView(now, new LinearLayout.LayoutParams(-1, -2));

        // login details
        LinearLayout lc = card(root);
        lc.addView(text("Your Wi-Fi login", 17, INK, true));
        TextView note = text("Saved only on this device. The password is encrypted.", 13, SUB, false);
        note.setPadding(0, dp(2), 0, dp(12));
        lc.addView(note);
        user = field("Username / roll number", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        lc.addView(user);
        gap(lc, 10);
        pass = field(store.hasPassword() ? "Password (saved — type to change)" : "Password",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        lc.addView(pass);
        gap(lc, 10);
        portal = field("Login page address (optional)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        lc.addView(portal);
        TextView ph = text("Leave empty — the app finds the login page by itself. Only fill it if auto-detect fails, e.g. http://172.16.0.1:8090/httpclient.html", 12, SUB, false);
        ph.setPadding(0, dp(6), 0, dp(12));
        lc.addView(ph);
        Button save = button("Save", INK, Color.WHITE);
        lc.addView(save, new LinearLayout.LayoutParams(-1, -2));

        // background
        LinearLayout bc = card(root);
        bc.addView(text("Keep running in the background", 17, INK, true));
        TextView bn = text("Phones like OPPO and Huawei close background apps to save battery. Allow this app to run without restrictions so it can sign you back in. Also lock it in Recent apps (swipe down on its card / tap the lock).", 13, SUB, false);
        bn.setPadding(0, dp(4), 0, dp(12));
        bc.addView(bn);
        battery = button("Allow background running", 0xFFE8EEFC, ACCENT);
        bc.addView(battery, new LinearLayout.LayoutParams(-1, -2));
        gap(bc, 8);
        Button appInfo = button("Open app battery settings", 0xFFF1F3F6, INK);
        bc.addView(appInfo, new LinearLayout.LayoutParams(-1, -2));

        // log
        LinearLayout gc = card(root);
        LinearLayout lr = new LinearLayout(this);
        lr.setGravity(Gravity.CENTER_VERTICAL);
        TextView lt = text("Activity", 17, INK, true);
        lr.addView(lt, new LinearLayout.LayoutParams(0, -2, 1));
        TextView clear = text("Clear", 14, ACCENT, true);
        lr.addView(clear);
        gc.addView(lr);
        logView = text("", 12, SUB, false);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setPadding(0, dp(8), 0, 0);
        logView.setTextIsSelectable(true);
        gc.addView(logView);

        user.setText(store.user());
        portal.setText(store.portal());

        save.setOnClickListener(v -> {
            if (user.getText().toString().trim().isEmpty() || (!store.hasPassword() && pass.getText().toString().isEmpty())) {
                Toast.makeText(this, "Enter your username and password", Toast.LENGTH_SHORT).show();
                return;
            }
            store.save(user.getText().toString().trim(), pass.getText().toString(), portal.getText().toString().trim());
            pass.setText("");
            pass.setHint("Password (saved — type to change)");
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
            if (!store.enabled()) setEnabled(true); else LoginService.checkNow(this);
        });
        toggle.setOnClickListener(v -> {
            if (!store.enabled() && (store.user().isEmpty() || !store.hasPassword())) {
                Toast.makeText(this, "Save your username and password first", Toast.LENGTH_SHORT).show();
                return;
            }
            setEnabled(!store.enabled());
        });
        now.setOnClickListener(v -> {
            if (store.user().isEmpty() || !store.hasPassword()) {
                Toast.makeText(this, "Save your username and password first", Toast.LENGTH_SHORT).show();
                return;
            }
            store.setEnabled(true);
            LoginService.checkNow(this);
            Toast.makeText(this, "Checking…", Toast.LENGTH_SHORT).show();
            refresh();
        });
        battery.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            }
        });
        appInfo.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:" + getPackageName()))));
        clear.setOnClickListener(v -> { store.clearLog(); refresh(); });

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        if (store.enabled()) LoginService.start(this);
    }

    void setEnabled(boolean on) {
        store.setEnabled(on);
        if (on) { LoginService.start(this); store.log("Turned on"); }
        else { stopService(new Intent(this, LoginService.class)); AlarmReceiver.cancel(this); store.log("Turned off"); store.setStatus("Off"); }
        refresh();
    }

    void refresh() {
        boolean on = store.enabled();
        String s = on ? store.status() : "Off";
        status.setText(s);
        int c = !on ? 0xFF9AA3AF : s.startsWith("Couldn't") ? BAD : (s.startsWith("Connected") || s.startsWith("Signed")) ? GOOD : 0xFFF59E0B;
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL); g.setColor(c);
        dot.setBackground(g);
        toggle.setText(on ? "Turn off" : "Turn on");
        toggle.setBackground(round(on ? 0xFFF1F3F6 : ACCENT, 14));
        toggle.setTextColor(on ? INK : Color.WHITE);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        boolean ok = pm.isIgnoringBatteryOptimizations(getPackageName());
        battery.setText(ok ? "✓ Background running allowed" : "Allow background running");
        battery.setEnabled(!ok);
        String l = store.logText();
        logView.setText(l.isEmpty() ? "Nothing yet." : l);
    }

    @Override protected void onResume() {
        super.onResume();
        IntentFilter f = new IntentFilter("com.wifiauto.UPDATE");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rx, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(rx, f);
        refresh();
    }

    @Override protected void onPause() {
        super.onPause();
        try { unregisterReceiver(rx); } catch (Exception ignored) {}
    }
}
