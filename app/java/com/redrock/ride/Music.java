package com.redrock.ride;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.AudioManager;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.browse.MediaBrowser;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Parcelable;
import android.os.Process;
import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.os.ResultReceiver;
import android.util.Base64;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The music player. Metrolist plays in the background; this shows and steers it, and reads its library the way a car screen does.
 * What is playing and the buttons work for any other player too, such as a video in NewPipe.
 * Everything runs on the main thread, except state(), art() and the bridge calls, which may come from any thread.
 */
final class Music {
    static final String PKG = "com.metrolist.music";
    private static final String SERVICE = "com.metrolist.android.playback.MusicService", ART = PKG + ".media-artwork";
    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final java.util.concurrent.ExecutorService work = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final ComponentName access;
    private final MediaSessionManager sessions;
    private final AudioManager audio;
    private MediaController now;             // what the buttons act on
    private MediaBrowser browser;
    private Messenger search, replies;       // the library's second channel, which has the search
    private final List<Runnable> waiting = new ArrayList<>();
    private boolean listening;
    private volatile String state = "{}";
    /** A song Metrolist is playing right now. id is YouTube's, key also changes with the place in the queue. */
    static final class Track { final String id, key, title, artist; Track(String id, String key, String title, String artist) { this.id = id; this.key = key; this.title = title; this.artist = artist; } }
    volatile Track track;
    private final java.io.File covers;
    private int listRun;
    private volatile Bitmap cover; private volatile Uri coverUri;
    private volatile String coverKey = ""; private volatile int tint = 0xFF4D5351;

    Music(Context c) {
        ctx = c; access = new ComponentName(c, MusicAccess.class);
        sessions = c.getSystemService(MediaSessionManager.class); audio = c.getSystemService(AudioManager.class);
        covers = new java.io.File(c.getFilesDir(), "covers"); covers.mkdirs();
        main.post(this::look);
    }

    void stop() {
        if (listening) sessions.removeOnActiveSessionsChangedListener(changed);
        if (now != null) now.unregisterCallback(cb);
        drop(); main.removeCallbacksAndMessages(null); work.shutdown();
    }

    boolean allowed() { return ctx.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(access); }
    private boolean installed() { try { ctx.getPackageManager().getPackageInfo(PKG, 0); return true; } catch (PackageManager.NameNotFoundException e) { return false; } }

