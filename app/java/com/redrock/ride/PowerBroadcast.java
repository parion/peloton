package com.redrock.ride;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.Context;
import android.os.ParcelUuid;
import android.os.SystemClock;
import android.util.Log;
import java.util.UUID;

/**
 * The trainer over Bluetooth: one GATT server offering Fitness Machine / FTMS (0x1826). The numbers and the resistance
 * control live in Trainer, shared with the Wi-Fi link. Backup only: Android changes the Bluetooth address every few
 * minutes and allows one connection, which is why Wi-Fi is the normal way in.
 */
final class PowerBroadcast {
    private static final UUID CPS = uuid(0x1818), CPM = uuid(0x2A63), CPF = uuid(0x2A65), LOC = uuid(0x2A5D), CCCD = uuid(0x2902);
    private static final UUID FTMS = uuid(0x1826), FTFEAT = uuid(0x2ACC), FTCTRL = uuid(0x2AD9), FTRANGE = uuid(0x2AD6), FTDATA = uuid(0x2AD2);

    private final Context ctx;
    private final Trainer trainer;
    private final BluetoothManager bm;
    private final BluetoothAdapter adapter;
    private BluetoothGattServer server;
    private BluetoothLeAdvertiser adv;
    private BluetoothGattCharacteristic cpm, ftctrl, ftdata;
    private BluetoothGattService ftmsSvc;
    private volatile Thread worker;   // the current broadcast loop; an older one exits when it is replaced
    private volatile boolean running, subscribed, advActive, controlled, ftSub;
    static final byte[] FEATURES = {(byte) 0x82, 0x40, 0, 0, 0x04, 0x20, 0, 0};  // machine: cadence+resistance+power | targets: resistance + sim params
    static final byte[] RANGE = {0, 0, (byte) 0x84, 0x03, 0x0A, 0};              // resistance 0.0 .. 90.0 (ResLimiter.MAX), step 1.0 (0.1 units)

    PowerBroadcast(Context c, Trainer t) {
        ctx = c; trainer = t; bm = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        adapter = bm == null ? null : bm.getAdapter();
    }

    boolean advertising() { return running && adapter != null && adapter.isEnabled(); }

    void start() {
        if (running || adapter == null) return;
        running = true;
        worker = new Thread(this::run, "cps"); worker.start();
    }

    private void run() {
        if (!adapter.isEnabled()) {
            try { adapter.enable(); } catch (Exception e) { Log.w("RedRock", "bt enable " + e); }
            long end = SystemClock.elapsedRealtime() + 12000;
            while (running && !adapter.isEnabled() && SystemClock.elapsedRealtime() < end) SystemClock.sleep(300);
        }
        if (!running) return;
        if (!adapter.isEnabled()) { Log.w("RedRock", "bluetooth off; no broadcast"); running = false; return; }
        try { adapter.setName("Red Rock Bike"); } catch (Exception ignored) { }
        server = bm.openGattServer(ctx, serverCb);

        // --- Cycling Power service ---
        BluetoothGattService cps = new BluetoothGattService(CPS, BluetoothGattService.SERVICE_TYPE_PRIMARY);
        cpm = new BluetoothGattCharacteristic(CPM, BluetoothGattCharacteristic.PROPERTY_NOTIFY, 0);
        cpm.addDescriptor(new BluetoothGattDescriptor(CCCD, BluetoothGattDescriptor.PERMISSION_READ | BluetoothGattDescriptor.PERMISSION_WRITE));
        BluetoothGattCharacteristic feat = new BluetoothGattCharacteristic(CPF, BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ);
        feat.setValue(new byte[]{0x08, 0, 0, 0});   // crank revolution data supported (cadence)
        BluetoothGattCharacteristic loc = new BluetoothGattCharacteristic(LOC, BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ);
        loc.setValue(new byte[]{0x05});             // left crank
        cps.addCharacteristic(cpm); cps.addCharacteristic(feat); cps.addCharacteristic(loc);

        // --- Fitness Machine (FTMS) service, added after CPS registers (serverCb.onServiceAdded) ---
        ftmsSvc = new BluetoothGattService(FTMS, BluetoothGattService.SERVICE_TYPE_PRIMARY);
        BluetoothGattCharacteristic ftfeat = new BluetoothGattCharacteristic(FTFEAT, BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ);
        ftfeat.setValue(FEATURES);
        BluetoothGattCharacteristic ftrange = new BluetoothGattCharacteristic(FTRANGE, BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ);
        ftrange.setValue(RANGE);
        ftctrl = new BluetoothGattCharacteristic(FTCTRL, BluetoothGattCharacteristic.PROPERTY_WRITE | BluetoothGattCharacteristic.PROPERTY_INDICATE, BluetoothGattCharacteristic.PERMISSION_WRITE);
        ftctrl.addDescriptor(new BluetoothGattDescriptor(CCCD, BluetoothGattDescriptor.PERMISSION_READ | BluetoothGattDescriptor.PERMISSION_WRITE));
        ftdata = new BluetoothGattCharacteristic(FTDATA, BluetoothGattCharacteristic.PROPERTY_NOTIFY, 0);
        ftdata.addDescriptor(new BluetoothGattDescriptor(CCCD, BluetoothGattDescriptor.PERMISSION_READ | BluetoothGattDescriptor.PERMISSION_WRITE));
        ftmsSvc.addCharacteristic(ftfeat); ftmsSvc.addCharacteristic(ftrange); ftmsSvc.addCharacteristic(ftctrl); ftmsSvc.addCharacteristic(ftdata);

        server.addService(ftmsSvc);   // FTMS-only: register just the trainer (CPS service skipped) so ROUVY never pairs a separate Power/Cadence sensor that fights the bike's single BLE slot. (cps/cpm objects built above stay harmless/unused; re-add server.addService(cps) to restore the power-meter broadcast.)
        adv = adapter.getBluetoothLeAdvertiser();
        startAdv();
        Log.i("RedRock", "power + trainer broadcast started");
        loop();
    }

