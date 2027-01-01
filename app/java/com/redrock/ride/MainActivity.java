package com.redrock.ride;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Base64;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;

public class MainActivity extends Activity {
    private WebView web;
    private final PhotoDrop drop = new PhotoDrop(this);
    static volatile MainActivity live;
    /** Our screens are what the rider sees. */
    static volatile boolean front;
    /** An app was installed or removed: refresh the dock. */
    private final BroadcastReceiver apps = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { if (web != null) web.evaluateJavascript("window.loadApps&&loadApps(true)", null); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        live = this;
        startForegroundService(new Intent(this, RideService.class));
        // Android 10 returns no BLE scan results without location permission, so the on-bike
        // heart-rate strap won't connect. Ask once; on grant, re-arm the strap scan immediately.
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{ Manifest.permission.ACCESS_FINE_LOCATION }, 7);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hidePelotonBar();
        makeWeb();
        IntentFilter f = new IntentFilter(Intent.ACTION_PACKAGE_ADDED); f.addAction(Intent.ACTION_PACKAGE_REMOVED); f.addDataScheme("package");
        registerReceiver(apps, f);
    }

    /** Peloton's Android shows its bottom bar even over full-screen apps, unless the window in front carries this private flag.
     *  It counts for this window only, so the bar and its home button are still there in other apps. */
    private void hidePelotonBar() {
        if (!"Peloton".equalsIgnoreCase(Build.BRAND)) return;
        try {
            WindowManager.LayoutParams a = getWindow().getAttributes(); java.lang.reflect.Field f = WindowManager.LayoutParams.class.getField("privateFlags");
            f.setInt(a, f.getInt(a) | 0x80000000); getWindow().setAttributes(a);
        } catch (ReflectiveOperationException e) { Log.w("RedRock", "Peloton bar stays", e); }
    }

    private void makeWeb() {
        web = new WebView(this);
        web.setBackgroundColor(0xFF000000);
        WebSettings s = web.getSettings(); s.setJavaScriptEnabled(true); s.setTextZoom(100);
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onConsoleMessage(ConsoleMessage m) { Log.i("RedRock", "js:" + m.lineNumber() + " " + m.message()); return true; }
        });
        web.setWebViewClient(new WebViewClient() {
            /** Covers from the music player. Nothing at this address is on the internet. */
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest q) {
                if (!"art.local".equals(q.getUrl().getHost())) return null;
                RideService s = RideService.live; java.io.InputStream in = s == null ? null : s.music.art(q.getUrl());
                return in != null ? new WebResourceResponse("image/*", null, in) : new WebResourceResponse("text/plain", "utf-8", 404, "None", new java.util.HashMap<>(), new java.io.ByteArrayInputStream(new byte[0]));
            }
            /** The screens crashed or Android took their memory. The ride goes on in RideService, so just draw them again. */
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                Log.w("RedRock", "screens restarted, crashed=" + d.didCrash());
                if (v == web) { ((android.view.ViewGroup) v.getParent()).removeView(v); v.destroy(); makeWeb(); }
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "Bike");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }
    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == 7 && res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) {   // re-arm the strap scan now that scanning is allowed
            boolean on = getSharedPreferences("cfg", MODE_PRIVATE).getBoolean("hr_on", true);
            try { startService(new Intent(this, RideService.class).putExtra("hr_on", on ? 1 : 0)); } catch (Exception e) { Log.w("RedRock", "hr re-arm", e); }
        }
    }
    @Override protected void onStart() { super.onStart(); front = true; hud(false); web.onResume(); RideService s = RideService.live; if (s != null) setKeepAwake(s.isAwake()); }
    @Override protected void onStop() { super.onStop(); front = false; drop.stop(); web.onPause(); hud(true); }
    @Override protected void onDestroy() { unregisterReceiver(apps); if (live == this) live = null; super.onDestroy(); }
    /** Runs a script in the screens, also while another app is in front. */
    void js(String s) { runOnUiThread(() -> web.evaluateJavascript(s, null)); }
    void setKeepAwake(boolean on) { runOnUiThread(() -> { if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); }); }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); if (i.hasCategory(Intent.CATEGORY_HOME)) web.evaluateJavascript("window.goHome&&goHome()", null); }
    @Override public void onBackPressed() { web.evaluateJavascript("window.goBack&&goBack()", null); }
    @Override public void onWindowFocusChanged(boolean f) {
        super.onWindowFocusChanged(f);
        if (f) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }
    private static void hud(boolean on) { RideService s = RideService.live; if (s != null) s.showHud(on); }

    final class Bridge {
        @JavascriptInterface public String state() { RideService s = RideService.live; return s == null ? "{\"live\":false}" : s.state(); }
        @JavascriptInterface public void defaults(String json) { RideService s = RideService.live; if (s != null) s.setDefaults(json); }
        @JavascriptInterface public boolean begin(String json) { try { RideService.live.begin(json); return true; } catch (Exception e) { Log.e("RedRock", "begin", e); return false; } }
        @JavascriptInterface public void hr(boolean on) { RideService s = RideService.live; if (s != null) s.setHr(on); }
        /** One resistance level up or down. ResLimiter has the last word. */
        @JavascriptInterface public void nudge(int by) { RideService s = RideService.live; if (s != null && s.link != null) s.link.nudge(by); }
        @JavascriptInterface public void trainer(boolean on) { RideService s = RideService.live; if (s != null) s.setTrainer(on); }
        @JavascriptInterface public void toggle() { RideService s = RideService.live; if (s != null) s.toggle(); }
        @JavascriptInterface public String end() { RideService s = RideService.live; return String.valueOf(s == null ? 0 : s.end()); }
        @JavascriptInterface public String trace() { try { return RideService.live.ride.full().toString(); } catch (Exception e) { return "null"; } }
        @JavascriptInterface public String rides() { return Store.get(MainActivity.this).list().toString(); }
        @JavascriptInterface public String ride(String id) { try { return Store.get(MainActivity.this).read(Long.parseLong(id)); } catch (Exception e) { return "null"; } }
        @JavascriptInterface public void remove(String id) { RideService s = RideService.live; Store.get(MainActivity.this).delete(Long.parseLong(id), s != null && s.backup.on()); if (s != null) s.backup.now(); }
        @JavascriptInterface public String pref(String k) { return getSharedPreferences("p", 0).getString(k, ""); }
        @JavascriptInterface public void setPref(String k, String v) { getSharedPreferences("p", 0).edit().putString(k, v).apply(); RideService s = RideService.live; if (s != null && (k.equals("user") || k.startsWith("hrdev_"))) s.hr.relink(); }
        /** Session engine: the samples from second n on, the session of the ride in progress, and its text for the floating bar. */
        @JavascriptInterface public String since(int n) { RideService s = RideService.live; Ride r = s == null ? null : s.ride; return r == null ? "null" : r.since(n); }
        @JavascriptInterface public String session() { RideService s = RideService.live; Ride r = s == null ? null : s.ride; return r == null || r.session == null ? "null" : r.session.toString(); }
        @JavascriptInterface public void hud(String value, String label) { RideService s = RideService.live; if (s != null) s.hudText = new String[]{value, label}; }
        @JavascriptInterface public void hrSearch(boolean on) { RideService s = RideService.live; if (s != null) s.hr.search(on); }
        @JavascriptInterface public String hrFound() { RideService s = RideService.live; return s == null ? "[]" : s.hr.found(); }
        @JavascriptInterface public String backup() { RideService s = RideService.live; return s == null ? "{}" : s.backup.status(); }
        /** Music: what is playing, the buttons, and the library. Changes and answers arrive as PelotonOS.music and PelotonOS.musicItems. */
        @JavascriptInterface public String music() { RideService s = RideService.live; return s == null ? "{}" : s.music.state(); }
        @JavascriptInterface public void musicDo(String what, String arg) { RideService s = RideService.live; if (s != null) s.music.act(what, arg); }
        @JavascriptInterface public void musicBrowse(String id) { RideService s = RideService.live; if (s != null) s.music.browse(id); }
        @JavascriptInterface public void musicFind(String words) { RideService s = RideService.live; if (s != null) s.music.find(words); }
        @JavascriptInterface public String songArt(String id) { RideService s = RideService.live; return s == null ? "" : s.music.songArt(id); }
        /** Videos: folders and search answer as PelotonOS.videoItems. Playing opens NewPipe on top of our screens. */
        @JavascriptInterface public void videoBrowse(String id) { RideService s = RideService.live; if (s != null) s.video.browse(id); }
        @JavascriptInterface public void videoFind(String words) { RideService s = RideService.live; if (s != null) s.video.find(words); }
        @JavascriptInterface public void videoPlay(String json, int i) { RideService s = RideService.live; if (s != null) s.video.play(json, i); }
        @JavascriptInterface public void videoPage(String kind, String url, String title) { RideService s = RideService.live; if (s != null) s.video.page(kind, url, title, false); }
        @JavascriptInterface public void videoBack() { RideService s = RideService.live; if (s != null) s.video.back(); }
        @JavascriptInterface public void musicAccess() { startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        @JavascriptInterface public void settings() { startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        /** Brightness of the whole tablet, 20 to 100, so videos and other apps follow too. -1 until Android lets us change it.
         *  Squared, because the eye sees the low end of the backlight's 0 to 255 much more finely than the top. */
        @JavascriptInterface public int brightness() {
            if (!Settings.System.canWrite(MainActivity.this)) return -1;
            return (int) Math.round(100 * Math.sqrt(Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 255) / 255.0));
        }
        @JavascriptInterface public void setBrightness(int percent) {
            if (!Settings.System.canWrite(MainActivity.this)) return;
            double p = Math.max(20, Math.min(100, percent)) / 100.0;   // 20 is a backlight of 10, the lowest this tablet goes
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, (int) Math.round(255 * p * p));
        }
        @JavascriptInterface public void brightnessAccess() { startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:" + getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        @JavascriptInterface public boolean open(String pkg) {
            Intent i = getPackageManager().getLaunchIntentForPackage(pkg); if (i == null) return false;
            try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true; } catch (Exception e) { Log.w("RedRock", e); return false; }
        }
        /** A film or show on its own page in Nuvio. id is IMDb's. False = Nuvio did not open. */
        @JavascriptInterface public boolean nuvio(String type, String id) {
            android.net.Uri u = new android.net.Uri.Builder().scheme("nuvio").authority("meta").appendQueryParameter("type", type).appendQueryParameter("id", id).build();
            try { startActivity(new Intent(Intent.ACTION_VIEW, u).setPackage("com.nuvio.app").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true; } catch (Exception e) { Log.w("RedRock", "nuvio", e); return false; }
        }
        /** ROUVY tile: opens the Moonlight stream of the computer named in setup.js, or just Moonlight when none is set. False = Moonlight is not installed. */
        @JavascriptInterface public boolean stream(String name, String uuid) {
            if (uuid.isEmpty()) {                          // set over the cable with --es pc_name and --es pc_uuid
                android.content.SharedPreferences c = getSharedPreferences("cfg", MODE_PRIVATE);
                name = c.getString("pc_name", ""); uuid = c.getString("pc_uuid", "");
            }
            if (!uuid.isEmpty()) try {
                startActivity(new Intent(Intent.ACTION_VIEW).setClassName("com.limelight", "com.limelight.ShortcutTrampoline").putExtra("Name", name).putExtra("UUID", uuid).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return true;
            } catch (Exception e) { Log.w("RedRock", "stream", e); }
            return open("com.limelight");
        }
        /** Rider photos: "" when that rider has none. */
        @JavascriptInterface public String photo(String id) { return drop.read(id); }
        /** Opens a page on the home network where a phone can send this rider's photo. Returns its address, or "" without Wi-Fi. */
        @JavascriptInterface public String photoStart(String id) { return drop.start(id); }
        @JavascriptInterface public void photoStop() { drop.stop(); }
        @JavascriptInterface public void photoRemove(String id) { drop.remove(id); }
        @JavascriptInterface public String apps() {
            JSONArray out = new JSONArray();
            for (ResolveInfo r : getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) try {
                if (r.activityInfo.packageName.equals(getPackageName())) continue;
                out.put(new JSONObject().put("pkg", r.activityInfo.packageName).put("name", r.loadLabel(getPackageManager()).toString()).put("icon", png(r.loadIcon(getPackageManager()))));
            } catch (Exception e) { Log.w("RedRock", e); }
            return out.toString();
        }
        private String png(Drawable d) {
            Bitmap b = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888); d.setBounds(0, 0, 144, 144); d.draw(new Canvas(b));
            ByteArrayOutputStream o = new ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.PNG, 100, o); return "data:image/png;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
        }
    }
}
