package com.redrock.ride;

import android.app.PendingIntent;
import android.hardware.usb.*;
import android.os.SystemClock;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowUsbDeviceConnection;
import org.robolectric.shadows.ShadowUsbManager;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * A Bike+ controller on a pretend USB cable, which answers from a recording. BikeUsb itself runs, on its own thread, but takes
 * turns with the test: it waits before every status request and every look for the device until step() lets it go on. Without
 * that it would race ahead, because Robolectric moves the clock on whenever a thread sleeps. The clock follows the recording.
 */
final class PretendUsb {
    static final Path TAPE = Path.of("test/captures/full-ride.txt");
    /** One step sent to the motor. */
    static final class Step { final long at; final int level; Step(long at, int level) { this.at = at; this.level = level; } }

    private static PretendUsb now;
    private final Semaphore arrived = new Semaphore(0), go = new Semaphore(0);
    private volatile boolean free;
    private Thread bike;
    private UsbDevice device;

    volatile boolean plugged = true, allowed = true, silent;
    volatile int asked, opened;
    final List<Step> motor = Collections.synchronizedList(new ArrayList<>());
    volatile Replay tape;
    volatile long began;             // what the clock said when the recording was at 0

    PretendUsb() { now = this; }

    /** Waits until the bike's thread is at its first stop. Call it after the service has started. */
    void ready() throws Exception {
        for (Thread t : Thread.getAllStackTraces().keySet()) if (t.getName().equals("bike-usb") && t.isAlive()) bike = t;
        await();
    }
    /** One round of the bike's thread, and then whatever the service had to do by now. */
    void step() throws Exception { go.release(); await(); App.idle(); }
    void steps(int n) throws Exception { for (int i = 0; i < n; i++) step(); }

    /** Many short waits and not a long one, so that standing still at a breakpoint is not taken for a hang. */
    private void await() throws Exception {
        for (int i = 0; i < 60; i++) { if (arrived.tryAcquire(500, TimeUnit.MILLISECONDS)) return; if (bike == null || !bike.isAlive()) throw new AssertionError("the bike's thread has died"); }
        throw new AssertionError("the bike's thread hangs");
    }
    /** Lets the bike's thread run to its end. Call it after the service has stopped. */
    void finish() throws Exception {
        free = true; go.release(1000);
        if (bike != null) { bike.join(20000); if (bike.isAlive()) throw new AssertionError("the bike's thread does not stop"); }
    }
    private void turn() {
        if (free || !Thread.currentThread().getName().equals("bike-usb")) return;
        arrived.release(); go.acquireUninterruptibly();
    }

    private void connect() {
        try { tape = Replay.connections(Files.readAllLines(TAPE)).get(0); } catch (java.io.IOException e) { throw new AssertionError(e); }
        began = SystemClock.elapsedRealtime() - tape.now(); opened++;
    }
    private int transfer(UsbEndpoint e, byte[] b, int ms) {
        boolean in = e.getDirection() == UsbConstants.USB_DIR_IN;
        if (!in && Arrays.equals(b, BikeWire.packet(BikeWire.POLL))) turn();
        if (!plugged) return -1;
        if (!in && b.length == 5) { motor.add(new Step(SystemClock.elapsedRealtime(), b[4])); return b.length; }
        if (silent) { if (in) SystemClock.sleep(ms); return in ? -1 : b.length; }
        int n = in ? tape.read(b, ms) : tape.write(b, ms);
        long ahead = began + tape.now() - SystemClock.elapsedRealtime(); if (ahead > 0) SystemClock.sleep(ahead);
        return n;
    }

    /** The controller as Android shows it: a control interface, and one for data with an endpoint each way. */
    private UsbDevice device() {
        if (device != null) return device;
        UsbInterface ctrl = new_(UsbInterface.class, 0, 0, "", UsbConstants.USB_CLASS_COMM, 2, 1), data = new_(UsbInterface.class, 1, 0, "", UsbConstants.USB_CLASS_CDC_DATA, 0, 0);
        set(ctrl, "setEndpoints"); set(data, "setEndpoints", new_(UsbEndpoint.class, 0x81, 2, 64, 0), new_(UsbEndpoint.class, 0x02, 2, 64, 0));
        UsbConfiguration c = new_(UsbConfiguration.class, 1, "", 0, 0); set(c, "setInterfaces", ctrl, data);
        try {
            Class<?> b = Class.forName("android.hardware.usb.UsbDevice$Builder"), s = Class.forName("android.hardware.usb.IUsbSerialReader");
            Class<?>[] t = {String.class, int.class, int.class, int.class, int.class, int.class, String.class, String.class, String.class, UsbConfiguration[].class, String.class};
            Object made = b.getConstructor(t).newInstance("/dev/bus/usb/001/002", 0x317e, 0xa005, 2, 0, 0, "Peloton", "Bike", "1", new UsbConfiguration[]{c}, null);
            return device = (UsbDevice) b.getMethod("build", s).invoke(made, ReflectionHelpers.createNullProxy(s));
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
    /** These constructors exist on a tablet but are hidden from apps. */
    private static <T> T new_(Class<T> c, Object... a) {
        ClassParameter<?>[] p = new ClassParameter<?>[a.length];
        for (int i = 0; i < a.length; i++) p[i] = a[i] instanceof String ? ClassParameter.from(String.class, a[i]) : ClassParameter.from(int.class, a[i]);
        return ReflectionHelpers.callConstructor(c, p);
    }
    private static void set(Object on, String method, android.os.Parcelable... what) { ReflectionHelpers.callInstanceMethod(on, method, ClassParameter.from(android.os.Parcelable[].class, what)); }

    @Implements(UsbManager.class) public static class Manager extends ShadowUsbManager {
        @Implementation @Override protected HashMap<String, UsbDevice> getDeviceList() {
            now.turn(); HashMap<String, UsbDevice> m = new HashMap<>(); if (now.plugged) m.put("bike", now.device()); return m;
        }
        @Implementation @Override protected boolean hasPermission(UsbDevice d) { return now.allowed; }
        @Implementation protected void requestPermission(UsbDevice d, PendingIntent i) { now.asked++; }
        @Implementation @Override protected UsbDeviceConnection openDevice(UsbDevice d) { now.connect(); return super.openDevice(d); }
    }
    @Implements(UsbDeviceConnection.class) public static class Connection extends ShadowUsbDeviceConnection {
        @Implementation @Override protected int controlTransfer(int type, int request, int value, int index, byte[] b, int length, int ms) { return now.plugged ? length : -1; }
        @Implementation @Override protected int bulkTransfer(UsbEndpoint e, byte[] b, int length, int ms) { return now.transfer(e, b, ms); }
    }
}