    /** (Re)starts connectable advertising of both services. Re-armed on disconnect + idle watchdog. */
    private void startAdv() {
        if (adv == null || !running || advActive) return;
        try {
            adv.startAdvertising(
                    new AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY).setConnectable(true).setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH).build(),
                    new AdvertiseData.Builder().addServiceUuid(new ParcelUuid(FTMS)).build(),   // advertise the trainer only (no CPS) so ROUVY sees one device, not a trainer + a power meter
                    new AdvertiseData.Builder().setIncludeDeviceName(true).build(), advCb);
        } catch (Exception e) { Log.w("RedRock", "startAdv " + e); }
    }

    private void ensureAdvertising() {
        if (adv == null || !running || advActive) return;
        boolean connected = false;
        try { connected = !bm.getConnectedDevices(BluetoothProfile.GATT_SERVER).isEmpty(); } catch (Exception ignored) { }
        if (!connected) startAdv();
    }

    void stop() {
        running = false; subscribed = false; ftSub = false; controlled = false; trainer.ble = false;
        try { if (adv != null) adv.stopAdvertising(advCb); } catch (Exception ignored) { }
        advActive = false;
        try { if (server != null) server.close(); } catch (Exception ignored) { }
    }

    private final AdvertiseCallback advCb = new AdvertiseCallback() {
        @Override public void onStartSuccess(AdvertiseSettings s) { advActive = true; }
        @Override public void onStartFailure(int e) { advActive = (e == AdvertiseCallback.ADVERTISE_FAILED_ALREADY_STARTED); Log.w("RedRock", "advertise failed " + e); }
    };

    private final BluetoothGattServerCallback serverCb = new BluetoothGattServerCallback() {
        @Override public void onServiceAdded(int status, BluetoothGattService svc) {
            if (svc != null && CPS.equals(svc.getUuid()) && ftmsSvc != null) {
                try { server.addService(ftmsSvc); } catch (Exception e) { Log.w("RedRock", "add ftms " + e); }
            }
        }
        @Override public void onConnectionStateChange(BluetoothDevice d, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) advActive = false;             // advertiser auto-stops on connect
            else if (newState == BluetoothProfile.STATE_DISCONNECTED) { subscribed = false; ftSub = false; controlled = false; advActive = false; startAdv(); }
        }
        @Override public void onCharacteristicReadRequest(BluetoothDevice d, int id, int off, BluetoothGattCharacteristic c) {
            byte[] v = c.getValue(); server.sendResponse(d, id, BluetoothGatt.GATT_SUCCESS, off, v == null ? new byte[0] : v);
        }
        @Override public void onDescriptorReadRequest(BluetoothDevice d, int id, int off, BluetoothGattDescriptor desc) {
            UUID ch = desc.getCharacteristic().getUuid();
            boolean on = CPM.equals(ch) ? subscribed : FTDATA.equals(ch) ? ftSub : controlled;
            server.sendResponse(d, id, BluetoothGatt.GATT_SUCCESS, off, new byte[]{(byte) (on ? 1 : 0), 0});
        }
        @Override public void onDescriptorWriteRequest(BluetoothDevice d, int id, BluetoothGattDescriptor desc, boolean prep, boolean rsp, int off, byte[] v) {
            if (CCCD.equals(desc.getUuid())) {
                boolean on = v != null && v.length > 0 && v[0] != 0;
                UUID ch = desc.getCharacteristic().getUuid();
                if (CPM.equals(ch)) subscribed = on;
                else if (FTDATA.equals(ch)) ftSub = on;
            }
            if (rsp) server.sendResponse(d, id, BluetoothGatt.GATT_SUCCESS, off, v);
        }
        @Override public void onCharacteristicWriteRequest(BluetoothDevice d, int id, BluetoothGattCharacteristic c, boolean prep, boolean rsp, int off, byte[] v) {
            if (FTCTRL.equals(c.getUuid())) {
                byte[] reply = trainer.control(v); controlled = v != null && v.length > 0 && v[0] == 0 || controlled;
                if (rsp) server.sendResponse(d, id, BluetoothGatt.GATT_SUCCESS, off, v);
                ftctrl.setValue(reply);                                        // FTMS response: Response Code, request op, result
                try { server.notifyCharacteristicChanged(d, ftctrl, true); } catch (Exception ignored) { }
            } else if (rsp) server.sendResponse(d, id, BluetoothGatt.GATT_SUCCESS, off, v);
        }
    };

    private void loop() {
        int tick = 0;
        while (running && Thread.currentThread() == worker) {
            SystemClock.sleep(250);
            if (++tick >= 20) { tick = 0; ensureAdvertising(); }   // ~every 5s, re-arm advertising if idle and silent
            trainer.ble = ftSub || controlled;
            if (subscribed) { cpm.setValue(trainer.power()); notify(cpm); }
            if (ftSub) { ftdata.setValue(trainer.ride()); notify(ftdata); }
        }
    }

    private void notify(BluetoothGattCharacteristic c) {
        try { for (BluetoothDevice d : bm.getConnectedDevices(BluetoothProfile.GATT_SERVER)) server.notifyCharacteristicChanged(d, c, false); } catch (Exception ignored) { }
    }

    private static UUID uuid(int id) { return UUID.fromString(String.format("%08x-0000-1000-8000-00805f9b34fb", id)); }
}
