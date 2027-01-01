package com.redrock.ride;

import java.io.IOException;
import java.io.Writer;

/**
 * Writes down everything that passes between the app and the Bike+ controller, for tests without a bike.
 * One line per transfer, with the milliseconds since the tape began:
 *   120 > f55259f6    sent          130 < deadbeef...   received
 *   131 < -           received an empty packet          151 < !    received nothing in time
 *   120 x f55259f6    sending failed                    # open     a new connection, or another remark
 * A tape that cannot be written stops by itself and never disturbs the ride. Plain Java, tested by test/BikeWireTest.java.
 */
final class BikeTape {
    static final String HEAD = "# switchback usb tape 1";
    private final Writer out;
    private final long start, end;
    private boolean broken;

    BikeTape(Writer w, long now, long ms) { out = w; start = now; end = now + ms; line(HEAD); }

    boolean done(long now) { return broken || now >= end; }
    void note(String s) { line("# " + s.replace('\n', ' ')); }
    void flush() { try { out.flush(); } catch (IOException e) { broken = true; } }
    void close() { broken = true; try { out.close(); } catch (IOException ignored) { } }   // a port still wrapped by it just goes on unrecorded

    /** The same port, with everything on it written down. */
    BikeWire.Port on(BikeWire.Port p) {
        return new BikeWire.Port() {
            @Override public int read(byte[] b, int ms) {
                int n = p.read(b, ms);
                line(now() - start + " < " + (n < 0 ? "!" : n == 0 ? "-" : BikeWire.hex(b, n)));
                return n;
            }
            @Override public int write(byte[] b, int ms) {
                long at = now(); int n = p.write(b, ms);
                line(at - start + (n == b.length ? " > " : " x ") + BikeWire.hex(b, b.length));
                return n;
            }
            @Override public long now() { return p.now(); }
        };
    }

    private void line(String s) {
        if (broken) return;
        try { out.write(s); out.write('\n'); } catch (IOException e) { broken = true; }
    }
}
