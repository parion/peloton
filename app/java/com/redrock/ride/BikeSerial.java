package com.redrock.ride;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.SystemClock;
import android.provider.Settings;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Reads the original Peloton Bike (not the Bike+). Its sensors sit on a serial port inside the tablet that only
 * Peloton's small "SensorData" service may open, so we ask that service for one reading at a time.
 * Read only: this bike has a manual resistance knob and no motor.
 * Protocol adapted from AfferFree (MIT), github.com/doudar/AfferFree.
 */
final class BikeSerial implements ServiceConnection {
    interface Sink { void reading(float watts, int rpm, int resistance); }

    private static final String PKG = "com.peloton.service.SensorData";
    private static final ComponentName SERVICE = new ComponentName(PKG, "com.peloton.sensor.SensorService");
    private static final int READ_ONCE = 12, RESPONSE = 14, RPM = 0x41, POWER = 0x44, RESISTANCE = 0x49;

    private final Context ctx;
    private final ArrayBlockingQueue<Messenger> service = new ArrayBlockingQueue<>(1);
    private final ArrayBlockingQueue<String[]> answers = new ArrayBlockingQueue<>(8);
    private final Messenger replies = new Messenger(new Handler(Looper.getMainLooper(), m -> {
        if (m.what == RESPONSE) { String id = m.getData().getString("requestId"), hex = m.getData().getString("responseHexString"); if (id != null) answers.offer(new String[]{id, hex == null ? "" : hex}); }
        return true;
    }));
    private volatile boolean lost;
    private long asked;

    BikeSerial(Context c) { ctx = c; }

    /** True on an original Bike. The newer shared tablets are used on several machines and say which one they are on. */
    static boolean present(Context c) {
        String model = Build.MODEL.toUpperCase(Locale.ROOT), platform = null;
        try { platform = Settings.Global.getString(c.getContentResolver(), "peloton_platform"); } catch (SecurityException ignored) { }
        if (platform != null && !platform.trim().isEmpty()) { if (!platform.trim().equalsIgnoreCase("v1")) return false; }
        else if (!model.contains("RB1V")) return false;
        ResolveInfo r = c.getPackageManager().resolveService(intent(), 0);
        return r != null && r.serviceInfo != null && r.serviceInfo.exported;
    }

    private static Intent intent() {
        return new Intent("android.intent.action.peloton.SensorData").addCategory("com.peloton.sensor.category.BIKE").setComponent(SERVICE);
    }

    @Override public void onServiceConnected(ComponentName n, IBinder b) { service.offer(new Messenger(b)); }
    @Override public void onServiceDisconnected(ComponentName n) { lost = true; }
    @Override public void onBindingDied(ComponentName n) { lost = true; }
    @Override public void onNullBinding(ComponentName n) { lost = true; }

    /** Connects and passes on readings until something fails. Call from a worker thread. */
    void run(java.util.function.BooleanSupplier running, Sink sink) throws Exception {
        try {
            if (!ctx.bindService(intent(), this, Context.BIND_AUTO_CREATE)) throw new Exception("sensor service refused");
            Messenger m = service.poll(3, TimeUnit.SECONDS);
            if (m == null) throw new Exception("sensor service did not answer");
            for (int missed = 0; running.getAsBoolean() && !lost; ) {
                try { round(m, sink); missed = 0; }
                catch (java.io.IOException | IllegalArgumentException e) { if (++missed >= 3) throw e; }   // a single lost reply is normal
                SystemClock.sleep(50);
            }
        } finally { ctx.unbindService(this); }
    }

    private void round(Messenger m, Sink sink) throws Exception {
        byte[] first = ask(m, RPM);
        if ((first[0] & 255) == 0xe1) {                                   // some sensors send everything in one packet
            check(first, true);
            if (first.length != 11) throw new IllegalArgumentException("combined size");
            int res = first[4] & 255;
            if (res == 254) sink.reading(0, 0, 100);                       // emergency brake pressed
            else emit(sink, ((first[5] & 255) << 8 | first[6] & 255), first[3] & 255, res);
            return;
        }
        int rpm = number(first, RPM), watts10 = number(ask(m, POWER), POWER), res = number(ask(m, RESISTANCE), RESISTANCE);
        emit(sink, watts10 / 10f, rpm, res);
    }

    private static void emit(Sink sink, float watts, int rpm, int res) {
        if (rpm > 199 || watts > 2000 || res > 100) throw new IllegalArgumentException("reading out of range");
        sink.reading(watts, rpm, res);
    }

    private byte[] ask(Messenger m, int what) throws Exception {
        String id = "redrock-" + ++asked;
        Message q = Message.obtain(null, READ_ONCE);
        q.getData().putString("requestId", id);
        q.getData().putString("command", String.format(Locale.ROOT, "F5,%02X,%02X,F6", what, 0xf5 + what & 255));
        q.replyTo = replies;
        m.send(q);
        for (long end = SystemClock.elapsedRealtime() + 700, left; (left = end - SystemClock.elapsedRealtime()) > 0; ) {
            String[] a = answers.poll(left, TimeUnit.MILLISECONDS);
            if (a != null && a[0].equals(id)) return bytes(a[1]);
        }
        throw new java.io.IOException("no reply from the sensors");
    }

    static byte[] bytes(String hex) throws java.io.IOException {
        String[] p = hex.trim().split("[,\\s]+");
        if (p.length < 5 || p.length > 11) throw new java.io.IOException("sensors busy: " + hex);
        byte[] b = new byte[p.length];
        for (int i = 0; i < p.length; i++) b[i] = (byte) Integer.parseInt(p[i], 16);
        return b;
    }

    /** F1 id length digits... checksum F6, with the digits sent smallest first. */
    static int number(byte[] f, int id) {
        if ((f[0] & 255) != 0xf1 || f[1] != id) throw new IllegalArgumentException("unexpected reply");
        check(f, false);
        int v = 0;
        for (int i = f.length - 3; i >= 3; i--) { int d = f[i] - '0'; if (d < 0 || d > 9) throw new IllegalArgumentException("not a digit"); v = v * 10 + d; }
        return v;
    }

    private static void check(byte[] f, boolean xor) {
        int n = f.length, sum = 0;
        for (int i = 0; i < n - 2; i++) sum = xor ? sum ^ f[i] : sum + f[i];
        if (n != (f[2] & 255) + 5 || (f[n - 1] & 255) != 0xf6 || (byte) sum != f[n - 2]) throw new IllegalArgumentException("damaged reply");
    }
}
