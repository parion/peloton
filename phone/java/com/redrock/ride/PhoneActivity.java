package com.redrock.ride;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.health.connect.HealthConnectManager;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** The phone app's only screen: access, which rider this is, and how the last sync went. */
public final class PhoneActivity extends Activity {
    private LinearLayout page;
    private boolean busy;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        page = new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL); int p = (int) (24 * getResources().getDisplayMetrics().density); page.setPadding(p, p, p, p);
        ScrollView s = new ScrollView(this); s.addView(page); setContentView(s);
        if ((getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_YES) {   // dark clock and icons on the light page
            int dark = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            getWindow().getInsetsController().setSystemBarsAppearance(dark, dark);
        }
    }
    @Override protected void onResume() { super.onResume(); draw(); if (paired() && missing().isEmpty()) sync(); }
    @Override public void onRequestPermissionsResult(int q, String[] p, int[] r) { super.onRequestPermissionsResult(q, p, r); draw(); }   // onResume follows and syncs

    private boolean paired() { return !PhoneSync.cfg(this).getString("backup_url", "").isEmpty(); }

    private List<String> missing() {
        List<String> out = new ArrayList<>();
        try {
            for (String s : getPackageManager().getPackageInfo(getPackageName(), PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS)).requestedPermissions)
                if (s.startsWith("android.permission.health.") && checkSelfPermission(s) != PackageManager.PERMISSION_GRANTED) out.add(s);
        } catch (PackageManager.NameNotFoundException e) { throw new IllegalStateException(e); }
        return out;
    }

    private void sync() {
        if (busy) return;
        busy = true; draw(); PhoneJob.schedule(this);
        new Thread(() -> { PhoneSync.run(getApplicationContext()); runOnUiThread(() -> { busy = false; draw(); }); }).start();
    }

    private void draw() {
        SharedPreferences cfg = PhoneSync.cfg(this); page.removeAllViews(); String me = cfg.getString("rider", "");
        if (!paired()) text("Not connected yet. Plug the phone into the computer with the companion and run scripts/pair-phone.sh there.", 18);
        else {
            List<String> ask = missing();
            if (!ask.isEmpty()) {
                text("Switchback needs access to Health Connect. Allow all of it, background access included, so that it can sync by itself.", 18);
                button("Allow access", () -> requestPermissions(ask.toArray(new String[0]), 1));
                button("Open Health Connect settings", () -> startActivity(new Intent(HealthConnectManager.ACTION_MANAGE_HEALTH_PERMISSIONS).putExtra(Intent.EXTRA_PACKAGE_NAME, getPackageName())));
            }
            long at = cfg.getLong("status_at", 0);
            text(busy ? "Syncing\u2026" : at == 0 ? "Not synced yet." : cfg.getString("status", "") + "\n" + DateUtils.getRelativeTimeSpanString(at), 18);
            if (!busy) button("Sync now", this::sync);
            try {
                JSONArray r = new JSONArray(cfg.getString("riders", "[]")); if (r.length() > 0) text("Who are you on the bike?", 18);
                for (int i = 0; i < r.length(); i++) { JSONObject o = r.getJSONObject(i); String id = o.getString("id"); button((id.equals(me) ? "\u2713 " : "") + o.getString("name"), () -> choose(me, id, o.optString("name"))); }
            } catch (JSONException e) { text("The list of riders is unreadable.", 18); }
        }
        text("What this app does with your data: it reads your newest weight and sends it to your own computer at home, where your bike picks it up. It writes your rides from the bike to Health Connect. Nothing goes to the internet.", 14);
    }

    /** Another rider means other rides in Health Connect, so a slip of the finger should not be enough. */
    private void choose(String me, String id, String name) {
        Runnable go = () -> { PhoneSync.cfg(this).edit().putString("rider", id).apply(); sync(); };
        if (me.isEmpty() || me.equals(id)) { go.run(); return; }
        new AlertDialog.Builder(this).setTitle("Switch to " + name + "?")
            .setMessage("This phone's weight will go to " + name + " on the bike. The rides this app added to Health Connect are taken out, and " + name + "'s are added instead.")
            .setPositiveButton("Switch", (d, w) -> go.run()).setNegativeButton("Cancel", null).show();
    }

    private void text(String s, int size) { TextView v = new TextView(this); v.setText(s); v.setTextSize(size); v.setPadding(0, 24, 0, 24); page.addView(v); }
    private void button(String s, Runnable r) { Button b = new Button(this); b.setText(s); b.setAllCaps(false); b.setEnabled(!busy); b.setOnClickListener(v -> r.run()); page.addView(b); }
}
