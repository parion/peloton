package com.redrock.ride;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.SystemClock;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The trainer over home Wi-Fi, using the network trainer protocol ROUVY and Zwift already speak (Wahoo "Direct Connect"):
 * the bike announces _wahoo-fitness-tnp._tcp on the network, the app opens a TCP connection and then uses the same
 * services as Bluetooth: Fitness Machine (0x1826, trainer) and Cycling Power (0x1818, power + cadence).
 * Unlike Bluetooth the name and address never change, so an app that paired once finds the bike by itself.
 */
final class WifiTrainer {
    static final int PORT = 36866;
    private static final boolean LOG = false;   // true = log every request, for connection debugging
    private static final String TYPE = "_wahoo-fitness-tnp._tcp", NAME = "Red Rock WiFi";
    private static final int READ = 1, WRITE = 2, NOTIFY = 4, INDICATE = 8;
    private static final int FTMS = 0x1826, CPS = 0x1818, RIDE = 0x2AD2, CTRL = 0x2AD9, POWER = 0x2A63;
    /** service -> its characteristics as {id, properties} */
    private static final int[][][] TABLE = {
        {{FTMS}, {0x2ACC, READ}, {0x2AD6, READ}, {RIDE, NOTIFY}, {CTRL, WRITE | INDICATE}},
        {{CPS}, {0x2A65, READ}, {0x2A5D, READ}, {POWER, NOTIFY}},
    };

    private final Trainer trainer;
    private final NsdManager nsd;
    private final WifiManager wm;
    private WifiManager.MulticastLock multicast;
    private WifiManager.WifiLock awake;
    private final AtomicInteger clients = new AtomicInteger();
    private final Set<Socket> open = java.util.Collections.synchronizedSet(new HashSet<>());
    private volatile Thread worker, watch;
    private volatile ServerSocket server;
    private NsdManager.RegistrationListener listing;

    WifiTrainer(Context c, Trainer t) {
        trainer = t; Context a = c.getApplicationContext();
        nsd = (NsdManager) a.getSystemService(Context.NSD_SERVICE); wm = (WifiManager) a.getSystemService(Context.WIFI_SERVICE);
    }

    private volatile long quietUntil;
    /** Connection test: stop sending numbers for a few seconds, still answering requests, to see how the app copes with a gap. */
    void quiet(int seconds) { quietUntil = SystemClock.elapsedRealtime() + Math.max(0, Math.min(30, seconds)) * 1000L; }

    boolean connected() { return clients.get() > 0; }

