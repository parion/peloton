package com.redrock.ride;

import android.os.SystemClock;

/**
 * The bike as a smart trainer, independent of how an app connects to it (Wi-Fi or Bluetooth).
 * Builds the standard power / trainer messages from live bike data, and turns the app's control commands
 * (route grade, target resistance) into a Bike+ resistance level.
 */
final class Trainer {
    private final BikeUsb bike;
    private volatile Thread worker;
    volatile boolean ble, wifi;                        // an app is listening over that link
    private double crankRevs; private int lastEvent;
    // grade (%) -> resistance (0-100): res = flat + grade*span, clamped. Used only when sim is OFF (fallback).
    private volatile int flat = 34, span = 3, lastSentRes = -1;
    // Tunable "feel" model (default ON): resistance = flatBase + grade%*gradeGain (+ optional effort nudge), held at a
    // floor when stopped. Grade-driven so it's steady, not twitchy; recomputed slowly. Every knob is live-tunable via
    // RideService intents (see onStartCommand). sim off -> the old flat/span map above.
    private volatile boolean sim = true;
    private volatile double grade = 0;                 // current road grade (fraction), from FTMS sim params (0x11)
    private volatile int idleFloor = 30, flatBase = 45;// resistance when stopped; resistance on the flat
    private volatile double gradeGain = 3.0;           // + levels per 1% of grade (gentle climbs; 3% -> +9)
    private volatile double effortGain = 0.0, refPower = 120, effortCap = 10;  // optional "push harder = harder" nudge; 0 = steady flats
    private volatile long periodMs = 1500;             // recompute interval (higher = calmer)
    private volatile int rateStep = 3, deadband = 2;   // max level change per update; ignore smaller moves
    private double gEma = -999, pEma = 0;              // smoothed grade% and power

    Trainer(BikeUsb b) { bike = b; }

    /** Tune the fallback grade->resistance curve live (res = flat + grade% * span); used only when sim is off. */
    void setCal(int f, int s) { flat = Math.max(0, Math.min(100, f)); span = Math.max(0, Math.min(10, s)); }
    void setSim(boolean on) { sim = on; }
    void setFlat(int v) { if (v >= 0) flatBase = Math.max(1, Math.min(90, v)); }
    void setIdle(int v) { if (v >= 0) idleFloor = Math.max(1, Math.min(90, v)); }
    void setGradeGain(double v) { if (v >= 0) gradeGain = v; }
    void setEffort(double gain, double ref, double cap) { if (gain >= 0) effortGain = gain; if (ref >= 0) refPower = ref; if (cap >= 0) effortCap = cap; }
    void setPeriod(long ms) { if (ms > 0) periodMs = Math.max(500, ms); }

    void start() { if (worker != null) return; worker = new Thread(this::loop, "trainer"); worker.start(); }
    void stop() { worker = null; }

    private void loop() {
        long last = SystemClock.elapsedRealtime(), feel = 0;
        while (Thread.currentThread() == worker) {
            SystemClock.sleep(250);
            long now = SystemClock.elapsedRealtime(); double dt = (now - last) / 1000.0; last = now;
            int rpm = rpm();
            synchronized (this) {
                double prev = crankRevs; crankRevs += rpm / 60.0 * dt;
                if ((int) crankRevs != (int) prev) lastEvent = (int) (now * 1024 / 1000) & 0xFFFF;  // 1/1024s clock
            }
            if (sim && (ble || wifi) && !testing() && now - feel >= periodMs) { feel = now; feelStep(rpm, watts()); }
        }
    }

    /** Connection self-test: for a few seconds, send the app 77 rpm and 123 W instead of the real numbers. Never touches a recorded ride or the resistance. */
    void selfTest(int seconds) { testUntil = SystemClock.elapsedRealtime() + Math.max(0, Math.min(30, seconds)) * 1000L; }
    private volatile long testUntil;
    private boolean testing() { return SystemClock.elapsedRealtime() < testUntil; }

    private int rpm() { return testing() ? 77 : bike.live() ? bike.rpm : 0; }
    private int watts() { return testing() ? 123 : bike.live() ? Math.round(bike.watts) : 0; }

