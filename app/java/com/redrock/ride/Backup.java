package com.redrock.ride;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Copies rides and rider settings to the companion on the home network. Riding never waits for it: rides queue here
 * until the companion answers. Requests and answers are signed with a key shared over the USB cable, so nobody else
 * on the network can write to the backup or pose as it. They are not encrypted.
 */
final class Backup {
    private final SharedPreferences cfg, prefs;
    private final Store store;
    private final Companion companion;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    private volatile String error = "";
    private volatile long at;
    private String sentState = "";

    Backup(Context c, Store s) {
        store = s; cfg = c.getSharedPreferences("cfg", Context.MODE_PRIVATE); prefs = c.getSharedPreferences("p", Context.MODE_PRIVATE); companion = new Companion(cfg, "switchback");
        at = cfg.getLong("backup_at", 0);
        worker.scheduleWithFixedDelay(this::sync, 20, 900, TimeUnit.SECONDS);
    }

    boolean on() { return !cfg.getString("backup_url", "").isEmpty(); }
    void pair(String url, String key) { cfg.edit().putString("backup_url", url).putString("backup_key", key).apply(); sentState = ""; now(); }
    void now() { worker.execute(this::sync); }
    void stop() { worker.shutdownNow(); }

    String status() {
        try { return new JSONObject().put("on", on()).put("at", at).put("error", error).put("pending", on() ? store.unsynced().length : 0).toString(); } catch (JSONException e) { return "{}"; }
    }

    private void sync() {
        if (!on()) return;
        try {
            companion.reach();
            for (long[] r : store.unsynced()) {
                if (r[1] == Store.DELETED) companion.call("DELETE", "/v1/rides/" + r[0], ""); else companion.call("PUT", "/v1/rides/" + r[0], store.doc(r[0]));
                store.synced(r[0], (int) r[1]);
            }
            weights();
            String state = new JSONObject(prefs.getAll()).toString();
            if (!state.equals(sentState)) { companion.call("PUT", "/v1/state", state); sentState = state; }
            error = ""; at = System.currentTimeMillis(); cfg.edit().putLong("backup_at", at).apply();
        } catch (Exception e) { error = String.valueOf(e.getMessage()); Log.w("RedRock", "backup: " + e); }
    }

    /** Takes over weights the phone app sent. Each weigh-in counts once, so a weight set on the bike afterwards stays until the next one. */
    private void weights() {
        RideService s = RideService.live; if (s == null || s.ride != null) return;   // a ride keeps the weight it started with
        try {
            JSONObject o = new JSONObject(companion.call("GET", "/v1/weights", "")); JSONArray k = o.names(); boolean any = false;
            for (int i = 0; k != null && i < k.length(); i++) {
                String u = k.getString(i); JSONObject w = o.getJSONObject(u); long t = w.getLong("at"); double kg = w.getDouble("kg");
                if (t <= cfg.getLong("weight_at_" + u, 0) || !(kg >= 30 && kg <= 200)) continue;
                prefs.edit().putString("kg_" + u, String.valueOf(kg)).apply(); cfg.edit().putLong("weight_at_" + u, t).apply(); any = true;
            }
            MainActivity m = MainActivity.live; if (any && m != null) m.js("window.weighed&&weighed()");
        } catch (Exception e) { Log.w("RedRock", "weights: " + e); }   // an older companion has none; the backup itself is fine
    }

    /** Brings back missing rides and replaces the rider settings with the backed-up ones. */
    void restore(Runnable done) {
        worker.execute(() -> {
            try {
                companion.reach(); JSONObject o = new JSONObject(companion.call("GET", "/v1/export", "")), state = o.optJSONObject("state");
                int n = store.restore(o.getJSONArray("rides"));
                if (state != null && state.length() > 0) {
                    SharedPreferences.Editor e = prefs.edit().clear(); JSONArray k = state.names();
                    for (int i = 0; i < k.length(); i++) e.putString(k.getString(i), state.getString(k.getString(i)));
                    e.commit();
                }
                Log.i("RedRock", "restored " + n + " rides"); done.run();
            } catch (Exception e) { error = String.valueOf(e.getMessage()); Log.w("RedRock", "restore: " + e); }
        });
    }
}
