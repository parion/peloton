package com.redrock.ride;

import java.io.IOException;
import java.util.Arrays;

/**
 * What is said on the wire to the Bike+ controller: open a session, poll for status frames, drive the motor.
 * BikeUsb supplies the real USB port, BikeTape records one, and test/ has pretend ones.
 * Plain Java with no Android classes, so test/BikeWireTest.java can run it on a computer.
 * Protocol adapted from AfferFree (MIT), github.com/doudar/AfferFree.
 */
final class BikeWire {
    /** A pair of bulk endpoints and a clock. Like Android's bulkTransfer: bytes moved, 0 for an empty packet, negative for nothing. */
    interface Port {
        int read(byte[] into, int timeoutMs);
        int write(byte[] b, int timeoutMs);
        long now();
    }

    static final class Reading {
        final float watts; final int rpm, resistance, knob;
        Reading(float w, int c, int r, int k) { watts = w; rpm = c; resistance = r; knob = k; }
    }

    static final int SIZE = 256, TIMEOUT = 150, IDENTIFY = 0x0026, POLL = 0x5259;
    static final int H_IDENTIFY = 0xdeadfeed, H_STATUS = 0xdeadbeef, TRAILER = 0xccddeeff;

    private final Port port;
    private final int packet;                       // the endpoint's largest packet
    private final byte[] acc = new byte[2048];      // received, not yet used
    private int len;

    BikeWire(Port p, int maxPacket) { port = p; packet = maxPacket; }

    /** Opens a session. Returns the controller's firmware version. */
    String open() throws IOException {
        byte[] b = new byte[packet]; long end = port.now() + 150;
        while (port.now() < end) if (port.read(b, 30) <= 0) break;   // throw away what an earlier session left behind
        len = 0;
        send(packet(IDENTIFY));
        byte[] id = frame(H_IDENTIFY);
        return (be(id, 24) >>> 16) + "." + (be(id, 24) & 0xffff);
    }

    /** Asks for one status frame. Null when the frame is damaged or its numbers cannot be true. */
    Reading poll() throws IOException { send(packet(POLL)); return parse(frame(H_STATUS)); }

    static Reading parse(byte[] f) {
        if (be(f, 252) != TRAILER) return null;
        int rpm = be(f, 32), res = be(f, 36), knob = be(f, 40), power = be(f, 68);
        if (rpm < 0 || rpm > 250 || res < 0 || res > 100 || power < 0 || power > 250000) return null;
        return new Reading(power / 100f, rpm, res, knob);
    }

    /** Sends the limiter's next step, if there is one. Takes the limiter and not a level, so nothing can go around it. */
    void drive(ResLimiter limiter, int current) {
        int level = limiter.next(port.now(), current);
        if (level >= 0) port.write(new byte[]{(byte) 0xf5, 0x64, 0x59, (byte) 0xf6, (byte) level}, TIMEOUT);
    }

    private void send(byte[] b) throws IOException {
        int n = port.write(b, TIMEOUT);
        if (n != b.length) throw new IOException("write failed, sent " + n + " of " + b.length);
    }

    /** Return the next 256-byte frame that begins with the given header, resyncing past partial data. */
    private byte[] frame(int header) throws IOException {
        byte[] part = new byte[packet];
        long end = port.now() + 500;
        while (true) {
            for (int i = 0; i + SIZE <= len; i++) {
                if (be(acc, i) == header) {
                    byte[] f = Arrays.copyOfRange(acc, i, i + SIZE);
                    int keep = len - (i + SIZE); System.arraycopy(acc, i + SIZE, acc, 0, keep); len = keep;
                    // A reply is exactly four full packets, so the controller ends it with an empty one. Until that is
                    // collected it is still busy sending, and its answer to the next request is lost (seen on firmware 4.5).
                    if (keep == 0) { int n = port.read(part, 20); if (n > 0) { System.arraycopy(part, 0, acc, 0, n); len = n; } }
                    return f;
                }
            }
            if (len > acc.length - part.length) { System.arraycopy(acc, len - SIZE, acc, 0, SIZE); len = SIZE; }
            long left = end - port.now();
            int n = left <= 0 ? -1 : port.read(part, (int) left);
            if (n < 0) throw new IOException("frame timeout, no " + Integer.toHexString(header) + " frame, got[" + len + "]=" + hex(acc, Math.min(len, 48)));
            System.arraycopy(part, 0, acc, len, n); len += n;
        }
    }

    static byte[] packet(int pair) { return new byte[]{(byte) 0xf5, (byte) (pair >> 8), (byte) pair, (byte) 0xf6}; }
    static int be(byte[] b, int o) { return (b[o] & 255) << 24 | (b[o + 1] & 255) << 16 | (b[o + 2] & 255) << 8 | b[o + 3] & 255; }
    static String hex(byte[] b, int n) {
        StringBuilder s = new StringBuilder(n * 2);
        for (int i = 0; i < n; i++) s.append(Character.forDigit(b[i] >> 4 & 15, 16)).append(Character.forDigit(b[i] & 15, 16));
        return s.toString();
    }
}
