package com.redrock.ride;

import android.content.SharedPreferences;
import android.util.Log;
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
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * The signed line to the companion, used by the bike and by the phone app. Address and key are backup_url and backup_key
 * in cfg. "hail" is the word this device calls out with; the companion answers each word with that device's key.
 */
final class Companion {
    private final SharedPreferences cfg;
    private final String hail;

    Companion(SharedPreferences cfg, String hail) { this.cfg = cfg; this.hail = hail; }

    /** Makes sure the companion is where we last saw it. If not, calls out to the whole home network, as the router may have given it a new address. */
    void reach() throws Exception {
        URL u = new URL(cfg.getString("backup_url", ""));
        try (Socket s = new Socket()) { s.connect(new InetSocketAddress(u.getHost(), u.getPort()), 3000); return; } catch (IOException e) { Log.i("RedRock", "companion not at " + u.getHost() + ", looking for it"); }
        byte[] r = new byte[16]; new SecureRandom().nextBytes(r); String nonce = hex(r); byte[] ask = (hail + "? " + nonce).getBytes(StandardCharsets.UTF_8);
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

    String call(String method, String path, String body) throws Exception {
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
