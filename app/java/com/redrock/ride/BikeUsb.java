package com.redrock.ride;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import java.util.Arrays;

/**
 * Reads the Peloton Bike+ directly over USB — our own code, no helper app, no Peloton service.
 * On an original Bike there is no such controller, so BikeSerial takes over.
 * The controller is a CDC serial device (vendor 0x317e, product 0xa005) at 115200 baud. We send an
 * identify packet to open a session, then poll for a 256-byte status frame carrying power, cadence
 * and resistance. The same link can also set the resistance motor (setResistance).
 * Protocol adapted from AfferFree (MIT), github.com/doudar/AfferFree.
 */
final class BikeUsb {
    interface Listener { void onReading(float watts, int rpm, int resistance); }

    private static final int VID = 0x317e, PID = 0xa005, BAUD = 115200, SIZE = 256, TIMEOUT = 150;
    private static final int H_IDENTIFY = 0xdeadfeed, H_STATUS = 0xdeadbeef, TRAILER = 0xccddeeff;
    private static final String PERM = "com.redrock.ride.USB";

    private final Context ctx;
    private final Listener listener;
    private final UsbManager um;
    private volatile boolean running;
    private long askedAt;

    volatile float watts;
    volatile int rpm, resistance, knob;
    volatile long at;
    volatile String error = "Looking for the bike";
    private final ResLimiter limiter = new ResLimiter();   // caps and ramps everything sent to the motor

    /** Ask for a resistance level. ResLimiter caps it and moves there in small steps. */
    void setResistance(int level) { limiter.request(level); }
    /** The + and - buttons: one level per tap, and only while the bike answers. */
    void nudge(int by) { if (live() && motor) limiter.nudge(by > 0 ? 1 : -1, SystemClock.elapsedRealtime(), resistance); }
    int wanted() { return live() && motor ? limiter.wanted() : -1; }
    /** False on the original Bike, whose knob is not motorised. */
    volatile boolean motor;

