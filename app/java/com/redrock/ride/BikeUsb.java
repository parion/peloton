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
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;

/**
 * Reads the Peloton Bike+ directly over USB — our own code, no helper app, no Peloton service.
 * On an original Bike there is no such controller, so BikeSerial takes over.
 * The controller is a CDC serial device (vendor 0x317e, product 0xa005) at 115200 baud. We send an
 * identify packet to open a session, then poll for a 256-byte status frame carrying power, cadence
 * and resistance. The same link can also set the resistance motor (setResistance).
 * This class finds and opens the device; what is said on the wire is in BikeWire.
 */
final class BikeUsb {
    interface Listener { void onReading(float watts, int rpm, int resistance); }

    private static final int VID = 0x317e, PID = 0xa005, BAUD = 115200, TIMEOUT = 150;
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
            changeTape();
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
            catch (Exception e) { if (tape != null) tape.note("dropped: " + e.getMessage()); error = "Bike link dropped, reconnecting"; Log.w("RedRock", "usb " + e.getMessage()); SystemClock.sleep(900); }
        }
        endTape();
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

            BikeWire.Port port = port(c, in, out);
            if (tape != null) { tape.note("open"); port = tape.on(port); }
            BikeWire wire = new BikeWire(port, in.getMaxPacketSize());
            limiter.cancel();                                         // never replay a request from before the link dropped
            Log.i("RedRock", "identified bike, fw " + wire.open());
            boolean first = true;
            error = ""; motor = true;
            while (running && um.hasPermission(dev) && tapeWanted == 0) {
                if (tape != null && tape.done(SystemClock.elapsedRealtime())) endTape();   // the link stays open
                BikeWire.Reading r = wire.poll();
                if (r == null) continue;
                watts = r.watts; rpm = r.rpm; resistance = r.resistance; knob = r.knob; at = SystemClock.elapsedRealtime();
                listener.onReading(watts, rpm, resistance);
                if (first) { first = false; Log.i("RedRock", "first reading: " + watts + " W, " + rpm + " rpm, resistance " + resistance); }
                wire.drive(limiter, resistance);
                SystemClock.sleep(90);
            }
        } finally { c.close(); }
    }

    private static BikeWire.Port port(UsbDeviceConnection c, UsbEndpoint in, UsbEndpoint out) {
        return new BikeWire.Port() {
            @Override public int read(byte[] b, int ms) { return c.bulkTransfer(in, b, b.length, ms); }
            @Override public int write(byte[] b, int ms) { return c.bulkTransfer(out, b, b.length, ms); }
            @Override public long now() { return SystemClock.elapsedRealtime(); }
        };
    }

    // Recording. Only the bike-usb thread touches the tape.
    private volatile int tapeWanted;
    private BikeTape tape;
    /** Write down all USB traffic for a while, for tests without a bike. The link is opened again first, so the tape has that too. */
    void record(int seconds) { tapeWanted = seconds; }
    private void changeTape() {
        if (tape != null && tape.done(SystemClock.elapsedRealtime())) endTape();
        if (tape != null) tape.flush();
        int seconds = tapeWanted; if (seconds == 0) return;
        tapeWanted = 0; endTape();
        try {
            File f = new File(ctx.getExternalFilesDir(null), "usb-" + System.currentTimeMillis() + ".txt");
            tape = new BikeTape(new BufferedWriter(new FileWriter(f)), SystemClock.elapsedRealtime(), seconds * 1000L);
            Log.i("RedRock", "recording usb to " + f);
        } catch (IOException e) { Log.w("RedRock", "no usb recording: " + e.getMessage()); }
    }
    private void endTape() { if (tape != null) { tape.close(); tape = null; Log.i("RedRock", "usb recording finished"); } }

    private static UsbInterface iface(UsbDevice d, int kind) throws Exception {
        for (int i = 0; i < d.getInterfaceCount(); i++) if (d.getInterface(i).getInterfaceClass() == kind) return d.getInterface(i);
        throw new Exception("missing USB interface " + kind);
    }
    private static UsbEndpoint endpoint(UsbInterface p, int dir) throws Exception {
        for (int i = 0; i < p.getEndpointCount(); i++) { UsbEndpoint e = p.getEndpoint(i); if (e.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK && e.getDirection() == dir) return e; }
        throw new Exception("missing USB endpoint");
    }
}