    /** Cycling Power Measurement (0x2A63): flags + power + crank revolutions + time of the last one. */
    synchronized byte[] power() {
        int w = watts(), cr = (int) crankRevs & 0xFFFF;
        return new byte[]{0x20, 0, (byte) w, (byte) (w >> 8), (byte) cr, (byte) (cr >> 8), (byte) lastEvent, (byte) (lastEvent >> 8)};
    }

    /** FTMS Indoor Bike Data (0x2AD2): flags + speed(0) + cadence + resistance + power. */
    byte[] ride() {
        int w = watts(), c2 = rpm() * 2, res = bike.live() ? bike.resistance : 0;
        return new byte[]{0x64, 0, 0, 0, (byte) c2, (byte) (c2 >> 8), (byte) res, (byte) (res >> 8), (byte) w, (byte) (w >> 8)};
    }

    /** Handle an FTMS Control Point write and return the reply to send back (0x80, command, result). */
    byte[] control(byte[] v) { return new byte[]{(byte) 0x80, v == null || v.length == 0 ? (byte) 0xff : v[0], command(v)}; }

    /** FTMS result: 0x01 success, 0x02 not supported. */
    private byte command(byte[] v) {
        if (v == null || v.length == 0) return 0x02;
        switch (v[0] & 0xff) {
            case 0x00: return 0x01;                                              // Request Control
            case 0x01: lastSentRes = -1; return 0x01;                            // Reset
            case 0x07: case 0x08: return 0x01;                                   // Start/Resume, Stop/Pause
            case 0x04:                                                           // Set Target Resistance Level (0.1 units)
                if (v.length >= 3) setRes(Math.round(s16(v, 1) / 10f)); else if (v.length >= 2) setRes(v[1] & 0xff);
                return 0x01;
            case 0x11:                                                           // Set Indoor Bike Simulation Parameters: grade at bytes 3..4 (0.01%)
                if (v.length >= 5) { float gp = s16(v, 3) / 100f; grade = gp / 100.0; if (!sim) setRes(fromGrade(gp)); }
                return 0x01;                                                      // sim mode drives resistance continuously in the loop
            default: return 0x02;
        }
    }

    private int fromGrade(float gradePct) { return Math.max(1, Math.min(90, Math.round(flat + gradePct * span))); }
    private void setRes(int level) {
        level = Math.max(0, Math.min(100, level));
        if (level != lastSentRes) { lastSentRes = level; bike.setResistance(level); }
    }

    /** Feel model: resistance = flat baseline + a gentle amount per % of grade, held at a floor when stopped, with light
     *  grade/power smoothing and an optional effort nudge. Grade changes slowly, so this stays calm (not twitchy). */
    private void feelStep(int rpm, int w) {
        if (rpm < 15) { setResSmooth(idleFloor); return; }        // stopped -> steady floor (not near-zero)
        double gPct = grade * 100.0;
        gEma = (gEma < -900) ? gPct : gEma * 0.6 + gPct * 0.4;    // smooth grade transitions
        pEma = pEma <= 0 ? w : pEma * 0.7 + w * 0.3;              // smooth power
        double effort = effortGain <= 0 ? 0
                : Math.max(-effortCap, Math.min(effortCap, (pEma - refPower) * effortGain));  // optional push-harder nudge
        int target = (int) Math.round(flatBase + gEma * gradeGain + effort);
        setResSmooth(Math.max(idleFloor, Math.min(90, target)));  // never below the idle floor
    }
    /** Move resistance toward the target gradually (deadband + rate limit) so the motor stays calm. */
    private void setResSmooth(int target) {
        int cur = lastSentRes < 0 ? (bike.live() ? bike.resistance : target) : lastSentRes;
        if (Math.abs(target - cur) < deadband) return;           // ignore tiny changes
        setRes(target > cur ? Math.min(target, cur + rateStep) : Math.max(target, cur - rateStep));
    }

    private static short s16(byte[] b, int o) { return (short) ((b[o] & 0xff) | (b[o + 1] & 0xff) << 8); }
}