    private final BroadcastReceiver perm = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { /* retried in loop via hasPermission */ }
    };

    BikeUsb(Context c, Listener l) { ctx = c; listener = l; um = (UsbManager) c.getSystemService(Context.USB_SERVICE); }

    void start() { if (running) return; running = true; ctx.registerReceiver(perm, new IntentFilter(PERM)); new Thread(this::loop, "bike-usb").start(); }
    void stop() { running = false; try { ctx.unregisterReceiver(perm); } catch (IllegalArgumentException ignored) { } }
    private volatile long simUntil;
    /** Pretend readings for a while, for testing a tablet that is not on a bike. Real hardware always wins. */
    void simulate(int seconds) { simUntil = SystemClock.elapsedRealtime() + seconds * 1000L; }
    boolean simulating() { return SystemClock.elapsedRealtime() < simUntil && find() == null; }
    boolean live() { return at != 0 && SystemClock.elapsedRealtime() - at < 2000; }

    private UsbDevice find() {
        for (UsbDevice d : um.getDeviceList().values()) if (d.getVendorId() == VID && d.getProductId() == PID) return d;
        return null;
    }

    private void loop() {
        while (running) {
            UsbDevice dev = find();
            if (dev == null && BikeSerial.present(ctx)) {             // the original Bike: readings only, the knob is manual
                error = ""; motor = false;
                try { new BikeSerial(ctx).run(() -> running, (w, c, r) -> { watts = w; rpm = c; resistance = knob = r; at = SystemClock.elapsedRealtime(); limiter.cancel(); listener.onReading(w, c, r); }); }
                catch (Exception e) { error = "Bike link dropped, reconnecting"; Log.w("RedRock", "serial " + e.getMessage()); SystemClock.sleep(1000); }
                continue;
            }
            if (dev == null && simulating()) {
                double t = SystemClock.elapsedRealtime() / 1000.0; error = "";
                watts = (float) (150 + 40 * Math.sin(t / 7)); rpm = (int) (85 + 5 * Math.sin(t / 5)); at = SystemClock.elapsedRealtime();
                if (!motor) { motor = true; limiter.cancel(); resistance = 42; }
                int pr = limiter.next(at, resistance); if (pr >= 0) resistance = pr; knob = resistance;   // a pretend motor, so the buttons can be tried
                listener.onReading(watts, rpm, resistance); SystemClock.sleep(90); continue;
            }
            if (dev == null) { motor = false; error = "Bike controller not found"; SystemClock.sleep(1500); continue; }
            if (!um.hasPermission(dev)) {
                if (SystemClock.elapsedRealtime() - askedAt > 4000) {
                    askedAt = SystemClock.elapsedRealtime();
                    int fl = (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0) | PendingIntent.FLAG_UPDATE_CURRENT;
                    um.requestPermission(dev, PendingIntent.getBroadcast(ctx, 0, new Intent(PERM).setPackage(ctx.getPackageName()), fl));
                }
                error = "Allow USB access to the bike"; SystemClock.sleep(600); continue;
            }
            try { read(dev); }
            catch (Exception e) { error = "Bike link dropped, reconnecting"; Log.w("RedRock", "usb " + e.getMessage()); SystemClock.sleep(900); }
        }
    }

    private void read(UsbDevice dev) throws Exception {
        UsbInterface ctrl = iface(dev, UsbConstants.USB_CLASS_COMM), data = iface(dev, UsbConstants.USB_CLASS_CDC_DATA);
        UsbEndpoint in = endpoint(data, UsbConstants.USB_DIR_IN), out = endpoint(data, UsbConstants.USB_DIR_OUT);
        UsbDeviceConnection c = um.openDevice(dev);
        if (c == null) throw new Exception("could not open controller");
        try {
            if (!c.claimInterface(ctrl, true) || !c.claimInterface(data, true)) throw new Exception("USB interface busy");
            byte[] coding = {(byte) BAUD, (byte) (BAUD >> 8), (byte) (BAUD >> 16), (byte) (BAUD >> 24), 0, 0, 8};
            if (c.controlTransfer(0x21, 0x20, 0, ctrl.getId(), coding, coding.length, TIMEOUT) < 0) throw new Exception("set line coding failed");
            c.controlTransfer(0x21, 0x22, 3, ctrl.getId(), null, 0, TIMEOUT);

            byte[] acc = new byte[2048]; int[] len = {0};
            limiter.cancel();                                         // never replay a request from before the link dropped
            drain(c, in, acc, len);
            send(c, out, packet(0x0026));                             // identify: open a session
            byte[] id = frame(c, in, acc, len, H_IDENTIFY);
            Log.i("RedRock", "identified bike, fw " + (be(id, 24) >>> 16) + "." + (be(id, 24) & 0xffff));
            boolean first = true;
            error = ""; motor = true;
            while (running && um.hasPermission(dev)) {
                send(c, out, packet(0x5259));                        // poll for a status frame
                byte[] f = frame(c, in, acc, len, H_STATUS);
                if (be(f, 252) != TRAILER) continue;
                int r = be(f, 32), res = be(f, 36), tgt = be(f, 40), praw = be(f, 68);
                if (r < 0 || r > 250 || res < 0 || res > 100 || praw < 0 || praw > 250000) continue;
                watts = praw / 100f; rpm = r; resistance = res; knob = tgt; at = SystemClock.elapsedRealtime();
                listener.onReading(watts, rpm, resistance);
                if (first) { first = false; Log.i("RedRock", "first reading: " + watts + " W, " + rpm + " rpm, resistance " + resistance); }
                int pr = limiter.next(at, resistance);                                   // drive the resistance motor: F5 64 59 F6 <level>
                if (pr >= 0) { try { c.bulkTransfer(out, new byte[]{(byte) 0xf5, 0x64, 0x59, (byte) 0xf6, (byte) pr}, 5, TIMEOUT); } catch (Exception ignored) { } }
                SystemClock.sleep(90);
            }
        } finally { c.close(); }
    }

    private static void send(UsbDeviceConnection c, UsbEndpoint out, byte[] b) throws Exception {
        int n = c.bulkTransfer(out, b, b.length, TIMEOUT);
        if (n != b.length) throw new Exception("write failed, sent " + n + " of " + b.length);
    }

    private void drain(UsbDeviceConnection c, UsbEndpoint in, byte[] acc, int[] len) {
        byte[] b = new byte[in.getMaxPacketSize()]; long end = SystemClock.elapsedRealtime() + 150;
        while (SystemClock.elapsedRealtime() < end) if (c.bulkTransfer(in, b, b.length, 30) <= 0) break;
        len[0] = 0;
    }

    /** Return the next 256-byte frame that begins with the given header, resyncing past partial data. */
    private byte[] frame(UsbDeviceConnection c, UsbEndpoint in, byte[] acc, int[] len, int header) throws Exception {
        byte[] part = new byte[in.getMaxPacketSize()];
        long end = SystemClock.elapsedRealtime() + 500;
        while (true) {
            for (int i = 0; i + SIZE <= len[0]; i++) {
                if (be(acc, i) == header) {
                    byte[] f = Arrays.copyOfRange(acc, i, i + SIZE);
                    int keep = len[0] - (i + SIZE); System.arraycopy(acc, i + SIZE, acc, 0, keep); len[0] = keep;
                    // A reply is exactly four full packets, so the controller ends it with an empty one. Until that is
                    // collected it is still busy sending, and its answer to the next request is lost (seen on firmware 4.5).
                    if (keep == 0) { int n = c.bulkTransfer(in, part, part.length, 20); if (n > 0) { System.arraycopy(part, 0, acc, 0, n); len[0] = n; } }
                    return f;
                }
            }
            if (len[0] > acc.length - part.length) { int keep = SIZE; System.arraycopy(acc, len[0] - keep, acc, 0, keep); len[0] = keep; }
            long left = end - SystemClock.elapsedRealtime();
            int n = left <= 0 ? -1 : c.bulkTransfer(in, part, part.length, (int) left);
            if (n < 0) {
                StringBuilder h = new StringBuilder(); for (int i = 0; i < Math.min(len[0], 48); i++) h.append(String.format("%02x", acc[i] & 255));
                Log.w("RedRock", "no " + Integer.toHexString(header) + " frame, got[" + len[0] + "]=" + h);
                throw new Exception("frame timeout");
            }
            System.arraycopy(part, 0, acc, len[0], n); len[0] += n;
        }
    }

    private static byte[] packet(int pair) { return new byte[]{(byte) 0xf5, (byte) (pair >> 8), (byte) pair, (byte) 0xf6}; }
    private static int be(byte[] b, int o) { return (b[o] & 255) << 24 | (b[o + 1] & 255) << 16 | (b[o + 2] & 255) << 8 | b[o + 3] & 255; }
    private static UsbInterface iface(UsbDevice d, int kind) throws Exception {
        for (int i = 0; i < d.getInterfaceCount(); i++) if (d.getInterface(i).getInterfaceClass() == kind) return d.getInterface(i);
        throw new Exception("missing USB interface " + kind);
    }
    private static UsbEndpoint endpoint(UsbInterface p, int dir) throws Exception {
        for (int i = 0; i < p.getEndpointCount(); i++) { UsbEndpoint e = p.getEndpoint(i); if (e.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK && e.getDirection() == dir) return e; }
        throw new Exception("missing USB endpoint");
    }
}
