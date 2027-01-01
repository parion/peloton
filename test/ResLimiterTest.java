package com.redrock.ride;

/** Run with: java Build.java test */
public class ResLimiterTest {
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); System.out.println("ok  " + what); }

    /** Polls like BikeUsb does, every 90 ms, with a motor that follows at once. Returns the final level. */
    static int run(ResLimiter l, int level, int ms) {
        int lastSent = level; long lastAt = -10000;
        for (long t = 100000; t < 100000 + ms; t += 90) {
            int n = l.next(t, level);
            if (n < 0) continue;
            if (n < 0 || n > ResLimiter.MAX) throw new AssertionError("sent " + n);
            if (n - lastSent > ResLimiter.UP || lastSent - n > ResLimiter.DOWN) throw new AssertionError("jump " + lastSent + " -> " + n);
            if (t - lastAt < ResLimiter.STEP_MS) throw new AssertionError("steps too close");
            lastSent = level = n; lastAt = t;
        }
        return level;
    }

    public static void main(String[] a) {
        ResLimiter l = new ResLimiter();
        check(l.next(0, 40) == -1, "no request, nothing sent");
        l.request(-1); check(l.next(0, 40) == -1, "negative request ignored");
        l.request(100); check(run(l, 30, 60000) == 90, "100 is capped at 90 and ramped");
        l = new ResLimiter(); l.request(0); check(run(l, 80, 60000) == 0, "release is ramped to 0");
        l = new ResLimiter(); l.request(90); check(run(l, 30, 1000) <= 36, "one second raises at most two steps");
        l = new ResLimiter(); l.request(90); l.next(1000, 30); l.cancel(); check(l.next(5000, 30) == -1, "cancel drops the request");
        l = new ResLimiter(); l.request(90); l.next(1000, 30); l.request(20); check(run(l, 33, 60000) == 20, "a newer request replaces the old one");
        l = new ResLimiter(); for (int i = 0; i < 5; i++) l.nudge(1, 1000, 30); check(l.wanted() == 35 && run(l, 30, 60000) == 35, "five taps up raise five levels");
        l = new ResLimiter(); l.nudge(1, 1000, 30); l.next(1000, 30); l.nudge(1, 1100, 30); check(l.wanted() == 32, "a tap counts from the last step while the motor lags");
        l = new ResLimiter(); for (int i = 0; i < 200; i++) l.nudge(1, 1000, 30); check(run(l, 30, 60000) == 90, "holding the button stops at 90");
        l = new ResLimiter(); for (int i = 0; i < 200; i++) l.nudge(-1, 1000, 30); check(run(l, 30, 60000) == 0, "holding the other one stops at 0");
    }
}
