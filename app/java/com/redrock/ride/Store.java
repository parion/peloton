package com.redrock.ride;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The ride database. One row per ride: a small summary for lists, and the whole ride as one JSON document (Ride.full).
 * The document is also what the companion backs up, so its "v" field is the format version everywhere.
 * To change the table, raise DB_VERSION and add a step to onUpgrade. Never edit an old step.
 */
final class Store extends SQLiteOpenHelper {
    private static final int DB_VERSION = 1;
    /** A ride being recorded, a finished ride, and a deleted one the companion has not been told about yet. */
    static final int LIVE = 0, DONE = 1, DELETED = 2;

    private static Store shared;
    static synchronized Store get(Context c) { if (shared == null) shared = new Store(c.getApplicationContext()); return shared; }

    private final File tcx, old;
    private final SharedPreferences prefs;

    private Store(Context c) {
        super(c, "rides.db", null, DB_VERSION);
        setWriteAheadLoggingEnabled(true);
        prefs = c.getSharedPreferences("p", Context.MODE_PRIVATE);
        tcx = c.getExternalFilesDir("tcx"); old = new File(c.getFilesDir(), "rides");
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE rides(id INTEGER PRIMARY KEY, rider TEXT NOT NULL, state INTEGER NOT NULL, updated INTEGER NOT NULL, summary TEXT NOT NULL, doc TEXT NOT NULL, synced INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE INDEX rides_sync ON rides(state, synced)");
        importFiles(db);
    }
    @Override public void onUpgrade(SQLiteDatabase db, int from, int to) { }

    /** Rides saved by the original Red Rock, one file each. The files are left where they are. */
    private void importFiles(SQLiteDatabase db) {
        File[] f = old.listFiles((d, n) -> n.endsWith(".json")); if (f == null) return;
        for (File x : f) try { put(db, new JSONObject(new String(Files.readAllBytes(x.toPath()), StandardCharsets.UTF_8)), DONE, false); }
        catch (Exception e) { Log.w("RedRock", "could not import " + x.getName(), e); }
    }

    private static void put(SQLiteDatabase db, JSONObject doc, int state, boolean synced) throws JSONException {
        JSONObject s = new JSONObject(doc.toString());
        for (String k : new String[]{"w", "c", "r", "h", "steps"}) s.remove(k);
        JSONObject session = s.optJSONObject("session"); if (session != null) session.remove("cfg");
        ContentValues v = new ContentValues();
        v.put("id", doc.getLong("id")); v.put("rider", doc.optString("user")); v.put("state", state); v.put("updated", System.currentTimeMillis());
        v.put("summary", s.toString()); v.put("doc", doc.toString()); v.put("synced", synced ? 1 : 0);
        db.insertWithOnConflict("rides", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** Saves a ride in progress. Does nothing once the ride has ended, so a late save cannot reopen it. */
    synchronized void save(Ride r) throws JSONException { if (!r.ended) put(getWritableDatabase(), r.full(), LIVE, false); }

    synchronized void finish(Ride r) throws Exception {
        r.ended = true; put(getWritableDatabase(), r.full(), DONE, false);
        if (tcx != null) try { write(new File(tcx, r.startedAt + ".tcx"), tcx(r)); } catch (IOException e) { Log.w("RedRock", "tcx", e); }   // the ride itself is already safe
    }

    /** Drops a ride too short to keep. */
    synchronized void discard(Ride r) { r.ended = true; getWritableDatabase().delete("rides", "id=?", arg(r.startedAt)); }

    /** keepMark leaves a small marker until the companion has deleted its copy too. */
    synchronized void delete(long id, boolean keepMark) {
        if (keepMark) {
            ContentValues v = new ContentValues(); v.put("state", DELETED); v.put("synced", 0); v.put("summary", "{}"); v.put("doc", "{}");
            getWritableDatabase().update("rides", v, "id=?", arg(id));
        } else getWritableDatabase().delete("rides", "id=?", arg(id));
        if (tcx != null) new File(tcx, id + ".tcx").delete();
    }

    /** The ride that was being recorded when the app last stopped, with "updated" added, or null. */
    synchronized JSONObject unfinished() throws JSONException {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT doc, updated FROM rides WHERE state=" + LIVE + " ORDER BY id DESC LIMIT 1", null)) {
            return c.moveToFirst() ? new JSONObject(c.getString(0)).put("updated", c.getLong(1)) : null;
        }
    }

    String read(long id) throws Exception { return calories(new JSONObject(doc(id))).toString(); }

    String doc(long id) throws IOException {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT doc FROM rides WHERE id=? AND state<>" + DELETED, arg(id))) {
            if (!c.moveToFirst()) throw new IOException("no ride " + id);
            return c.getString(0);
        }
    }

    JSONArray list() {
        JSONArray out = new JSONArray();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT summary FROM rides WHERE state=" + DONE + " ORDER BY id DESC", null)) {
            while (c.moveToNext()) try { out.put(calories(new JSONObject(c.getString(0)))); } catch (JSONException e) { Log.w("RedRock", "summary", e); }
        }
        return out;
    }

