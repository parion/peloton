package com.redrock.ride;

import android.content.Context;
import android.content.Intent;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.schabi.newpipe.extractor.StreamingService.LinkType;

/**
 * YouTube videos. NewPipe finds and plays them; the screens here are ours. Its library has the history, the playlists and the search.
 * Playing from that library would be sound only, so a video is opened in NewPipe's own player instead, by address.
 * What is playing and the buttons come from Music, which follows any player. Everything runs on the main thread, except the bridge calls.
 */
final class Video {
    static final String PKG = "org.schabi.newpipe";
    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Library library;
    private final Music music;
    private JSONArray list = new JSONArray(); private int at = -1;   // what was asked for, and where we are in it
    private boolean on;                                             // the one at `at` has started and not ended

    Video(Context c, Music music) {
        ctx = c; this.music = music; library = new Library(c, PKG, PKG + ".player.PlayerService", "videoItems", u -> "https".equals(u.getScheme()) ? u.toString() : "");
        music.video = this::changed;
    }
    void stop() { library.drop(); main.removeCallbacksAndMessages(null); }
    void browse(String id) { library.browse(id, 0); }
    void find(String words) { library.find(words); }

    /** Plays videos one after another: [{url, title}], starting with number i. */
    void play(String json, int i) { main.post(() -> {
        try {
            JSONArray l = new JSONArray(json); String url = l.getJSONObject(i).getString("url");
            boolean same = open() && url.equals(list.getJSONObject(at).getString("url"));
            list = l; at = i; if (same) { music.act("play", ""); back(); } else start();
        } catch (JSONException e) { Log.w("RedRock", "video", e); }
    }); }
    /** NewPipe only starts a video by itself when no other player of its own is open, so that one is closed first. */
    private void start() {
        on = false; ctx.sendBroadcast(new Intent(PKG + ".player.MainPlayer.CLOSE").setPackage(PKG));
        main.postDelayed(() -> { JSONObject v = list.optJSONObject(at); if (v != null) page("STREAM", v.optString("url"), v.optString("title"), false); }, 200);
    }
    /** Opens a video, channel or playlist inside NewPipe. resume: this video is in its player already, so show that and do not start over. */
    void page(String kind, String url, String title, boolean resume) {
        try {
            ctx.startActivity(new Intent().setClassName(PKG, PKG + ".MainActivity").putExtra("key_link_type", LinkType.valueOf(kind)).putExtra("key_service_id", 0).putExtra("key_url", url).putExtra("key_title", title).putExtra("switching_players", resume)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) { Log.w("RedRock", "video page", e); }
    }
    /** The video asked for last is the one in the player, and it has not ended. */
    private boolean open() { JSONObject v = list.optJSONObject(at); return on && v != null && v.optString("title").equals(music.videoTitle()); }
    /** Back to the picture of what is playing. When the video was picked inside NewPipe we do not know its address, so then NewPipe opens as it was left. */
    void back() { main.post(() -> {
        JSONObject v = list.optJSONObject(at); if (open()) { page("STREAM", v.optString("url"), v.optString("title"), true); return; }
        Intent i = ctx.getPackageManager().getLaunchIntentForPackage(PKG); if (i != null) ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }); }

    /** At the end of one the next one starts, unless the rider has left the video for our screens. */
    private void changed(PlaybackState s) {
        int x = s == null ? PlaybackState.STATE_NONE : s.getState();
        if (x == PlaybackState.STATE_PLAYING) on = true;
        else if (x == PlaybackState.STATE_STOPPED && on) { on = false; if (at + 1 < list.length() && !MainActivity.front) { at++; start(); } }
        else if (x == PlaybackState.STATE_NONE) on = false;
    }
}
