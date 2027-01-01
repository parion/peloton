package com.redrock.ride;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;
import org.json.JSONException;
import org.json.JSONObject;

/** Keeps the sensor link, the ride in progress and the floating bar alive behind other apps. */
public class RideService extends Service {
    static volatile RideService live;
    static final int MIN_SECONDS = 60;

    BikeUsb link;
    HrMonitor hr;
    Trainer trainer;
    PowerBroadcast cast;
    WifiTrainer wifi;
    Store store;
    Backup backup;
    Music music;
    Video video;
    volatile String[] hudText;   // {value, label} from the running session, for the floating bar
    private final java.util.concurrent.ExecutorService disk = java.util.concurrent.Executors.newSingleThreadExecutor();
    volatile Ride ride;
    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private HudView hud;
    private WindowManager.LayoutParams hudLp;
    private android.media.AudioManager audio;
    private boolean awakeState = true;   // screen-on flag; released when idle so the system 10-min timeout can sleep the panel
    volatile float hudScale = 0.6f;   // overlay size, 1.0 = full; live-adjustable via a hud_scale intent extra
    private long next;
    private volatile String defaults = "{}";
    volatile boolean hrOn = true;   // heart-rate switch: on = read the strap, off = broadcast the trainer to ROUVY
    volatile boolean trainerOn = false;   // Wi-Fi trainer for ROUVY, Zwift and the like
    volatile boolean bt = false;    // Bluetooth trainer broadcast, a backup for Wi-Fi; only runs while heart rate is off
    private final Runnable applyHr = () -> { if (hrOn || !bt) cast.stop(); hr.stop(); if (hrOn) hr.start(); else if (bt) cast.start(); };
    private final android.content.BroadcastReceiver wake = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context c, Intent i) { hr.look(); }
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            Ride r = ride;
            if (r != null) {
                r.hr(hr != null && hr.live() ? hr.bpm : 0);   // record this second's heart rate
                Music.Track song = music.track; r.song(song);
                int before = r.n; r.second();
                if (song != null && r.n != before && r.n % 10 == 0) music.keepCover(song);
                if (r.n != before && r.n % 10 == 0) disk.execute(() -> save(r, false));
                if (r.n != before && r.session != null && MainActivity.live != null) MainActivity.live.js("window.PelotonOS&&PelotonOS.tick()");   // drives the session behind other apps too, where the page's own timers are slowed
            }
            boolean active = r != null || (link.live() && link.rpm > 0) || (audio != null && audio.isMusicActive());
            applyAwake(active);   // keep the screen on while riding or playing; let it sleep (system 10-min timeout) only when idle
            if (hud != null) hud.invalidate();
            next += 1000; main.postAtTime(this, next);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("ride", "Ride", NotificationManager.IMPORTANCE_MIN));
        startForeground(1, new Notification.Builder(this, "ride").setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("Red Rock is reading your bike").build());
        wm = getSystemService(WindowManager.class);
        audio = getSystemService(android.media.AudioManager.class);
        store = Store.get(this); backup = new Backup(this, store);
        music = new Music(this); video = new Video(this, music);
        recover();
        hudScale = getSharedPreferences("hud", MODE_PRIVATE).getFloat("scale", hudScale);
        link = new BikeUsb(this, (w, c, r) -> { Ride x = ride; if (x != null) x.reading(w, c, r); });
        // The heart-rate switch picks one job: on (default) = read the strap, off = broadcast the trainer to ROUVY.
        hrOn = getSharedPreferences("cfg", MODE_PRIVATE).getBoolean("hr_on", true);
        hr = new HrMonitor(this);
        trainer = new Trainer(link);
        SharedPreferences feel = getSharedPreferences("cfg", MODE_PRIVATE);   // hill feel, kept across restarts
        trainer.setFlat(feel.getInt("flat", -1)); trainer.setIdle(feel.getInt("idle", -1)); trainer.setGradeGain(feel.getFloat("ggain", -1));
        trainer.start();
        wifi = new WifiTrainer(this, trainer);   // off until switched on: anyone on the network can connect to it and move the resistance
        trainerOn = feel.getBoolean("trainer_on", false); if (trainerOn) wifi.start();
        cast = new PowerBroadcast(this, trainer);
        bt = getSharedPreferences("cfg", MODE_PRIVATE).getBoolean("bt", false);
        applyHr.run();
        registerReceiver(wake, new android.content.IntentFilter(Intent.ACTION_SCREEN_ON));
        link.start();
        next = SystemClock.uptimeMillis() + 1000; main.postAtTime(tick, next);
        live = this;
    }

    @Override public int onStartCommand(Intent i, int f, int id) {
        if (i != null && i.hasExtra("hud_scale")) {           // live resize, no restart (keeps the sensor link)
            hudScale = Math.max(0.3f, Math.min(1.2f, i.getFloatExtra("hud_scale", hudScale)));
            getSharedPreferences("hud", MODE_PRIVATE).edit().putFloat("scale", hudScale).apply();
            if (hud != null) { showHud(false); showHud(true); }
        }
        if (i != null && i.hasExtra("set_res") && link != null) link.setResistance(i.getIntExtra("set_res", -1));          // manual resistance, limited by ResLimiter
        if (i != null && i.hasExtra("res_flat") && trainer != null) trainer.setCal(i.getIntExtra("res_flat", 34), i.getIntExtra("res_span", 3));  // fallback flat/span map (sim off)
        if (i != null && trainer != null) {                                                      // live feel-model tuning
            if (i.hasExtra("sim")) trainer.setSim(i.getIntExtra("sim", 1) != 0);                 // feel model on / off (off = flat+span)
            if (i.hasExtra("flat")) trainer.setFlat(i.getIntExtra("flat", -1));                  // resistance on the flat
            if (i.hasExtra("idle")) trainer.setIdle(i.getIntExtra("idle", -1));                  // resistance when stopped
            if (i.hasExtra("ggain")) trainer.setGradeGain(i.getFloatExtra("ggain", -1));         // levels added per 1% grade
            SharedPreferences.Editor keep = getSharedPreferences("cfg", MODE_PRIVATE).edit();
            for (String k : new String[]{"flat", "idle"}) if (i.getIntExtra(k, -1) >= 0) keep.putInt(k, i.getIntExtra(k, -1));
            if (i.getFloatExtra("ggain", -1) >= 0) keep.putFloat("ggain", i.getFloatExtra("ggain", -1));
            keep.apply();
            if (i.hasExtra("period")) trainer.setPeriod(i.getIntExtra("period", -1));            // recompute interval (ms)
            if (i.hasExtra("egain") || i.hasExtra("eref") || i.hasExtra("ecap"))              // optional push-harder nudge
                trainer.setEffort(i.getFloatExtra("egain", -1), i.getFloatExtra("eref", -1), i.getFloatExtra("ecap", -1));
        }
        if (i != null && i.getStringExtra("pc_uuid") != null) {   // the computer that runs ROUVY, as Sunshine names it
            String n = i.getStringExtra("pc_name");
            getSharedPreferences("cfg", MODE_PRIVATE).edit().putString("pc_name", n == null ? "" : n).putString("pc_uuid", i.getStringExtra("pc_uuid")).apply();
            Log.i("RedRock", "computer set: " + n);
        }
        if (i != null && i.hasExtra("fake_bike")) link.simulate(Math.min(3600, i.getIntExtra("fake_bike", 0)));   // pretend readings for this many seconds, only without a bike
        if (i != null && i.hasExtra("usb_log")) link.record(Math.max(1, Math.min(1800, i.getIntExtra("usb_log", 300))));   // write down the bike's USB traffic for this many seconds; scripts/record-bike.sh
        if (i != null && i.getStringExtra("backup_url") != null) backup.pair(i.getStringExtra("backup_url"), i.getStringExtra("backup_key"));
        if (i != null && i.hasExtra("backup")) backup.now();
        if (i != null && i.hasExtra("restore") && ride == null) backup.restore(() -> { MainActivity m = MainActivity.live; if (m != null) m.js("location.reload()"); });
        if (i != null && i.hasExtra("trainer_on")) setTrainer(i.getIntExtra("trainer_on", 0) != 0);
        if (i != null && i.hasExtra("hr_on")) setHr(i.getIntExtra("hr_on", 1) != 0);
        if (i != null && i.hasExtra("selftest")) trainer.selfTest(i.getIntExtra("selftest", 10));   // send sample numbers to ROUVY for a few seconds
        if (i != null && i.hasExtra("quiet")) wifi.quiet(i.getIntExtra("quiet", 10));             // pause the numbers for a few seconds (connection test)
        if (i != null && i.hasExtra("bt")) { bt = i.getIntExtra("bt", 1) != 0; getSharedPreferences("cfg", MODE_PRIVATE).edit().putBoolean("bt", bt).apply(); setHr(hrOn); }   // Bluetooth trainer backup on / off
        if (i != null && i.hasExtra("hud")) showHud(i.getIntExtra("hud", 1) != 0);   // bring the bar back after an update without leaving the app in front
        return START_STICKY;
    }
    @Override public IBinder onBind(Intent i) { return null; }
    @Override public void onDestroy() { live = null; Ride r = ride; if (r != null) save(r, false); disk.shutdown(); backup.stop(); video.stop(); music.stop(); main.removeCallbacksAndMessages(null); unregisterReceiver(wake); link.stop(); hr.stop(); cast.stop(); wifi.stop(); trainer.stop(); showHud(false); super.onDestroy(); }

    /** Wi-Fi trainer switch, kept across restarts. */
    synchronized void setTrainer(boolean on) {
        trainerOn = on;
        getSharedPreferences("cfg", MODE_PRIVATE).edit().putBoolean("trainer_on", on).apply();
        if (on) wifi.start(); else wifi.stop();
    }

    /** Heart-rate switch. The radio follows once taps settle, so quick on/off taps cannot overlap. */
    void setHr(boolean on) {
        hrOn = on;
        getSharedPreferences("cfg", MODE_PRIVATE).edit().putBoolean("hr_on", on).apply();
        main.removeCallbacks(applyHr); main.postDelayed(applyHr, 500);
    }

    /** The current rider's max heart rate, as set on the home screen. */
    int hrMax() {
        android.content.SharedPreferences p = getSharedPreferences("p", MODE_PRIVATE);
        try { return Integer.parseInt(p.getString("hrmax_" + p.getString("user", ""), "190")); } catch (NumberFormatException e) { return 190; }
    }

    /** A ride was being recorded when the app stopped. Pick it up, paused, if that was just now; otherwise save it as it was. */
    private void recover() {
        try {
            for (JSONObject o; (o = store.unfinished()) != null; ) {
                Ride r = new Ride(o);
                if (ride == null && System.currentTimeMillis() - o.getLong("updated") < 15 * 60000) { r.paused = true; ride = r; Log.i("RedRock", "picked up the ride at second " + r.n); return; }
                if (r.n < MIN_SECONDS) store.discard(r); else store.finish(r);
            }
        } catch (Exception e) { Log.e("RedRock", "recover", e); }
    }

    void setDefaults(String json) { defaults = json; }

    synchronized void begin(String json) throws JSONException { if (ride == null) { hudText = null; ride = new Ride(new JSONObject(json).put("sim", link.simulating())); } }

    /** Bar button: start a free ride, or pause and resume the current one. */
    void toggle() {
        try { Ride r = ride; if (r == null) begin(defaults); else r.paused = !r.paused; } catch (JSONException e) { Log.w("RedRock", e); }
        if (hud != null) hud.invalidate();
    }

    /** Bar buttons: nudge the media volume up or down, showing the system volume bar. */
    void volume(int dir) {
        try {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                dir > 0 ? android.media.AudioManager.ADJUST_RAISE : android.media.AudioManager.ADJUST_LOWER,
                android.media.AudioManager.FLAG_SHOW_UI);
        } catch (Exception e) { Log.w("RedRock", "volume", e); }
    }

    boolean isAwake() { return awakeState; }

    /** Hold the screen on while riding or playing media; release it when idle so the system's
     *  display timeout (10 min) sleeps the panel. Only toggles a window flag — nothing to undo. */
    private void applyAwake(boolean on) {
        if (on == awakeState) return;
        awakeState = on;
        if (hud != null && hudLp != null) {
            if (on) hudLp.flags |= WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
            else hudLp.flags &= ~WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
            try { wm.updateViewLayout(hud, hudLp); } catch (Exception ignored) { }
        }
        MainActivity m = MainActivity.live;
        if (m != null) m.setKeepAwake(on);
    }

    /** Ends the ride. Returns the saved id, or 0 when it was too short to keep. */
    synchronized long end() {
        Ride r = ride; ride = null; hudText = null;
        if (r == null) return 0;
        if (r.n < MIN_SECONDS) { store.discard(r); return 0; }
        save(r, true); backup.now(); return r.startedAt;
    }

    private void save(Ride r, boolean done) {
        try { if (done) store.finish(r); else store.save(r); } catch (Exception e) { Log.e("RedRock", "save failed", e); }
    }

    double mph(double p) { double mass = 88.0; try { mass = new org.json.JSONObject(defaults).optDouble("kg", 79.4) + 9; } catch (Exception e) { } return Ride.speed(p, mass) * 2.2369363; }

    String state() {
        try {
            boolean ok = link.live(); Ride r = ride;
            JSONObject o = new JSONObject().put("live", ok).put("error", link.error)
                .put("w", ok ? Math.round(link.watts) : 0).put("c", ok ? link.rpm : 0).put("r", ok ? link.resistance : 0)
                .put("motor", ok && link.motor).put("want", link.wanted()).put("hrDev", hr != null && hr.linkedTo()).put("mph", ok ? mph(link.watts) : 0).put("app", trainer.wifi || trainer.ble).put("trainerOn", trainerOn).put("hrOn", hrOn).put("hr", hrOn && hr != null && hr.live() ? hr.bpm : 0);
            if (r != null) {
                JSONObject s = r.summary(); JSONObject st = r.step();
                s.put("paused", r.paused).put("still", r.still).put("planned", r.planned()).put("last", r.n > 0 ? r.w[r.n - 1] : 0);
                if (st != null) s.put("step", st);
                o.put("ride", s);
            }
            return o.toString();
        } catch (JSONException e) { return "{\"live\":false}"; }
    }

    void showHud(final boolean on) {
        main.post(() -> {
            if (on && hud == null && Settings.canDrawOverlays(this)) {
                hud = new HudView(this);
                WindowManager.LayoutParams p = new WindowManager.LayoutParams(Math.round(HudView.W * hudScale), Math.round(HudView.H * hudScale), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON, PixelFormat.TRANSLUCENT);
                p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL; p.y = 24;
                if (!awakeState) p.flags &= ~WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
                hudLp = p; hud.attach(wm, p); wm.addView(hud, p);
            } else if (!on && hud != null) { wm.removeView(hud); hud = null; hudLp = null; }
        });
    }
}
