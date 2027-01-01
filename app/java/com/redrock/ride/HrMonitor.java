package com.redrock.ride;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.SystemClock;
import android.util.Log;
import java.util.UUID;

/**
 * Reads bpm from a standard Bluetooth heart-rate device: a strap, or a watch that shares its heart rate.
 * Each rider links their own device once (pref hrdev_<rider> = "address|name") and only that one is ever connected,
 * so the bike never picks up somebody else's heart.
 */
final class HrMonitor {
    private static final UUID HR_SERVICE = uuid(0x180D), HR_MEAS = uuid(0x2A37), CCCD = uuid(0x2902);

    private final Context ctx;
    private final BluetoothAdapter adapter;
    private final ParcelUuid HR_PUUID = new ParcelUuid(HR_SERVICE);
    private final Handler main = new Handler(Looper.getMainLooper());
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private BluetoothDevice target;   // the strap we found, kept so we can re-arm the connect
    private volatile boolean running;
    private volatile boolean scanning;
    private boolean linked;
    private volatile boolean searching;   // the "find my device" sheet is open
    private final java.util.Map<String, String[]> seen = new java.util.concurrent.ConcurrentHashMap<>();       // address -> {name, rssi}, while searching
    private final java.util.Map<String, BluetoothDevice> sameName = new java.util.concurrent.ConcurrentHashMap<>();
    private boolean gotFirst;
    private boolean direct = true;        // how to connect next

    volatile int bpm;
    volatile long at;

    HrMonitor(Context c) {
        ctx = c;
        BluetoothManager bm = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        adapter = bm == null ? null : bm.getAdapter();
    }

    /** {address, name} of the current rider's device, or null. */
    private String[] mine() {
        android.content.SharedPreferences p = ctx.getSharedPreferences("p", Context.MODE_PRIVATE);
        String[] d = p.getString("hrdev_" + p.getString("user", ""), "").split("\\|", 2);
        return d.length == 2 ? d : null;
    }
    boolean linkedTo() { return mine() != null; }

    /** The rider or their device changed: let go of the old one and look for the new one. */
    void relink() { main.post(() -> { if (!running) return; drop(); target = null; direct = true; sameName.clear(); seen.clear(); stopScan(); scan(); }); }

    /** Lists every heart-rate device nearby while on. */
    void search(boolean on) { main.post(() -> { searching = on; seen.clear(); stopScan(); scan(); }); }

    String found() {
        org.json.JSONArray a = new org.json.JSONArray();
        seen.forEach((k, v) -> { try { a.put(new org.json.JSONObject().put("addr", k).put("name", v[0]).put("rssi", Integer.parseInt(v[1]))); } catch (org.json.JSONException ignored) { } });
        return a.toString();
    }

    private void drop() {
        main.removeCallbacks(watchdog); main.removeCallbacks(reconnect);
        try { if (gatt != null) gatt.close(); } catch (Exception ignored) { }
        gatt = null; linked = false; gotFirst = false; bpm = 0; at = 0;
    }

    boolean live() { return at != 0 && SystemClock.elapsedRealtime() - at < 5000; }

    void start() {
        if (adapter == null) { Log.w("RedRock", "hr: no bluetooth"); return; }
        running = true;
        main.removeCallbacks(refresh);
        if (adapter.isEnabled()) { refresh.run(); return; }
        try { adapter.enable(); } catch (Exception e) { Log.w("RedRock", "bt enable " + e); }   // the bike starts with Bluetooth off
        main.postDelayed(refresh, 4000);
    }

    /** Android quietly starves an old scan: it is suspended with the screen off and demoted for good after
     *  30 minutes, so one left running overnight never sees the strap again. Restart it every few minutes. */
    private final Runnable refresh = new Runnable() {
        @Override public void run() { look(); if (running) main.postDelayed(this, 5 * 60000); }
    };

    /** Begin a fresh scan now if no strap is linked (also called when the screen wakes). */
    void look() {
        if (!running || gatt != null || !adapter.isEnabled()) return;
        stopScan(); scan();
    }

