package com.redrock.ride;

import static org.junit.Assert.*;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.io.File;
import java.nio.file.Files;
import java.util.*;

/** The ride database, on real SQLite. */
@RunWith(RobolectricTestRunner.class) @Config(sdk = 29)
public class StoreTest {
    /** The table as version 1 made it. Never change this: bikes have it. */
    private static final String[] V1 = {
        "CREATE TABLE rides(id INTEGER PRIMARY KEY, rider TEXT NOT NULL, state INTEGER NOT NULL, updated INTEGER NOT NULL, summary TEXT NOT NULL, doc TEXT NOT NULL, synced INTEGER NOT NULL DEFAULT 0)",
        "CREATE INDEX rides_sync ON rides(state, synced)"};

    @After public void close() throws Exception { App.forget(); }
    private static Store store() { return Store.get(App.context()); }
    private static Ride saved(long id, int seconds) throws Exception { Ride r = new Ride(App.ride(id, seconds)); store().finish(r); return r; }

    private static List<String> schema(SQLiteDatabase db) {
        List<String> out = new ArrayList<>();
        try (Cursor t = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name<>'android_metadata' ORDER BY name", null)) {
            while (t.moveToNext()) try (Cursor c = db.rawQuery("PRAGMA table_info(" + t.getString(0) + ")", null)) { while (c.moveToNext()) out.add(t.getString(0) + "." + c.getString(1) + " " + c.getString(2) + " " + c.getString(3) + " " + c.getString(4)); }
        }
        try (Cursor c = db.rawQuery("SELECT sql FROM sqlite_master WHERE type='index' AND sql IS NOT NULL ORDER BY name", null)) { while (c.moveToNext()) out.add(c.getString(0)); }
        Collections.sort(out); return out;
    }

    @Test public void aBikeWithTheFirstDatabaseKeepsItsRidesAndGetsTheSameTables() throws Exception {
        List<String> fresh = schema(store().getWritableDatabase()); int version = store().getWritableDatabase().getVersion();
        App.forget(); assertTrue(App.context().deleteDatabase("rides.db"));

        File f = App.context().getDatabasePath("rides.db"); f.getParentFile().mkdirs();
        try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(f, null)) {
            for (String s : V1) db.execSQL(s);
            JSONObject doc = App.ride(1000, 90), sum = new JSONObject(doc.toString()); for (String k : new String[]{"w", "c", "r", "h", "steps"}) sum.remove(k);
            db.execSQL("INSERT INTO rides VALUES(1000,'r1',1,5,?,?,1)", new Object[]{sum.toString(), doc.toString()});
            db.setVersion(1);
        }
        assertEquals("upgraded tables must match new ones: add a step to onUpgrade", fresh, schema(store().getWritableDatabase()));
        assertEquals(version, store().getWritableDatabase().getVersion());
        assertEquals(1, store().list().length()); assertEquals(90, new JSONObject(store().read(1000)).getJSONArray("w").length());
    }

    @Test public void aRideIsStillThereAfterARestart() throws Exception {
        saved(1000, 90); App.forget();
        JSONObject o = store().list().getJSONObject(0);
        assertEquals(1000, o.getLong("id")); assertEquals(90, o.getInt("t")); assertEquals(150, o.getDouble("avgW"), .01); assertTrue(o.getDouble("kcal") > 0); assertFalse(o.has("w"));
        File tcx = new File(App.context().getExternalFilesDir("tcx"), "1000.tcx");
        assertEquals(90, new String(Files.readAllBytes(tcx.toPath())).split("<Trackpoint>").length - 1);
    }

    @Test public void aLateSaveCannotReopenAFinishedRide() throws Exception {
        Ride r = saved(1000, 90); store().save(r);
        assertNull(store().unfinished()); assertEquals(1, store().list().length());
    }

    @Test public void aDeletedRideStaysDeletedWhenABackupIsRestored() throws Exception {
        saved(1000, 90); saved(2000, 90); store().synced(1000, Store.DONE); store().delete(1000, true);
        assertEquals(1, store().restore(new JSONArray().put(App.ride(1000, 90)).put(App.ride(2000, 90)).put(App.ride(3000, 90))));
        assertEquals(2, store().list().length()); assertEquals(3000, store().list().getJSONObject(0).getLong("id"));
        assertArrayEquals(new long[][]{{1000, Store.DELETED}, {2000, Store.DONE}}, store().unsynced());
        store().synced(1000, Store.DELETED); assertEquals(1, store().unsynced().length);
    }

    @Test public void aBrokenBackupAddsNothing() throws Exception {
        try { store().restore(new JSONArray().put(App.ride(1000, 90)).put(new JSONObject())); fail("a ride without an id was taken"); } catch (org.json.JSONException expected) { }
        assertEquals(0, store().list().length());
    }

    @Test public void ridesFromRedRockAreTakenOverOnceAndABrokenFileDoesNotStopThat() throws Exception {
        File old = new File(App.context().getFilesDir(), "rides"); assertTrue(old.mkdirs());
        Files.write(new File(old, "1000.json").toPath(), App.ride(1000, 90).toString().getBytes()); Files.write(new File(old, "2000.json").toPath(), "{\"id\":".getBytes());
        assertEquals(1, store().list().length());
        store().delete(1000, false); App.forget(); assertEquals(0, store().list().length());
    }
}
