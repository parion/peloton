package com.redrock.ride;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.*;

/** Run with: java Build.java test. Recordings from the bike in test/captures are played back too. */
public class BikeWireTest {
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); System.out.println("ok  " + what); }
    interface Risky { void run() throws Exception; }
    static String fails(Risky r) throws Exception { try { r.run(); } catch (IOException e) { return e.getMessage(); } return "no failure"; }

    /** A made-up controller that behaves like firmware 4.5, as far as we know it. */
    static class Pretend implements BikeWire.Port {
        final ArrayDeque<byte[]> out = new ArrayDeque<>();
        final List<Integer> motor = new ArrayList<>(); final List<Long> motorAt = new ArrayList<>();
        long now = 5000; int watts10 = 15550, rpm = 85, res = 40, packet = 64, trailer = BikeWire.TRAILER; boolean silent, shortWrite;

        byte[] frame(int header) {
            byte[] f = new byte[256];
            put(f, 0, header); put(f, 252, trailer);
            if (header == BikeWire.H_IDENTIFY) put(f, 24, 4 << 16 | 5); else { put(f, 32, rpm); put(f, 36, res); put(f, 40, res); put(f, 68, watts10); }
            return f;
        }
        static void put(byte[] b, int o, int v) { for (int i = 0; i < 4; i++) b[o + i] = (byte) (v >> 24 - 8 * i); }
        void answer(byte[] f) { for (int i = 0; i < f.length; i += packet) out.add(Arrays.copyOfRange(f, i, Math.min(f.length, i + packet))); if (f.length % 64 == 0) out.add(new byte[0]); }

        @Override public int read(byte[] b, int ms) { byte[] p = out.poll(); if (p == null) { now += ms; return -1; } now++; System.arraycopy(p, 0, b, 0, p.length); return p.length; }
        @Override public int write(byte[] b, int ms) {
            now++;
            if (shortWrite) return 2;
            if (b.length == 5) { motor.add((int) b[4]); motorAt.add(now); res = b[4]; return 5; }
            if (!silent && out.isEmpty()) answer(frame(b[1] == 0x52 ? BikeWire.H_STATUS : BikeWire.H_IDENTIFY));   // still sending: the request is lost
            return b.length;
        }
        @Override public long now() { return now; }
    }

    static List<String> ride(BikeWire w, int polls) throws IOException {
        List<String> got = new ArrayList<>(); got.add(w.open());
        for (int i = 0; i < polls; i++) { BikeWire.Reading r = w.poll(); got.add(r.watts + " " + r.rpm + " " + r.resistance + " " + r.knob); }
        return got;
    }

    public static void main(String[] a) throws Exception {
        List<String> got = ride(new BikeWire(new Pretend(), 64), 50);
        check(got.get(0).equals("4.5") && got.get(50).equals("155.5 85 40 40"), "opens a session, and 50 requests in a row are answered");

        Pretend p = new Pretend(); p.out.add(new byte[]{1, 2, 3}); p.out.add(new byte[0]);
        check(ride(new BikeWire(p, 64), 2).size() == 3, "leftovers from an earlier session are thrown away");
        p = new Pretend(); BikeWire w = new BikeWire(p, 64); w.open(); p.packet = 50;
        check(w.poll().rpm == 85 && w.poll().rpm == 85, "a frame in odd pieces is put together");
        p = new Pretend(); w = new BikeWire(p, 64); w.open(); byte[] noisy = new byte[263]; System.arraycopy(p.frame(BikeWire.H_STATUS), 0, noisy, 7, 256); p.silent = true; p.answer(noisy);
        check(w.poll().resistance == 40, "a frame behind noise is found");

        p = new Pretend(); w = new BikeWire(p, 64); w.open();
        p.trailer = 0; check(w.poll() == null, "a damaged frame gives no reading"); p.trailer = BikeWire.TRAILER;
        p.rpm = 251; check(w.poll() == null, "251 rpm is not believed"); p.rpm = 85;
        p.res = 101; check(w.poll() == null, "resistance 101 is not believed"); p.res = 40;
        p.watts10 = -1; check(w.poll() == null, "negative power is not believed"); p.watts10 = 0;
        check(w.poll().watts == 0, "and the next good frame is used");

        Pretend q = p; BikeWire v = w; q.silent = true; long from = q.now;
        check(fails(v::poll).startsWith("frame timeout") && q.now - from < 600, "a silent controller is given up on in half a second");
        q.shortWrite = true; check(fails(v::poll).startsWith("write failed"), "a failed write is reported");

        p = new Pretend(); w = new BikeWire(p, 64); w.open(); ResLimiter l = new ResLimiter(); l.request(100);
        for (int i = 0; i < 300; i++) { w.drive(l, w.poll().resistance); p.now += 90; }
        boolean gentle = true; int was = 40; for (int i = 0; i < p.motor.size(); i++) { gentle &= p.motor.get(i) - was <= ResLimiter.UP && (i == 0 || p.motorAt.get(i) - p.motorAt.get(i - 1) >= ResLimiter.STEP_MS); was = p.motor.get(i); }
        check(gentle && was == ResLimiter.MAX, "the motor only gets the limiter's small steps, up to 90");

        StringWriter text = new StringWriter(); p = new Pretend(); BikeTape tape = new BikeTape(text, p.now, 60000); tape.note("open");
        w = new BikeWire(tape.on(p), 64); l = new ResLimiter(); l.request(60);
        List<String> live = new ArrayList<>(List.of(w.open())), again = new ArrayList<>();
        for (int i = 0; i < 40; i++) { p.rpm = 60 + i; BikeWire.Reading r = w.poll(); live.add(r.rpm + " " + r.resistance); w.drive(l, r.resistance); p.now += 90; }
        List<String> lines = List.of(text.toString().split("\n"));
        Replay r = Replay.connections(lines).get(0); w = new BikeWire(r, 64); again.add(w.open());
        while (!r.over()) { BikeWire.Reading x = w.poll(); again.add(x.rpm + " " + x.resistance); }
        check(live.equals(again), "a recording plays back the same readings");
        Replay hasty = Replay.connections(lines).get(0); byte[] b = new byte[64];
        hasty.write(BikeWire.packet(BikeWire.IDENTIFY), 1); for (int i = 0; i < 4; i++) hasty.read(b, 1);
        hasty.write(BikeWire.packet(BikeWire.POLL), 1); check(hasty.read(b, 1) < 0, "played back, a request before the empty packet is lost too");

        check(!tape.done(60000) && tape.done(66000), "a recording ends on time");
        Writer full = new Writer() { public void write(char[] c, int o, int n) throws IOException { throw new IOException("full"); } public void flush() { } public void close() { } };
        tape = new BikeTape(full, 0, 60000); check(tape.done(1) && ride(new BikeWire(tape.on(new Pretend()), 64), 5).size() == 6, "a full disk ends the recording, not the ride");

        Path dir = Path.of("test/captures"); List<Path> tapes = List.of();
        if (Files.isDirectory(dir)) try (Stream<Path> s = Files.list(dir)) { tapes = s.filter(f -> f.toString().endsWith(".txt")).sorted().toList(); }
        for (Path f : tapes) {
            int n = 0, bad = 0;
            for (Replay c : Replay.connections(Files.readAllLines(f))) {
                w = new BikeWire(c, 64);
                try { w.open(); while (!c.over()) if (w.poll() == null) bad++; else n++; } catch (IOException e) { System.out.println("    " + f.getFileName() + ": " + e.getMessage()); }
            }
            check(n > 0 && bad * 100 <= n, f.getFileName() + ": " + n + " readings, " + bad + " not believed");
        }
        if (tapes.isEmpty()) System.out.println("--  no recordings in test/captures yet: scripts/record-bike.sh makes one");
    }
}
