package com.redrock.ride;

import android.content.Context;
import android.content.Intent;
import org.json.JSONObject;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.shadows.ShadowLooper;
import java.lang.reflect.Field;

/**
 * The app on a pretend tablet whose clock only moves when a test says so. Robolectric moves the clock on whenever a thread
 * sleeps, so the threads that read the bike and feed the trainer would race through hours: they are not started (NoBike, NoTrainer),
 * and tests give the readings themselves. BikeLinkTest does run the bike's thread, in step with PretendUsb.
 */
final class App {
    static final String RIDER = "{\"name\":\"Free ride\",\"user\":\"r1\",\"kg\":80,\"ftp\":200}";
    private ServiceController<RideService> running;
    RideService service;

    static Context context() { return RuntimeEnvironment.getApplication(); }

    void start() {
        running = Robolectric.buildService(RideService.class).create(); service = running.get();
    }
    void command(Intent i) { service.onStartCommand(i, 0, 1); idle(); }

    /** Pedals for some seconds, at 150 watts. */
    void pedal(int seconds) throws Exception {
        for (int i = 0; i < seconds; i++) { service.ride.reading(150, 85, 40); wait(1); saved(); }   // the thread that saves keeps up, like on the bike
    }
    /** Waits until everything handed to the thread that saves is on disk. */
    void saved() throws Exception { disk().submit(() -> { }).get(); }
    static void wait(int seconds) { ShadowLooper.idleMainLooper(seconds, java.util.concurrent.TimeUnit.SECONDS); }
    static void idle() { ShadowLooper.idleMainLooper(); }

    /** Makes it look as if the unfinished ride was last saved some minutes earlier. */
    static void age(int minutes) { Store.get(context()).getWritableDatabase().execSQL("UPDATE rides SET updated=updated-" + minutes * 60000L); }

    /** The app is killed without a chance to save: nothing of it is left but its files. */
    void crash() throws Exception {
        service.ride = null;            // so that taking the pretend service apart saves nothing
        stop();
    }
    void stop() throws Exception { if (running != null) running.destroy(); running = null; service = null; forget(); }

    /** The next Store.get opens the database file again. */
    static void forget() throws Exception {
        Field f = Store.class.getDeclaredField("shared"); f.setAccessible(true);
        Store s = (Store) f.get(null); if (s != null) s.close(); f.set(null, null);
    }

    private java.util.concurrent.ExecutorService disk() throws Exception { Field f = RideService.class.getDeclaredField("disk"); f.setAccessible(true); return (java.util.concurrent.ExecutorService) f.get(service); }

    /** A ride document with some seconds in it. */
    static JSONObject ride(long id, int seconds) throws Exception {
        org.json.JSONArray w = new org.json.JSONArray(), c = new org.json.JSONArray(), r = new org.json.JSONArray(), h = new org.json.JSONArray();
        for (int i = 0; i < seconds; i++) { w.put(150); c.put(85); r.put(40); h.put(120); }
        return new Ride(new JSONObject(RIDER).put("id", id).put("w", w).put("c", c).put("r", r).put("h", h)).full();
    }

    @Implements(BikeUsb.class) public static class NoBike { @Implementation protected void start() { } @Implementation protected void stop() { } }
    @Implements(Trainer.class) public static class NoTrainer { @Implementation protected void start() { } }
}
