package com.redrock.ride;

import android.content.ComponentName;
import android.content.Context;
import android.media.MediaDescription;
import android.media.browse.MediaBrowser;
import android.media.session.MediaController;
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
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * The library a media app offers to car screens: folders and a search. Metrolist and NewPipe both have one.
 * Answers go to the page as PelotonOS.<answer>(id, items); items is null when it did not work, id is null when the library did not open.
 * Opening it starts the app in the background. Everything runs on the main thread; browse and find may be called from any.
 */
final class Library {
    private static final int PAGE = 100;
    private final Context ctx;
    private final ComponentName service;
    private final String answer;
    private final Function<Uri, String> art;   // a picture's address as the page may load it, or nothing
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Runnable> waiting = new ArrayList<>();
    private MediaBrowser browser;
    private Messenger search, replies;         // the library's second channel, which has the search

    Library(Context c, String pkg, String cls, String answer, Function<Uri, String> art) { ctx = c; service = new ComponentName(pkg, cls); this.answer = answer; this.art = art; }

    void drop() { if (browser != null) { MediaBrowser b = browser; browser = null; search = null; b.disconnect(); } }
    /** The app's player. Only inside open(). */
    MediaController player() { return new MediaController(ctx, browser.getSessionToken()); }

    /** Runs f once the library is open. */
    void open(Runnable f) {
        if (browser != null && browser.isConnected()) { f.run(); return; }
        waiting.add(f); if (browser != null) return;
        Bundle hints = new Bundle(); hints.putInt("extra_client_version", 1); hints.putInt("extra_calling_pid", Process.myPid());
        browser = new MediaBrowser(ctx, service, new MediaBrowser.ConnectionCallback() {
            @Override public void onConnected() {
                Bundle x = browser.getExtras(); IBinder b = x == null ? null : x.getBinder("extra_messenger");
                if (b != null) try {
                    search = new Messenger(b); replies = new Messenger(new Handler(Looper.getMainLooper()));
                    Bundle d = new Bundle(); d.putString("data_package_name", ctx.getPackageName()); d.putInt("data_calling_pid", Process.myPid()); d.putBundle("data_root_hints", new Bundle());
                    send(6, d);
                } catch (Exception e) { search = null; Log.w("RedRock", answer + " search", e); }
                List<Runnable> todo = new ArrayList<>(waiting); waiting.clear(); for (Runnable r : todo) r.run();
            }
            @Override public void onConnectionSuspended() { drop(); }
            @Override public void onConnectionFailed() { Log.w("RedRock", answer + ": the library did not open"); browser = null; waiting.clear(); Music.tell(answer, "null,null"); }
        }, hints);
        browser.connect();
    }
    private void send(int what, Bundle data) throws android.os.RemoteException {
        Message m = Message.obtain(); m.what = what; m.arg1 = 1; data.putInt("data_calling_uid", Process.myUid()); m.setData(data); m.replyTo = replies; search.send(m);
    }

    /** The contents of one folder. pages: 0 asks for everything at once, otherwise at most so many times 100, with an answer after each. */
    void browse(String id, int pages) { main.post(() -> open(() -> load(id, pages == 0 ? null : new JSONArray(), 0, Math.max(1, pages)))); }
    /** sofar: null to ask for everything at once. */
    private void load(String id, JSONArray sofar, int page, int pages) {
        if (browser == null) { answer(id, null); return; }
        Bundle o = new Bundle(); if (sofar != null) { o.putInt(MediaBrowser.EXTRA_PAGE, page); o.putInt(MediaBrowser.EXTRA_PAGE_SIZE, PAGE); }
        MediaBrowser.SubscriptionCallback got = new MediaBrowser.SubscriptionCallback() {
            @Override public void onChildrenLoaded(String parent, List<MediaBrowser.MediaItem> items) {
                if (browser != null) browser.unsubscribe(id, this);
                JSONArray a = sofar == null ? new JSONArray() : sofar; for (MediaBrowser.MediaItem i : items) add(a, i.getDescription(), i.getFlags());
                answer(id, a); if (sofar != null && items.size() >= PAGE && page + 1 < pages) load(id, a, page + 1, pages);
            }
            @Override public void onChildrenLoaded(String parent, List<MediaBrowser.MediaItem> items, Bundle options) { onChildrenLoaded(parent, items); }
            @Override public void onError(String parent) { if (browser != null) browser.unsubscribe(id, this); if (page == 0) answer(id, null); }
            @Override public void onError(String parent, Bundle options) { onError(parent); }
        };
        if (sofar == null) browser.subscribe(id, got); else browser.subscribe(id, o, got);
    }

    /** What the app finds for some words. The answer comes under the id "find:" + words. */
    void find(String words) { main.post(() -> open(() -> {
        String id = "find:" + words; if (search == null) { answer(id, null); return; }
        Bundle d = new Bundle(); d.putString("data_search_query", words); d.putBundle("data_search_extras", new Bundle());
        d.putParcelable("data_result_receiver", new ResultReceiver((code, data) -> {
            JSONArray a = null;
            if (code == 0 && data != null) try {
                data.setClassLoader(Library.class.getClassLoader()); a = new JSONArray(); Parcelable[] all = data.getParcelableArray("search_results");
                if (all != null) for (Parcelable p : all) { MediaBrowserCompat.MediaItem i = (MediaBrowserCompat.MediaItem) p; add(a, i.description, i.flags); }
            } catch (RuntimeException e) { a = null; Log.w("RedRock", answer + " results", e); }
            answer(id, a);
        }));
        try { send(8, d); } catch (Exception e) { Log.w("RedRock", answer + " search", e); answer(id, null); }
    })); }

    private void add(JSONArray a, MediaDescription d, int flags) {
        try {
            Uri u = d.getIconUri();
            a.put(new JSONObject().put("id", d.getMediaId()).put("title", String.valueOf(d.getTitle())).put("sub", d.getSubtitle() == null ? "" : d.getSubtitle().toString())
                .put("art", u == null ? "" : art.apply(u)).put("song", (flags & MediaBrowser.MediaItem.FLAG_PLAYABLE) != 0));
        } catch (JSONException ignored) { }
    }
    private void answer(String id, JSONArray a) { Music.tell(answer, JSONObject.quote(id) + "," + (a == null ? "null" : a.toString())); }
}
