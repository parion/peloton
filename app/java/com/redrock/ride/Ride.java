package com.redrock.ride;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** One ride, sampled once per second of pedalling. Workout time only advances while the rider is moving. */
final class Ride {
    static final int MAX = 6 * 3600;
    static final int VERSION = 2;   // format of full(); raise it when the meaning of a field changes
    final long startedAt;
    final JSONObject session;       // {id, v, cfg} of the session module running this ride, or null
    final boolean sim;              // made with pretend readings, so never part of anyone's history
    volatile boolean ended;
    final String name;
    final JSONArray steps;
    final int ftp;
    final double kg;
    final String user;
    final short[] w = new short[MAX], c = new short[MAX], r = new short[MAX], h = new short[MAX];
    int n, maxW, maxH;
    double joules, metres, sumW, sumC, sumH; int hrN;
    boolean paused, still = true;
    private int idle;
    private volatile int curHr;
    private double accW, accC, accR; private int acc;

    /** A stretch of the ride with one song playing: n seconds from second "at" on. */
    private static final class Song { final String id, title, artist; final int at; int n; Song(String id, String title, String artist, int at) { this.id = id; this.title = title; this.artist = artist; this.at = at; } }
    private final java.util.List<Song> songs = new java.util.ArrayList<>();
    private volatile Music.Track playing;

    /** A new ride, or one picked up again from its saved document (then "id" and the samples are there). */
    Ride(JSONObject o) {
        startedAt = o.optLong("id", System.currentTimeMillis());
        session = o.optJSONObject("session");
        sim = o.optBoolean("sim", false);
        name = o.optString("name", "Free ride");
        steps = o.optJSONArray("steps") == null ? new JSONArray() : o.optJSONArray("steps");
        ftp = o.optInt("ftp", 0);
        kg = o.optDouble("kg", 75);
        user = o.optString("user", "");
        JSONArray a = o.optJSONArray("w"), b = o.optJSONArray("c"), d = o.optJSONArray("r"), e = o.optJSONArray("h");
        if (a != null) { for (int i = 0; i < Math.min(a.length(), MAX); i++) add(a.optInt(i), b.optInt(i), d.optInt(i), e.optInt(i)); metres = o.optDouble("m", metres); }
        JSONArray g = o.optJSONArray("songs");
        for (int i = 0; g != null && i < g.length(); i++) { JSONObject s = g.optJSONObject(i); Song x = new Song(s.optString("id"), s.optString("title"), s.optString("artist"), s.optInt("at")); x.n = Math.min(s.optInt("n"), n - x.at); if (x.n > 0) songs.add(x); }
    }

    private void add(double p, double cad, double res, int bpm) {
        w[n] = (short) Math.round(p); c[n] = (short) Math.round(cad); r[n] = (short) Math.round(res); h[n] = (short) bpm; n++;
        maxW = Math.max(maxW, (int) Math.round(p));
        if (bpm > 0) { sumH += bpm; hrN++; if (bpm > maxH) maxH = bpm; }
        joules += p; sumW += p; sumC += cad; metres += speed(p, kg + 9);
    }

    /** Samples from second "from" on, for the session engine. */
    synchronized String since(int from) {
        try {
            JSONArray a = new JSONArray(), b = new JSONArray(), d = new JSONArray(), e = new JSONArray();
            for (int i = Math.max(0, from); i < n; i++) { a.put(w[i]); b.put(c[i]); d.put(r[i]); e.put(h[i]); }
            return new JSONObject().put("id", startedAt).put("w", a).put("c", b).put("r", d).put("h", e).toString();
        } catch (JSONException x) { return "null"; }
    }

    synchronized void reading(float watts, int rpm, int res) { accW += watts; accC += rpm; accR += res; acc++; }

    /** Current heart rate from the strap, sampled once per second by the service. 0 = no strap. */
    void hr(int bpm) { curHr = bpm; }

    /** The song playing now, or null. */
    void song(Music.Track t) { playing = t; }

