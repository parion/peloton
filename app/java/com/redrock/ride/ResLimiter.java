package com.redrock.ride;

/**
 * The only way to the Bike+ resistance motor. Every request, whether from the screen, adb, Wi-Fi or Bluetooth, is
 * capped at MAX and reached in small steps, so nothing can slam the brake on or drop the load under a rider.
 * Plain Java with no Android classes, so test/ResLimiterTest.java can run it on a computer.
 */
final class ResLimiter {
    static final int MAX = 90, UP = 3, DOWN = 10;   // highest level; most levels per step when rising and falling
    static final long STEP_MS = 500, FRESH_MS = 2000;

    private int target = -1, sent = -1;
    private long at;

    /** Ask for a level. Negative means "no request" and is ignored. */
    synchronized void request(int level) { if (level >= 0) target = Math.min(MAX, level); }

    /** Move by a few levels from where the motor is going, or from where it is now. For the + and - buttons. */
    synchronized void nudge(int by, long now, int current) {
        int from = target >= 0 ? target : sent >= 0 && now - at < FRESH_MS ? sent : current;
        request(Math.max(0, from + by));
    }

    /** The level it is heading for, or -1 when there is no request. */
    synchronized int wanted() { return target; }

    /** Forget any request, for example after the bike link dropped. */
    synchronized void cancel() { target = -1; sent = -1; }

    /** The level to send to the motor now, or -1 for nothing. current is the level the bike reports. */
    synchronized int next(long now, int current) {
        if (target < 0 || (sent >= 0 && now - at < STEP_MS)) return -1;
        int from = sent >= 0 && now - at < FRESH_MS ? sent : current;   // the motor lags, so trust our last step while it is recent
        int level = target > from ? Math.min(target, from + UP) : Math.max(target, from - DOWN);
        if (level == target) target = -1;
        sent = level; at = now;
        return level;
    }
}