    void start() {
        if (worker != null) return;
        try {
            multicast = wm.createMulticastLock("redrock"); multicast.setReferenceCounted(false); multicast.acquire();
            awake = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "redrock"); awake.setReferenceCounted(false); awake.acquire();
        } catch (Exception e) { Log.w("RedRock", "wifi lock " + e); }
        worker = new Thread(this::listen, "wifi-trainer"); worker.start();
        watch = new Thread(this::announce, "wifi-announce"); watch.start();
    }

    void stop() {
        worker = null; Thread w = watch; watch = null; if (w != null) w.interrupt();
        close(server);
        synchronized (open) { for (Socket s : open) close(s); }
        try { if (multicast != null) multicast.release(); if (awake != null) awake.release(); } catch (Exception ignored) { }
    }

    /** Keeps the bike listed on the network, and lists it again whenever the bike's address changes. */
    private void announce() {
        int listed = 0;
        while (Thread.currentThread() == watch) {
            int ip = 0; try { ip = wm.getConnectionInfo().getIpAddress(); } catch (Exception ignored) { }
            if (ip != listed) { unlist(); if (ip != 0) list(); listed = ip; }
            try { Thread.sleep(5000); } catch (InterruptedException e) { break; }
        }
        unlist();
    }

    private void list() {
        NsdServiceInfo i = new NsdServiceInfo();
        i.setServiceName(NAME); i.setServiceType(TYPE); i.setPort(PORT);
        i.setAttribute("ble-service-uuids", text(FTMS) + "," + text(CPS));
        i.setAttribute("mac-address", "02-52-52-42-49-4B");
        i.setAttribute("serial-number", "RRB0001");
        listing = new NsdManager.RegistrationListener() {
            @Override public void onServiceRegistered(NsdServiceInfo s) { Log.i("RedRock", "wifi trainer listed as " + s.getServiceName()); }
            @Override public void onRegistrationFailed(NsdServiceInfo s, int e) { Log.w("RedRock", "wifi trainer not listed: " + e); }
            @Override public void onServiceUnregistered(NsdServiceInfo s) { }
            @Override public void onUnregistrationFailed(NsdServiceInfo s, int e) { }
        };
        try { nsd.registerService(i, NsdManager.PROTOCOL_DNS_SD, listing); } catch (Exception e) { Log.w("RedRock", "wifi trainer list " + e); listing = null; }
    }
    private void unlist() { if (listing != null) try { nsd.unregisterService(listing); } catch (Exception ignored) { } listing = null; }

    private void listen() {
        while (Thread.currentThread() == worker) {
            try (ServerSocket s = new ServerSocket()) {
                server = s; s.setReuseAddress(true); s.bind(new InetSocketAddress(PORT));
                while (Thread.currentThread() == worker) { Socket c = s.accept(); new Thread(() -> serve(c), "wifi-client").start(); }
            } catch (IOException e) { if (Thread.currentThread() == worker) { Log.w("RedRock", "wifi trainer " + e); SystemClock.sleep(2000); } }
        }
    }

    /** One connected app: answers its requests and sends fresh numbers four times a second. One thread, so a stalled app only stalls itself. */
    private void serve(Socket c) {
        open.add(c); clients.incrementAndGet(); trainer.wifi = true;
        Log.i("RedRock", "wifi app connected " + c.getInetAddress());
        Set<Integer> subs = new HashSet<>();
        try {
            c.setTcpNoDelay(true); c.setKeepAlive(true); c.setSoTimeout(100);
            InputStream in = c.getInputStream(); OutputStream out = c.getOutputStream();
            byte[] buf = new byte[4096]; int have = 0; long next = 0;
            while (worker != null) {
                try {
                    int n = in.read(buf, have, buf.length - have);
                    if (n < 0) break;
                    have += n;
                    int at = 0;
                    while (have - at >= 6) {
                        int len = (buf[at + 4] & 0xff) << 8 | (buf[at + 5] & 0xff);
                        if (6 + len > buf.length) throw new IOException("message too long " + len);
                        if (have - at < 6 + len) break;
                        answer(out, buf[at + 1] & 0xff, buf[at + 2], java.util.Arrays.copyOfRange(buf, at + 6, at + 6 + len), subs);
                        at += 6 + len;
                    }
                    if (at > 0) { System.arraycopy(buf, at, buf, 0, have - at); have -= at; }
                } catch (SocketTimeoutException ignored) { }
                long now = SystemClock.elapsedRealtime();
                if (now >= next && now >= quietUntil) {
                    next = now + 250;
                    if (subs.contains(RIDE)) send(out, 6, (byte) 0, 0, join(id(RIDE), trainer.ride()));
                    if (subs.contains(POWER)) send(out, 6, (byte) 0, 0, join(id(POWER), trainer.power()));
                }
            }
        } catch (IOException e) { Log.i("RedRock", "wifi app " + e.getMessage()); }
        finally {
            close(c); open.remove(c);
            if (clients.decrementAndGet() == 0) trainer.wifi = false;
            Log.i("RedRock", "wifi app disconnected");
        }
    }

    /** Requests: 1 list services, 2 list characteristics, 3 read, 4 write, 5 notifications on/off. Result codes: 0 ok, 1 unknown, 3-5 not found / not allowed. */
    private void answer(OutputStream out, int type, byte seq, byte[] body, Set<Integer> subs) throws IOException {
        if (type == 1) {
            byte[] all = new byte[0]; for (int[][] s : TABLE) all = join(all, id(s[0][0]));
            send(out, 1, seq, 0, all); return;
        }
        if (LOG) { StringBuilder h = new StringBuilder(); for (byte b : body) h.append(String.format("%02x", b)); Log.i("RedRock", "wifi app check: type " + type + " seq " + (seq & 0xff) + " body " + h); }
        if (type == 7) { send(out, 7, seq, 1, new byte[0]); return; }   // ROUVY's "still there?" check: it expects the answer real trainers give, "unknown message"; "ok" counts as a failed check
        if (type < 2 || type > 5) { if (type != 6) send(out, type, seq, 1, new byte[0]); return; }
        if (body.length < 16) { send(out, type, seq, 2, new byte[0]); return; }
        int what = known(body);
        if (type == 2) {
            for (int[][] s : TABLE) if (s[0][0] == what) {
                byte[] r = id(what); for (int k = 1; k < s.length; k++) r = join(r, id(s[k][0]), new byte[]{(byte) s[k][1]});
                send(out, 2, seq, 0, r); return;
            }
            send(out, 2, seq, 3, new byte[0]); return;
        }
        int props = -1; for (int[][] s : TABLE) for (int k = 1; k < s.length; k++) if (s[k][0] == what) props = s[k][1];
        if (props < 0) { send(out, type, seq, 4, new byte[0]); return; }
        if (type == 3 && (props & READ) != 0) { send(out, 3, seq, 0, join(id(what), value(what))); return; }
        if (type == 5 && (props & (NOTIFY | INDICATE)) != 0) {
            if (body.length > 16 && body[16] != 0) subs.add(what); else subs.remove(what);
            send(out, 5, seq, 0, id(what)); return;
        }
        if (type == 4 && (props & WRITE) != 0) {
            byte[] reply = trainer.control(java.util.Arrays.copyOfRange(body, 16, body.length));
            send(out, 4, seq, 0, id(what));                                        // the write arrived
            if (subs.contains(what)) send(out, 6, (byte) 0, 0, join(id(what), reply));  // and what the trainer said to it
            return;
        }
        send(out, type, seq, 5, new byte[0]);
    }

    private static byte[] value(int c) {
        switch (c) {
            case 0x2ACC: return PowerBroadcast.FEATURES;
            case 0x2AD6: return PowerBroadcast.RANGE;
            case 0x2A65: return new byte[]{0x08, 0, 0, 0};   // crank revolutions (cadence) included
            default: return new byte[]{0x05};                // sensor location: left crank
        }
    }

    private static void send(OutputStream out, int type, byte seq, int code, byte[] body) throws IOException {
        out.write(join(new byte[]{1, (byte) type, seq, (byte) code, (byte) (body.length >> 8), (byte) body.length}, body));
    }

    // 16-byte network form of a standard Bluetooth id: 0000xxxx-0000-1000-8000-00805f9b34fb
    private static byte[] id(int v) { return new byte[]{0, 0, (byte) (v >> 8), (byte) v, 0, 0, 0x10, 0, (byte) 0x80, 0, 0, (byte) 0x80, 0x5f, (byte) 0x9b, 0x34, (byte) 0xfb}; }
    private static String text(int v) { return String.format("%08x-0000-1000-8000-00805f9b34fb", v); }
    private static int known(byte[] b) { int v = (b[2] & 0xff) << 8 | (b[3] & 0xff); byte[] w = id(v); for (int i = 0; i < 16; i++) if (b[i] != w[i]) return -1; return v; }
    private static byte[] join(byte[]... p) { ByteArrayOutputStream o = new ByteArrayOutputStream(); for (byte[] b : p) o.write(b, 0, b.length); return o.toByteArray(); }
    private static void close(java.io.Closeable c) { try { if (c != null) c.close(); } catch (IOException ignored) { } }
}