    /** {id, state} of finished and deleted rides the companion does not have yet. */
    long[][] unsynced() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id, state FROM rides WHERE synced=0 AND state<>" + LIVE + " ORDER BY id", null)) {
            long[][] out = new long[c.getCount()][];
            while (c.moveToNext()) out[c.getPosition()] = new long[]{c.getLong(0), c.getLong(1)};
            return out;
        }
    }
    synchronized void synced(long id, int state) {
        if (state == DELETED) { getWritableDatabase().delete("rides", "id=? AND state=" + DELETED, arg(id)); return; }
        ContentValues v = new ContentValues(); v.put("synced", 1); getWritableDatabase().update("rides", v, "id=? AND state=" + state, arg(id));
    }

    /** Adds rides from a backup. Rides already here, deleted ones included, are left alone. Returns how many were added. */
    synchronized int restore(JSONArray docs) throws JSONException {
        SQLiteDatabase db = getWritableDatabase(); int n = 0;
        db.beginTransaction();
        try {
            for (int i = 0; i < docs.length(); i++) {
                JSONObject d = docs.getJSONObject(i);
                try (Cursor c = db.rawQuery("SELECT 1 FROM rides WHERE id=?", arg(d.getLong("id")))) { if (c.moveToFirst()) continue; }
                put(db, d, DONE, true); n++;
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        return n;
    }

    private static String[] arg(long id) { return new String[]{String.valueOf(id)}; }

    /** Adds calories. The weight is the one saved with the ride (today's weight for rides older than that field);
     *  the equation follows the rider's current setting, so choosing it later corrects every past ride. */
    private JSONObject calories(JSONObject o) throws JSONException {
        String u = o.optString("user", ""); double sec = o.optDouble("t", 0), kg = o.optDouble("kg", 0);
        if (!(kg > 0)) try { kg = Double.parseDouble(prefs.getString("kg_" + u, prefs.getString("kg", "79.4"))); } catch (NumberFormatException e) { kg = 79.4; }
        return o.put("kcal", Calories.total(o.optDouble("kj", 0) * 1000, sec, kg, prefs.getString("sex_" + u, ""))).put("restKcal", Calories.resting(sec, kg));
    }

    private static void write(File f, String s) throws IOException {
        File t = new File(f.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(t)) { o.write(s.getBytes(StandardCharsets.UTF_8)); o.getFD().sync(); }
        if (!t.renameTo(f)) throw new IOException("could not save " + f.getName());
    }

    private String tcx(Ride r) {
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US); iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        String s0 = iso.format(new Date(r.startedAt)); double m = 0;
        StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<TrainingCenterDatabase xmlns=\"http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2\"><Activities><Activity Sport=\"Biking\"><Id>").append(s0)
            .append("</Id><Lap StartTime=\"").append(s0).append("\"><TotalTimeSeconds>").append(r.n).append("</TotalTimeSeconds><DistanceMeters>").append(Math.round(r.metres))
            .append("</DistanceMeters><Calories>").append(Math.round(Calories.total(r.joules, r.n, r.kg, prefs.getString("sex_" + r.user, "")))).append("</Calories><Intensity>Active</Intensity><TriggerMethod>Manual</TriggerMethod><Track>");
        for (int i = 0; i < r.n; i++) {
            m += Ride.speed(r.w[i], r.kg + 9);
            b.append("<Trackpoint><Time>").append(iso.format(new Date(r.startedAt + i * 1000L))).append("</Time><DistanceMeters>").append(Math.round(m)).append("</DistanceMeters>");
            if (r.h[i] > 0) b.append("<HeartRateBpm><Value>").append(r.h[i]).append("</Value></HeartRateBpm>");
            b.append("<Cadence>").append(Math.min(r.c[i], 254))
             .append("</Cadence><Extensions><TPX xmlns=\"http://www.garmin.com/xmlschemas/ActivityExtension/v2\"><Watts>").append(r.w[i]).append("</Watts></TPX></Extensions></Trackpoint>");
        }
        return b.append("</Track></Lap></Activity></Activities></TrainingCenterDatabase>").toString();
    }
}
