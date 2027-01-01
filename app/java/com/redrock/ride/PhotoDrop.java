package com.redrock.ride;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.wifi.WifiManager;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;

/**
 * Rider photos. A phone on the same Wi-Fi opens a small page served by the bike and sends one picture.
 * The page exists only while the photo screen is open (ten minutes at most), behind a one-time code,
 * and all it can do is replace that one rider's photo.
 */
final class PhotoDrop {
    private static final int MAX = 3 * 1024 * 1024, SIDE = 512, OPEN_MS = 10 * 60000;
    private final Context ctx;
    private volatile ServerSocket server;
    private volatile String rider = "", code = "";
    private volatile long until;
    private volatile int wrong;

    PhotoDrop(Context c) { ctx = c; }

    private File file(String id) { return new File(new File(ctx.getFilesDir(), "photos"), id.replaceAll("[^A-Za-z0-9]", "") + ".jpg"); }

    String read(String id) {
        try { return "data:image/jpeg;base64," + Base64.encodeToString(Files.readAllBytes(file(id).toPath()), Base64.NO_WRAP); } catch (IOException e) { return ""; }
    }

    void remove(String id) { file(id).delete(); }

    synchronized String start(String id) {
        stop();
        int ip = 0;
        try { ip = ((WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE)).getConnectionInfo().getIpAddress(); } catch (Exception ignored) { }
        if (ip == 0) return "";
        try {
            ServerSocket s = new ServerSocket(); s.setReuseAddress(true);
            try { s.bind(new InetSocketAddress(8080)); } catch (IOException busy) { s.close(); s = new ServerSocket(0); }
            rider = id; code = String.valueOf(100000 + new SecureRandom().nextInt(900000)); wrong = 0; until = SystemClock.elapsedRealtime() + OPEN_MS; server = s;
            final ServerSocket mine = s; new Thread(() -> listen(mine), "photo-drop").start();
            return "http://" + (ip & 255) + "." + (ip >> 8 & 255) + "." + (ip >> 16 & 255) + "." + (ip >> 24 & 255) + ":" + s.getLocalPort() + "/" + code;
        } catch (IOException e) { Log.w("RedRock", "photo page " + e); return ""; }
    }

    synchronized void stop() { ServerSocket s = server; server = null; code = ""; if (s != null) try { s.close(); } catch (IOException ignored) { } }

    private void listen(ServerSocket s) {
        try {
            s.setSoTimeout(2000);
            while (server == s && SystemClock.elapsedRealtime() < until && wrong < 10) {
                try { Socket c = s.accept(); new Thread(() -> { try (Socket x = c) { x.setSoTimeout(8000); answer(x); } catch (IOException ignored) { } }, "photo-client").start(); }   // phones open spare connections, so never wait on one
                catch (java.net.SocketTimeoutException ignored) { }
                catch (IOException e) { if (server == s) Log.w("RedRock", "photo page " + e); }
            }
        } catch (IOException ignored) { }
        try { s.close(); } catch (IOException ignored) { }
    }

    private void answer(Socket c) throws IOException {
        InputStream in = c.getInputStream(); OutputStream out = c.getOutputStream();
        ByteArrayOutputStream h = new ByteArrayOutputStream(); int b, end = 0;
        while (end < 4 && h.size() < 8192 && (b = in.read()) >= 0) { h.write(b); end = b == (end % 2 == 0 ? '\r' : '\n') ? end + 1 : b == '\r' ? 1 : 0; }
        String[] lines = h.toString("UTF-8").split("\r\n"), req = lines[0].split(" ");
        if (req.length < 2) return;
        if (req[1].equals("/favicon.ico")) { send(out, "404 Not Found", "text/plain", "none"); return; }
        if (code.isEmpty() || !req[1].equals("/" + code)) { wrong++; send(out, "404 Not Found", "text/plain", "This link has expired. Open the photo screen on the bike again."); return; }
        if (req[0].equals("GET")) { send(out, "200 OK", "text/html", PAGE); return; }
        int len = 0;
        for (String l : lines) if (l.toLowerCase(java.util.Locale.ROOT).startsWith("content-length:")) try { len = Integer.parseInt(l.substring(15).trim()); } catch (NumberFormatException ignored) { }
        if (!req[0].equals("POST") || len <= 0 || len > MAX) { send(out, "400 Bad Request", "text/plain", "That picture is too big."); return; }
        byte[] body = new byte[len]; int n = 0, r;
        while (n < len && (r = in.read(body, n, len - n)) > 0) n += r;
        if (n == len && save(body)) send(out, "200 OK", "text/plain", "ok"); else send(out, "400 Bad Request", "text/plain", "That is not a picture the bike can read.");
    }