    private void addSong() {
        Music.Track t = playing; if (t == null) return;
        Song l = songs.isEmpty() ? null : songs.get(songs.size() - 1);
        if (l == null || !l.id.equals(t.id) || l.at + l.n != n - 1) songs.add(l = new Song(t.id, t.title, t.artist, n - 1));
        l.n++;
    }

    /** Every song with its average and its strongest full minute in watts, 0 when it did not last a minute. */
    private JSONArray songs() throws JSONException {
        JSONArray out = new JSONArray();
        for (Song s : songs) {
            long all = 0, minute = 0, best = 0;
            for (int i = 0; i < s.n; i++) { int p = w[s.at + i]; all += p; minute += p; if (i >= 60) minute -= w[s.at + i - 60]; if (i >= 59) best = Math.max(best, minute); }
            out.put(new JSONObject().put("at", s.at).put("n", s.n).put("id", s.id).put("title", s.title).put("artist", s.artist).put("avg", Math.round(all / (double) s.n)).put("best", Math.round(best / 60.0)));
        }
        return out;
    }

    synchronized void second() {
        if (acc == 0) { still = true; return; }          // no fresh sensor data: never invent a sample
        double p = accW / acc, cad = accC / acc, res = accR / acc;
        accW = accC = accR = 0; acc = 0;
        if (paused) return;
        idle = cad < 1 ? idle + 1 : 0;
        still = idle >= 3 || (n == 0 && cad < 1);
        if (still || n >= MAX) return;
        add(p, cad, res, curHr); addSong();
    }

    /** Flat-road speed estimate in m/s for a given power. */
    static double speed(double p, double mass) {
        if (p <= 0) return 0;
        double lo = 0, hi = 30;
        for (int i = 0; i < 30; i++) { double v = (lo + hi) / 2; if (0.005 * mass * 9.81 * v + 0.5 * 1.2 * 0.32 * v * v * v > p) hi = v; else lo = v; }
        return lo;
    }

    int planned() { int s = 0; for (int i = 0; i < steps.length(); i++) s += steps.optJSONObject(i).optInt("d"); return s; }

    /** {index, seconds left, target watts, cue}, or null when free riding or the plan is finished. */
    JSONObject step() throws JSONException {
        int t = n;
        for (int i = 0; i < steps.length(); i++) {
            JSONObject s = steps.getJSONObject(i); int d = s.getInt("d");
            if (t < d) {
                double a = s.optDouble("a", 0), b = s.optDouble("b", a);
                return new JSONObject().put("i", i).put("left", d - t).put("d", d)
                    .put("target", (int) Math.round(ftp * (a + (b - a) * t / d) / 100)).put("rpm", s.optInt("rpm")).put("cue", s.optString("cue"));
            }
            t -= d;
        }
        return null;
    }

    synchronized JSONObject summary() throws JSONException {
        JSONObject o = new JSONObject();
        if (session != null) o.put("session", new JSONObject().put("id", session.optString("id")));
        if (sim) o.put("sim", true);
        return o.put("v", VERSION).put("id", startedAt).put("name", name).put("t", n).put("kj", joules / 1000).put("m", metres)
            .put("avgW", n == 0 ? 0 : sumW / n).put("maxW", maxW).put("avgC", n == 0 ? 0 : sumC / n)
            .put("avgHr", hrN == 0 ? 0 : sumH / hrN).put("maxHr", maxH).put("ftp", ftp).put("user", user).put("kg", kg);
    }

    synchronized JSONObject full() throws JSONException {
        JSONObject o = summary(); JSONArray a = new JSONArray(), b = new JSONArray(), d = new JSONArray(), e = new JSONArray();
        for (int i = 0; i < n; i++) { a.put(w[i]); b.put(c[i]); d.put(r[i]); e.put(h[i]); }
        if (session != null) o.put("session", session);
        if (!songs.isEmpty()) o.put("songs", songs());
        return o.put("w", a).put("c", b).put("r", d).put("h", e).put("steps", steps);
    }
}
