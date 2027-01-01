package com.redrock.ride;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Copies rides and rider settings to the companion on the home network. Riding never waits for it: rides queue here
 * until the companion answers. Requests and answers are signed with a key shared over the USB cable, so nobody else
 * on the network can write to the backup or pose as it. They are not encrypted.
 */
final class Backup {
    private final SharedPreferences cfg, prefs;
    private final Store store;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    private volatile String error = "";
    private volatile long at;
    private String sentState = "";

    Backup(Context c, Store s) {
        store = s; cfg = c.getSharedPreferences("cfg", Context.MODE_PRIVATE); prefs = c.getSharedPreferences("p", Context.MODE_PRIVATE);
        at = cfg.getLong("backup_at", 0);
        worker.scheduleWithFixedDelay(this::sync, 20, 900, TimeUnit.SECONDS);
    }

    boolean on() { return !cfg.getString("backup_url", "").isEmpty(); }
    void pair(String url, String key) { cfg.edit().putString("backup_url", url).putString("backup_key", key).apply(); sentState = ""; now(); }
    void now() { worker.execute(this::sync); }
    void stop() { worker.shutdownNow(); }

    String status() {
        try { return new JSONObject().put("on", on()).put("at", at).put("error", error).put("pending", on() ? store.unsynced().length : 0).toString(); } catch (JSONException e) { return "{}"; }
    }

    private void sync() {
        if (!on()) return;
        try {
            reach();
            for (long[] r : store.unsynced()) {
                if (r[1] == Store.DELETED) call("DELETE", "/v1/rides/" + r[0], ""); else call("PUT", "/v1/rides/" + r[0], store.doc(r[0]));
                store.synced(r[0], (int) r[1]);
            }
            String state = new JSONObject(prefs.getAll()).toString();
            if (!state.equals(sentState)) { call("PUT", "/v1/state", state); sentState = state; }
            error = ""; at = System.currentTimeMillis(); cfg.edit().putLong("backup_at", at).apply();
        } catch (Exception e) { error = String.valueOf(e.getMessage()); Log.w("RedRock", "backup: " + e); }
    }

    /** Brings back missing rides and replaces the rider settings with the backed-up ones. */
    void restore(Runnable done) {
        worker.execute(() -> {
            try {
                reach(); JSONObject o = new JSONObject(call("GET", "/v1/export", "")), state = o.optJSONObject("state");
                int n = store.restore(o.getJSONArray("rides"));
                if (state != null && state.length() > 0) {
                    SharedPreferences.Editor e = prefs.edit().clear(); JSONArray k = state.names();
                    for (int i = 0; i < k.length(); i++) e.putString(k.getString(i), state.getString(k.getString(i)));
                    e.commit();
                }
                Log.i("RedRock", "restored " + n + " rides"); done.run();
            } catch (Exception e) { error = String.valueOf(e.getMessage()); Log.w("RedRock", "restore: " + e); }
        });
    }

    /** Makes sure the companion is where we last saw it. If not, calls out to the whole home network, as the router may have given it a new address. */
    private void reach() throws Exception {
        URL u = new URL(cfg.getString("backup_url", ""));
        try (Socket s = new Socket()) { s.connect(new InetSocketAddress(u.getHost(), u.getPort()), 3000); return; } catch (IOException e) { Log.i("RedRock", "companion not at " + u.getHost() + ", looking for it"); }
        byte[] r = new byte[16]; new SecureRandom().nextBytes(r); String nonce = hex(r); byte[] ask = ("switchback? " + nonce).getBytes(StandardCharsets.UTF_8);
        try (DatagramSocket s = new DatagramSocket()) {
            s.setBroadcast(true); s.setSoTimeout(1000);
            for (int i = 0; i < 3; i++) {
                s.send(new DatagramPacket(ask, ask.length, InetAddress.getByName("255.255.255.255"), u.getPort()));
                try {
                    DatagramPacket p = new DatagramPacket(new byte[200], 200); s.receive(p);
                    String[] a = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8).split(" ");
                    if (a.length != 2 || !a[0].matches("\\d{1,5}") || !MessageDigest.isEqual(sign("here\n" + nonce + "\n" + a[0]).getBytes(StandardCharsets.UTF_8), a[1].getBytes(StandardCharsets.UTF_8))) continue;
                    String url = "http://" + p.getAddress().getHostAddress() + ":" + a[0];
                    cfg.edit().putString("backup_url", url).apply(); Log.i("RedRock", "companion found at " + url); return;
                } catch (SocketTimeoutException ignored) { }
            }
        }
        throw new IOException("the companion is not on the network");
    }

    private String call(String method, String path, String body) throws Exception {
        byte[] b = body.getBytes(StandardCharsets.UTF_8); String date = String.valueOf(System.currentTimeMillis() / 1000);
        HttpURLConnection c = (HttpURLConnection) new URL(cfg.getString("backup_url", "") + path).openConnection();
        try {
            c.setConnectTimeout(5000); c.setReadTimeout(20000); c.setRequestMethod(method); c.setInstanceFollowRedirects(false);
            c.setRequestProperty("X-Date", date); c.setRequestProperty("X-Sign", sign(method + "\n" + path + "\n" + date + "\n" + sha(b)));
            if (method.equals("PUT")) { c.setDoOutput(true); c.setFixedLengthStreamingMode(b.length); c.getOutputStream().write(b); }
            int code = c.getResponseCode(); if (code != 200) throw new IOException("the companion answered " + code);
            byte[] r; try (InputStream in = c.getInputStream()) { ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] t = new byte[16384]; for (int n; (n = in.read(t)) > 0; ) o.write(t, 0, n); r = o.toByteArray(); }
            byte[] want = sign("answer\n" + method + "\n" + path + "\n" + date + "\n" + sha(r)).getBytes(StandardCharsets.UTF_8);
            if (!MessageDigest.isEqual(want, String.valueOf(c.getHeaderField("X-Sign")).getBytes(StandardCharsets.UTF_8))) throw new IOException("that is not the paired companion");
            return new String(r, StandardCharsets.UTF_8);
        } finally { c.disconnect(); }
    }

    private String sign(String s) throws Exception {
        Mac m = Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(cfg.getString("backup_key", "").getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return hex(m.doFinal(s.getBytes(StandardCharsets.UTF_8)));
    }
    private static String sha(byte[] b) throws Exception { return hex(MessageDigest.getInstance("SHA-256").digest(b)); }
    private static String hex(byte[] b) { StringBuilder s = new StringBuilder(); for (byte x : b) s.append(String.format("%02x", x & 255)); return s.toString(); }
}