    /* ---- what is playing ---- */
    private final MediaSessionManager.OnActiveSessionsChangedListener changed = l -> choose(l);
    private final MediaController.Callback cb = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata m) { soon(); }
        @Override public void onPlaybackStateChanged(PlaybackState s) { soon(); }
        @Override public void onSessionDestroyed() { use(null); look(); }
    };
    private final Runnable publish = this::publish;
    private void soon() { main.removeCallbacks(publish); main.postDelayed(publish, 60); }   // several changes arrive together when a song ends

    /** Finds the players. Called at the start and when the screens ask, because notification access can be given at any time. */
    void look() {
        try {
            if (!allowed()) { soon(); return; }
            if (!listening) { sessions.addOnActiveSessionsChangedListener(changed, access, main); listening = true; }
            choose(sessions.getActiveSessions(access));
        } catch (SecurityException e) { Log.w("RedRock", "music access", e); }
    }

    /** The one that is playing; otherwise the one it was; otherwise Metrolist; otherwise the first. */
    private void choose(List<MediaController> all) {
        MediaController pick = null, same = null, own = null;
        if (all != null) for (MediaController c : all) {
            if (c.getPackageName().equals(ctx.getPackageName()) || c.getPackageName().startsWith("com.android.")) continue;
            if (pick == null && playing(c)) pick = c;
            if (now != null && c.getSessionToken().equals(now.getSessionToken())) same = c;
            if (c.getPackageName().equals(PKG)) own = c;
            watch(c);
        }
        if (pick == null) pick = same != null ? same : own;
        use(pick);
    }
    /** Other players tell us when they start, so the buttons move to them. */
    private final List<MediaController> watched = new ArrayList<>();
    private void watch(MediaController c) {
        for (MediaController w : watched) if (w.getSessionToken().equals(c.getSessionToken())) return;
        watched.add(c);
        c.registerCallback(new MediaController.Callback() {
            @Override public void onPlaybackStateChanged(PlaybackState s) { if (s != null && s.getState() == PlaybackState.STATE_PLAYING) use(c); }
            @Override public void onSessionDestroyed() { watched.remove(c); c.unregisterCallback(this); }
        }, main);
    }
    private void use(MediaController c) {
        if (c != null && now != null && c.getSessionToken().equals(now.getSessionToken())) { soon(); return; }
        if (now != null) now.unregisterCallback(cb);
        now = c; if (c != null) c.registerCallback(cb, main);
        soon();
    }
    private static boolean playing(MediaController c) { PlaybackState s = c.getPlaybackState(); return s != null && (s.getState() == PlaybackState.STATE_PLAYING || s.getState() == PlaybackState.STATE_BUFFERING); }

    private static String str(MediaMetadata m, String... keys) { for (String k : keys) { String s = m.getString(k); if (s != null && !s.isEmpty()) return s; } return ""; }

    private void publish() {
        try {
            JSONObject o = new JSONObject().put("installed", installed()).put("allowed", allowed()).put("vol", volume());
            MediaController c = now; MediaMetadata m = c == null ? null : c.getMetadata(); PlaybackState s = c == null ? null : c.getPlaybackState();
            String title = m == null ? "" : str(m, MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
            track = title.isEmpty() || !c.getPackageName().equals(PKG) || s == null || s.getState() != PlaybackState.STATE_PLAYING ? null : trackOf(m, title);
            if (!title.isEmpty()) {
                String uri = str(m, MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI);
                Bitmap b = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART); if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
                cover(c.getPackageName() + "|" + title + "|" + uri, b, uri);
                boolean on = playing(c); long at = s == null ? 0 : s.getPosition();
                if (on && s.getState() == PlaybackState.STATE_PLAYING && s.getLastPositionUpdateTime() > 0) at += (long) ((android.os.SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed());
                o.put("song", new JSONObject().put("title", title).put("artist", str(m, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE))
                    .put("own", c.getPackageName().equals(PKG)).put("playing", on).put("wait", s != null && s.getState() == PlaybackState.STATE_BUFFERING)
                    .put("dur", Math.max(0, m.getLong(MediaMetadata.METADATA_KEY_DURATION))).put("at", Math.max(0, at)).put("when", System.currentTimeMillis())
                    .put("art", coverKey.isEmpty() ? "" : "https://art.local/now?" + Integer.toHexString(coverKey.hashCode())).put("tint", String.format("#%06x", tint & 0xFFFFFF))
                    .put("can", actions(s)));
            }
            state = o.toString(); tell("music", state);
        } catch (JSONException e) { Log.w("RedRock", "music", e); }
    }
    private static final String SONG = "auto:song:", QUEUED = "auto:queue:", LIST = "auto:playlist:youtube:";   // ids in Metrolist's library; the last part is YouTube's id in base64
    private static Track trackOf(MediaMetadata m, String title) {
        String key = str(m, MediaMetadata.METADATA_KEY_MEDIA_ID), id = key.startsWith(QUEUED) ? text(key.substring(key.lastIndexOf(':') + 1)) : key;
        return id.isEmpty() ? null : new Track(id, key, title, str(m, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE));
    }
    private static String text(String code) { try { return new String(Base64.decode(code, Base64.URL_SAFE), java.nio.charset.StandardCharsets.UTF_8); } catch (IllegalArgumentException e) { return ""; } }
    private static String code(String id) { return Base64.encodeToString(id.getBytes(java.nio.charset.StandardCharsets.UTF_8), Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP); }

    private static JSONObject actions(PlaybackState s) throws JSONException {
        JSONObject o = new JSONObject(); if (s == null) return o;
        long a = s.getActions();
        o.put("next", (a & PlaybackState.ACTION_SKIP_TO_NEXT) != 0).put("prev", (a & PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0).put("seek", (a & PlaybackState.ACTION_SEEK_TO) != 0);
        for (PlaybackState.CustomAction x : s.getCustomActions()) o.put(x.getAction(), String.valueOf(x.getName()));   // like, shuffle and so on, with what a tap would do
        return o;
    }
    String state() { return state; }
    private static void tell(String what, String json) { MainActivity m = MainActivity.live; if (m != null) m.js("window.PelotonOS&&PelotonOS." + what + "(" + json.replace("\u2028", " ").replace("\u2029", " ") + ")"); }

    /* ---- covers ---- */
    private void cover(String key, Bitmap b, String uri) {
        Uri u = uri.startsWith("content://" + ART + "/") ? Uri.parse(uri) : null;
        if (key.equals(coverKey) && (b == null) == (cover == null)) return;
        if (b == null && u == null) { coverKey = ""; cover = null; coverUri = null; tint = 0xFF4D5351; return; }
        coverKey = key; cover = b; coverUri = u;
        try { work.execute(() -> {
            Bitmap x = b; if (x == null) try (InputStream in = ctx.getContentResolver().openInputStream(u)) { x = BitmapFactory.decodeStream(in); } catch (Exception e) { Log.w("RedRock", "cover", e); }
            if (x == null || !key.equals(coverKey)) return;
            int t = tintOf(x); main.post(() -> { if (key.equals(coverKey) && t != tint) { tint = t; publish(); } });
        }); } catch (java.util.concurrent.RejectedExecutionException ignored) { }
    }
    private java.io.File coverFile(String id) { return new java.io.File(covers, code(id) + ".jpg"); }
    /** Keeps a small copy of the cover of a song that was ridden to, because Metrolist only hands out covers it showed recently. */
    void keepCover(Track t) {
        java.io.File f = coverFile(t.id); String key = coverKey; if (f.exists() || !key.startsWith(PKG + "|" + t.title + "|")) return;
        Bitmap b = cover; Uri u = coverUri;
        try { work.execute(() -> {
            Bitmap x = b; if (x == null && u != null) try (InputStream in = ctx.getContentResolver().openInputStream(u)) { x = BitmapFactory.decodeStream(in); } catch (Exception e) { Log.w("RedRock", "cover", e); }
            if (x == null) return;
            if (x.getConfig() == Bitmap.Config.HARDWARE) x = x.copy(Bitmap.Config.ARGB_8888, false);
            int side = Math.min(x.getWidth(), x.getHeight()); x = Bitmap.createScaledBitmap(Bitmap.createBitmap(x, (x.getWidth() - side) / 2, (x.getHeight() - side) / 2, side, side), 288, 288, true);
            java.io.File part = new java.io.File(f.getPath() + ".tmp");
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(part)) { x.compress(Bitmap.CompressFormat.JPEG, 85, o); } catch (java.io.IOException e) { Log.w("RedRock", "cover", e); return; }
            part.renameTo(f);
        }); } catch (java.util.concurrent.RejectedExecutionException ignored) { }
    }
    /** The address of a kept cover, or nothing. */
    String songArt(String id) { return coverFile(id).exists() ? "https://art.local/song?id=" + Uri.encode(id) : ""; }

    /** The cover's strongest colour, dark enough for white text. */
    private static int tintOf(Bitmap b) {
        Bitmap soft = b.getConfig() == Bitmap.Config.HARDWARE ? b.copy(Bitmap.Config.ARGB_8888, false) : b, s = Bitmap.createScaledBitmap(soft, 24, 24, true);
        float[] hsv = new float[3], sum = new float[12]; double[] x = new double[12], y = new double[12], sat = new double[12];
        for (int i = 0; i < 576; i++) {
            Color.colorToHSV(s.getPixel(i % 24, i / 24), hsv); float w = hsv[1] * hsv[2] + .01f; int k = (int) (hsv[0] / 30) % 12; double h = Math.toRadians(hsv[0]);
            sum[k] += w; x[k] += w * Math.cos(h); y[k] += w * Math.sin(h); sat[k] += w * hsv[1];
        }
        int best = 0; for (int k = 1; k < 12; k++) if (sum[k] > sum[best]) best = k;
        double h = Math.toDegrees(Math.atan2(y[best], x[best]));
        return Color.HSVToColor(new float[]{(float) ((h + 360) % 360), sum[best] < 12 ? .06f : (float) Math.max(.2, Math.min(.62, sat[best] / sum[best])), .38f});
    }
    /** Pictures for the screens: https://art.local/now is the current cover, https://art.local/item?u= one from the library. */
    InputStream art(Uri page) {
        try {
            if ("/now".equals(page.getPath())) {
                Uri u = coverUri; if (u != null) try { return ctx.getContentResolver().openInputStream(u); } catch (Exception ignored) { }
                Bitmap b = cover; if (b == null) return null;
                ByteArrayOutputStream o = new ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, 90, o); return new ByteArrayInputStream(o.toByteArray());
            }
            if ("/song".equals(page.getPath())) return new java.io.FileInputStream(coverFile(page.getQueryParameter("id")));
            Uri u = Uri.parse(page.getQueryParameter("u"));
            return ART.equals(u.getAuthority()) ? ctx.getContentResolver().openInputStream(u) : null;
        } catch (Exception e) { return null; }
    }

    /* ---- buttons ---- */
    private double volume() { return audio.getStreamVolume(AudioManager.STREAM_MUSIC) / (double) audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC); }

    void act(String what, String arg) { main.post(() -> {
        try {
            if (what.equals("look")) { look(); return; }
            if (what.equals("volume")) { int v = audio.getStreamVolume(AudioManager.STREAM_MUSIC) + (arg.startsWith("-") ? -1 : 1); audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.max(0, Math.min(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), v)), 0); publish(); return; }
            if (what.equals("list")) { JSONArray ids = new JSONArray(arg); int run = ++listRun; connected(() -> playList(ids, 0, run)); return; }
            if (what.equals("id") || what.equals("find")) listRun++;
            if (what.equals("id") || what.equals("find") || now == null) { connected(() -> run(new MediaController(ctx, browser.getSessionToken()), what, arg)); return; }
            run(now, what, arg);
        } catch (Exception e) { Log.w("RedRock", "music " + what, e); }
    }); }
    /** Plays songs by YouTube id, in order. Metrolist takes one to start with and fills the queue with songs like it. Once that one
     *  is on, the others go in right behind it, last one first, so a song it does not know any more leaves no gap. */
    private static final String QUEUE = "android.support.v4.media.session.command.";   // how Android's support library changes a queue
    private void playList(JSONArray ids, int first, int run) {
        if (run != listRun || first >= ids.length()) return;
        Track old = track; String before = old == null ? "" : old.key;
        MediaController c = new MediaController(ctx, browser.getSessionToken()); c.getTransportControls().playFromMediaId(SONG + code(ids.optString(first)), null);
        long until = android.os.SystemClock.uptimeMillis() + 12000;
        main.postDelayed(new Runnable() {
            int next = ids.length() - 1; boolean started;
            @Override public void run() {
                if (run != listRun) return;
                Track t = track; started = started || t != null && !t.key.equals(before) && t.id.equals(ids.optString(first));
                if (!started) { if (android.os.SystemClock.uptimeMillis() > until) connected(() -> playList(ids, first + 1, run)); else main.postDelayed(this, 200); return; }
                if (next <= first) return;
                Bundle b = new Bundle(); b.putInt(QUEUE + "ARGUMENT_INDEX", 1);
                b.putParcelable(QUEUE + "ARGUMENT_MEDIA_DESCRIPTION", new MediaDescription.Builder().setMediaId(SONG + code(ids.optString(next--))).build());
                c.sendCommand(QUEUE + "ADD_QUEUE_ITEM_AT", b, null); main.postDelayed(this, 120);
            }
        }, 200);
    }
    private void run(MediaController c, String what, String arg) {
        MediaController.TransportControls t = c.getTransportControls();
        switch (what) {
            case "play": t.play(); break;
            case "pause": t.pause(); break;
            case "next": t.skipToNext(); break;
            case "prev": t.skipToPrevious(); break;
            case "seek": t.seekTo(Long.parseLong(arg)); break;
            case "id": t.playFromMediaId(arg, null); break;
            case "find": t.playFromSearch(arg, null); break;
            default: t.sendCustomAction(what, null);
        }
    }

    /* ---- the library ---- */
    private void drop() { if (browser != null) { MediaBrowser b = browser; browser = null; search = null; b.disconnect(); } }

    /** Runs f once the library is open. Opening it starts Metrolist in the background. */
    private void connected(Runnable f) {
        if (browser != null && browser.isConnected()) { f.run(); return; }
        waiting.add(f); if (browser != null) return;
        Bundle hints = new Bundle(); hints.putInt("extra_client_version", 1); hints.putInt("extra_calling_pid", Process.myPid());
        browser = new MediaBrowser(ctx, new ComponentName(PKG, SERVICE), new MediaBrowser.ConnectionCallback() {
            @Override public void onConnected() {
                Bundle x = browser.getExtras(); IBinder b = x == null ? null : x.getBinder("extra_messenger");
                if (b != null) try {
                    search = new Messenger(b); replies = new Messenger(new Handler(Looper.getMainLooper()));
                    Bundle d = new Bundle(); d.putString("data_package_name", ctx.getPackageName()); d.putInt("data_calling_pid", Process.myPid()); d.putBundle("data_root_hints", new Bundle());
                    send(6, d);
                } catch (Exception e) { search = null; Log.w("RedRock", "music search", e); }
                List<Runnable> todo = new ArrayList<>(waiting); waiting.clear(); for (Runnable r : todo) r.run();
            }
            @Override public void onConnectionSuspended() { drop(); }
            @Override public void onConnectionFailed() { Log.w("RedRock", "music library did not open"); browser = null; waiting.clear(); tell("musicItems", "null,null"); }
        }, hints);
        browser.connect();
    }
    private void send(int what, Bundle data) throws android.os.RemoteException {
        Message m = Message.obtain(); m.what = what; m.arg1 = 1; data.putInt("data_calling_uid", Process.myUid()); m.setData(data); m.replyTo = replies; search.send(m);
    }

    /** The contents of one folder. The answer goes to PelotonOS.musicItems(id, items), for a long playlist again with every 100 songs more. */
    void browse(String id) { main.post(() -> connected(() -> {
        String list = id.startsWith(LIST) ? text(id.substring(LIST.length())) : "";
        if (list.isEmpty()) load(id, null, 0, 1); else load(id, new JSONArray(), 0, list.startsWith("VLRD") || list.startsWith("RD") ? 1 : 20);   // RD: a mix, which never ends
    })); }
    private static final int PAGE = 100;
    /** sofar: null to ask for everything at once. */
    private void load(String id, JSONArray sofar, int page, int pages) {
        if (browser == null) { answer(id, null); return; }
        Bundle o = new Bundle(); if (sofar != null) { o.putInt(MediaBrowser.EXTRA_PAGE, page); o.putInt(MediaBrowser.EXTRA_PAGE_SIZE, PAGE); }
        MediaBrowser.SubscriptionCallback got = new MediaBrowser.SubscriptionCallback() {
            @Override public void onChildrenLoaded(String parent, List<MediaBrowser.MediaItem> items) {
                if (browser != null) browser.unsubscribe(id, this);
                JSONArray a = sofar == null ? new JSONArray() : sofar; for (MediaBrowser.MediaItem i : items) add(a, i.getDescription(), i.getFlags());
                answer(id, a); if (items.size() >= PAGE && page + 1 < pages) load(id, a, page + 1, pages);
            }
            @Override public void onChildrenLoaded(String parent, List<MediaBrowser.MediaItem> items, Bundle options) { onChildrenLoaded(parent, items); }
            @Override public void onError(String parent) { if (browser != null) browser.unsubscribe(id, this); if (page == 0) answer(id, null); }
            @Override public void onError(String parent, Bundle options) { onError(parent); }
        };
        if (sofar == null) browser.subscribe(id, got); else browser.subscribe(id, o, got);
    }

    /** Songs for some words. The answer goes to PelotonOS.musicItems("find:" + words, items). */
    void find(String words) { main.post(() -> connected(() -> {
        String id = "find:" + words; if (search == null) { answer(id, null); return; }
        Bundle d = new Bundle(); d.putString("data_search_query", words); d.putBundle("data_search_extras", new Bundle());
        d.putParcelable("data_result_receiver", new ResultReceiver((code, data) -> {
            JSONArray a = null;
            if (code == 0 && data != null) try {
                data.setClassLoader(Music.class.getClassLoader()); a = new JSONArray(); Parcelable[] all = data.getParcelableArray("search_results");
                if (all != null) for (Parcelable p : all) { MediaBrowserCompat.MediaItem i = (MediaBrowserCompat.MediaItem) p; add(a, i.description, i.flags); }
            } catch (RuntimeException e) { a = null; Log.w("RedRock", "music results", e); }
            answer(id, a);
        }));
        try { send(8, d); } catch (Exception e) { Log.w("RedRock", "music search", e); answer(id, null); }
    })); }

    private static void add(JSONArray a, MediaDescription d, int flags) {
        try {
            Uri u = d.getIconUri();
            a.put(new JSONObject().put("id", d.getMediaId()).put("title", String.valueOf(d.getTitle())).put("sub", d.getSubtitle() == null ? "" : d.getSubtitle().toString())
                .put("art", u == null || !ART.equals(u.getAuthority()) ? "" : "https://art.local/item?u=" + Uri.encode(u.toString())).put("song", (flags & MediaBrowser.MediaItem.FLAG_PLAYABLE) != 0));
        } catch (JSONException ignored) { }
    }
    private static void answer(String id, JSONArray a) { tell("musicItems", JSONObject.quote(id) + "," + (a == null ? "null" : a.toString())); }
}