    /** Scan unfiltered and match the HR service (0x180D) in-app, so we also catch straps
     *  (Polar among them) that advertise the service only in the scan response, which a
     *  hardware service-UUID filter can miss. Low-latency for a quick first connect. */
    private synchronized void scan() {
        if (scanning || adapter == null || !adapter.isEnabled() || !(searching || (running && gatt == null && linkedTo()))) return;
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) return;
        try {
            scanner.startScan(null, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cbScan);
            scanning = true;
            Log.i("RedRock", "hr: scanning");
        } catch (Exception e) { Log.w("RedRock", "hr scan", e); }
    }

    void stop() {
        running = false;
        main.removeCallbacksAndMessages(null);
        stopScan();
        drop();
    }

    /** First a direct connect: the device was just seen, and a watch only waits a moment. If that fails, the patient way:
     *  autoConnect=true is the stack's patient background connect: it waits on the whitelist for the
     *  strap and links when the radio is free, which direct connects can't do here — they 133 after
     *  30s because the Peloton sensor services share the one BLE radio. It also auto-reconnects when
     *  the strap drops. The one cost is a slower first link, so we also keep a safety rescan. */
    private void connect() {
        if (!running || gatt != null || target == null) return;
        stopScan(); linked = false;
        Log.i("RedRock", "hr: connecting" + (direct ? "" : " in the background"));
        try { gatt = target.connectGatt(ctx, !direct, cb, BluetoothDevice.TRANSPORT_LE); } catch (Exception e) { Log.w("RedRock", "hr connect", e); }
        main.postDelayed(watchdog, direct ? 15000 : 40000);   // still no link: tear down and look again
        direct = !direct || rotating(target);
    }

    /** An unpaired device with a private address that changes (addresses starting 4 to 7). Android silently refuses
     *  background connects to those ("Can't add RPA to background connection"), so they always get direct ones. */
    private static boolean rotating(BluetoothDevice d) { return d.getBondState() != BluetoothDevice.BOND_BONDED && Integer.parseInt(d.getAddress().substring(0, 2), 16) >> 6 == 1; }

    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            if (!running || linked) return;
            Log.i("RedRock", "hr: no link yet, scanning again");
            try { if (gatt != null) gatt.close(); } catch (Exception ignored) { }
            gatt = null; target = null; scan();
        }
    };

    private synchronized void stopScan() {
        if (!scanning) return;
        scanning = false;
        try { if (scanner != null) scanner.stopScan(cbScan); } catch (Exception ignored) { }
    }

    private void found(BluetoothDevice d) {
        Log.i("RedRock", "hr: found the linked device");
        target = d; if (!searching) stopScan();
        main.postDelayed(reconnect, 700);   // let the controller settle after the scan
    }
    private final Runnable reconnect = this::connect;

    private final ScanCallback cbScan = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult r) {
            android.bluetooth.le.ScanRecord rec = r.getScanRecord(); BluetoothDevice d = r.getDevice();
            String name = d.getName(); if (name == null && rec != null) name = rec.getDeviceName();
            boolean hr = rec != null && rec.getServiceUuids() != null && rec.getServiceUuids().contains(HR_PUUID) || name != null && name.toLowerCase().contains("polar");
            if (name == null) name = "Heart rate device"; name = name.replace('|', ' ');
            if (hr && seen.put(d.getAddress(), new String[]{name, String.valueOf(r.getRssi())}) == null) Log.i("RedRock", "hr: in range: " + name + " " + d.getAddress().substring(12) + " bond " + d.getBondState());
            String[] want = mine();
            if (gatt != null || target != null || !running || want == null) return;
            if (want[0].equals(d.getAddress())) { found(d); return; }
            // Watches change their Bluetooth address. Accept a new one only if a single device nearby has the linked name.
            if (hr && want[1].equals(name) && sameName.put(d.getAddress(), d) == null && sameName.size() == 1) main.postDelayed(() -> {
                if (sameName.size() == 1 && target == null && gatt == null && running) found(sameName.values().iterator().next());
                sameName.clear();
            }, 6000);
        }
        @Override public void onScanFailed(int code) { scanning = false; Log.w("RedRock", "hr: scan failed " + code); }
    };

    private final BluetoothGattCallback cb = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int state) {
            if (g != gatt) { g.close(); return; }   // left over from a device we let go of
            if (state == BluetoothProfile.STATE_CONNECTED) {
                linked = true; direct = true; main.removeCallbacks(watchdog);
                Log.i("RedRock", "hr: connected, finding service");
                g.discoverServices();
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                Log.i("RedRock", "hr: disconnected (status " + status + ")");
                at = 0; linked = false; main.removeCallbacks(watchdog);
                g.close(); if (gatt == g) gatt = null;
                if (!running) return;
                if (target != null && status == 0) main.postDelayed(reconnect, 1500);   // re-arm the patient connect
                else { target = null; main.post(HrMonitor.this::look); }        // look again: a watch may be back under a new address
            }
        }
        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            BluetoothGattCharacteristic ch = null;
            if (g.getService(HR_SERVICE) != null) ch = g.getService(HR_SERVICE).getCharacteristic(HR_MEAS);
            if (ch == null) { Log.w("RedRock", "hr: no HR characteristic"); g.disconnect(); return; }
            g.setCharacteristicNotification(ch, true);   // a watch may ask to pair now; Android shows that question
            BluetoothGattDescriptor d = ch.getDescriptor(CCCD);
            if (d != null) { d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE); g.writeDescriptor(d); }
            Log.i("RedRock", "hr: subscribed to bpm");
        }
        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) { Log.i("RedRock", "hr: subscribe status " + status + " bond " + g.getDevice().getBondState()); }
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch) {
            byte[] v = ch.getValue();
            if (v == null || v.length < 2) return;
            int b = (v[0] & 1) == 0 ? v[1] & 255 : (v[1] & 255) | (v[2] & 255) << 8;   // 8- or 16-bit per flags
            if (b > 0 && b < 260) { bpm = b; at = SystemClock.elapsedRealtime(); if (!gotFirst) { gotFirst = true; Log.i("RedRock", "hr: first reading " + b + " bpm"); } }
        }
    };

    private static UUID uuid(int id) { return UUID.fromString(String.format("%08x-0000-1000-8000-00805f9b34fb", id)); }
}
