package com.redrock.ride;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/**
 * Plays a BikeTape back as if it were the controller. Each request gets the answer it got on the bike, and, like
 * firmware 4.5, a request sent before the empty packet of the last answer was collected is lost.
 * As a program it prints the readings as a table:  java Build.java replay FILE
 */
final class Replay implements BikeWire.Port {
    private static final class Line { long at; char kind; byte[] data; }
    private final List<Line> lines = new ArrayList<>();
    private final ArrayDeque<Line> ready = new ArrayDeque<>();
    private int next;
    private long now;

    /** One Replay for every connection on the tape. */
    static List<Replay> connections(List<String> text) throws IOException {
        if (text.isEmpty() || !text.get(0).equals(BikeTape.HEAD)) throw new IOException("not a usb tape");
        List<Replay> all = new ArrayList<>();
        for (String s : text.subList(1, text.size())) {
            if (s.equals("# open")) { all.add(new Replay()); continue; }
            String[] p = s.split(" ");
            if (s.startsWith("#") || p.length != 3 || all.isEmpty()) continue;   // remarks, and a last line cut short
            Line l = new Line(); l.at = Long.parseLong(p[0]); l.kind = p[1].charAt(0);
            l.data = p[2].equals("!") ? null : p[2].equals("-") ? new byte[0] : bytes(p[2]);
            all.get(all.size() - 1).lines.add(l);
        }
        for (Replay r : all) { if (!r.lines.isEmpty()) r.now = r.lines.get(0).at; r.fill(); }
        return all;
    }

    /** True when every request on the tape has been answered. */
    boolean over() { for (int i = next; i < lines.size(); i++) if (poll(lines.get(i))) return false; return true; }

    private static boolean poll(Line l) { return l.kind != '<' && Arrays.equals(l.data, BikeWire.packet(BikeWire.POLL)); }
    private void fill() { while (next < lines.size() && lines.get(next).kind == '<') ready.add(lines.get(next++)); }

    @Override public int read(byte[] b, int ms) {
        Line l = ready.poll();
        if (l == null || l.data == null) { now = Math.max(now + ms, l == null ? 0 : l.at); return -1; }
        now = Math.max(now, l.at);
        System.arraycopy(l.data, 0, b, 0, l.data.length);
        return l.data.length;
    }

    @Override public int write(byte[] b, int ms) {
        if (b.length != 4) return b.length;                              // a motor step: it has no answer
        boolean busy = false; for (Line l : ready) busy |= l.data != null && l.data.length == 0;
        ready.clear();
        while (next < lines.size()) {
            Line l = lines.get(next++);
            if (l.kind == '<' || !Arrays.equals(l.data, b)) continue;
            now = Math.max(now, l.at); fillPastMotor(); if (busy) ready.clear();
            return l.kind == 'x' ? -1 : b.length;
        }
        return -1;
    }

    /** Answers to this request, up to the next one. A motor step in between does not end them. */
    private void fillPastMotor() { fill(); while (next < lines.size() && lines.get(next).data.length == 5) { next++; fill(); } }

    @Override public long now() { return now; }

    static byte[] bytes(String hex) {
        byte[] b = new byte[hex.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        return b;
    }

    public static void main(String[] a) throws Exception {
        System.out.println("connection,ms,watts,rpm,resistance,knob");
        int n = 0;
        for (Replay r : connections(Files.readAllLines(Path.of(a[0])))) {
            n++; BikeWire w = new BikeWire(r, 64);
            try {
                System.err.println("connection " + n + ": firmware " + w.open());
                while (!r.over()) { BikeWire.Reading x = w.poll(); if (x != null) System.out.println(n + "," + r.now() + "," + x.watts + "," + x.rpm + "," + x.resistance + "," + x.knob); }
            } catch (IOException e) { System.err.println("connection " + n + " ended: " + e.getMessage()); }
        }
    }
}