    /** Decodes, crops to a square and writes a fresh JPEG, so only a real picture is ever stored. */
    private boolean save(byte[] raw) {
        BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(raw, 0, raw.length, o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return false;
        o.inJustDecodeBounds = false; o.inSampleSize = Math.max(1, Math.min(o.outWidth, o.outHeight) / SIDE);
        Bitmap p = BitmapFactory.decodeByteArray(raw, 0, raw.length, o); if (p == null) return false;
        int s = Math.min(p.getWidth(), p.getHeight());
        Bitmap q = Bitmap.createScaledBitmap(Bitmap.createBitmap(p, (p.getWidth() - s) / 2, (p.getHeight() - s) / 2, s, s), SIDE, SIDE, true);
        File f = file(rider), t = new File(f.getPath() + ".tmp"); f.getParentFile().mkdirs();
        try (FileOutputStream w = new FileOutputStream(t)) { q.compress(Bitmap.CompressFormat.JPEG, 88, w); } catch (IOException e) { Log.w("RedRock", "photo " + e); return false; }
        return t.renameTo(f);
    }

    private static void send(OutputStream out, String status, String type, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        out.write(("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "; charset=utf-8\r\nContent-Length: " + b.length + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(b); out.flush();
    }

    // The phone shrinks and crops the picture first, so any format the phone can show will work.
    private static final String PAGE = "<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'><title>Rider photo</title>"
        + "<style>body{margin:0;min-height:100vh;display:grid;place-content:center;justify-items:center;gap:22px;background:#2a1613;color:#fff8f4;font:18px/1.4 -apple-system,Roboto,sans-serif;text-align:center;padding:24px;box-sizing:border-box}"
        + "canvas{width:240px;height:240px;border-radius:50%;background:#4a2a22}label,button{display:block;box-sizing:border-box;width:280px;padding:18px;border:0;border-radius:32px;background:#fff8f4;color:#35130a;font:600 18px sans-serif}button{background:#ff7d45}button[hidden]{display:none}input{position:absolute;opacity:0;width:1px;height:1px}</style>"
        + "<h1 style='font-weight:300;margin:0'>Rider photo</h1><canvas id=c width=512 height=512></canvas><label>Choose a photo<input id=f type=file accept='image/*'></label><button id=b hidden>Send to the bike</button><p id=p role=status></p>"
        + "<script>const g=i=>document.getElementById(i),x=g('c').getContext('2d');"
        + "g('f').onchange=()=>{const f=g('f').files[0];if(!f)return;const i=new Image;i.onload=()=>{const s=Math.min(i.naturalWidth,i.naturalHeight);x.drawImage(i,(i.naturalWidth-s)/2,(i.naturalHeight-s)/2,s,s,0,0,512,512);g('b').hidden=false;g('p').textContent=''};i.onerror=()=>g('p').textContent='That file is not a picture.';i.src=URL.createObjectURL(f)};"
        + "g('b').onclick=()=>{g('p').textContent='Sending\\u2026';g('c').toBlob(async b=>{try{const r=await fetch(location.pathname,{method:'POST',body:b});if(!r.ok)throw Error(await r.text());g('b').hidden=true;g('p').textContent='Done. Look at the bike.'}catch(e){g('p').textContent='It did not arrive. Keep the photo screen open on the bike and try again.'}},'image/jpeg',.88)}</script>";
}
