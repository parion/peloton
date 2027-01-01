package com.redrock.ride;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.WindowManager;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSettings;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowWindowManagerImpl;
import java.util.List;
import java.util.stream.Collectors;

/** The service that owns the ride: recording, crashes and the floating bar. */
@RunWith(RobolectricTestRunner.class) @Config(sdk = 29, shadows = {App.NoBike.class, App.NoTrainer.class})
public class RideServiceTest {
    private final App app = new App();
    @Before public void start() { app.start(); }
    @After public void stop() throws Exception { app.stop(); }

    private void crashAfter(int seconds) throws Exception {
        app.service.begin(App.RIDER); app.pedal(seconds); app.crash();
    }

    @Test public void aCrashCostsAtMostTenSecondsAndTheRideComesBackPaused() throws Exception {
        app.service.begin(new JSONObject(App.RIDER).put("session", new JSONObject("{\"id\":\"pack\",\"v\":1,\"cfg\":{\"seed\":7}}")).toString());
        long id = app.service.ride.startedAt; app.pedal(95); assertEquals(95, app.service.ride.n); app.crash();
        app.start(); Ride r = app.service.ride;
        assertNotNull("the ride is gone", r); assertEquals(id, r.startedAt); assertEquals(90, r.n); assertTrue(r.paused);
        assertEquals(7, r.session.getJSONObject("cfg").getInt("seed")); assertEquals(150, r.w[89]);
        app.pedal(5); assertEquals("nothing counts while paused", 90, r.n);
        app.service.toggle(); app.pedal(10); assertEquals(100, r.n);
        assertEquals(id, app.service.end()); assertEquals(1, app.service.store.list().length()); assertEquals(100, app.service.store.list().getJSONObject(0).getInt("t"));
    }
    @Test public void aRideFromFourteenMinutesAgoIsStillPickedUp() throws Exception { crashAfter(95); App.age(14); app.start(); assertNotNull(app.service.ride); }
    @Test public void aRideFromLongAgoIsSavedInsteadOfPickedUp() throws Exception {
        crashAfter(95); App.age(16); app.start();
        assertNull(app.service.ride); assertEquals(1, app.service.store.list().length()); assertNull(app.service.store.unfinished());
    }
    @Test public void aShortRideFromLongAgoIsDropped() throws Exception {
        crashAfter(25); App.age(16); app.start();
        assertNull(app.service.ride); assertEquals(0, app.service.store.list().length()); assertNull(app.service.store.unfinished());
    }
    @Test public void anEndedRideDoesNotComeBack() throws Exception {
        app.service.begin(App.RIDER); app.pedal(70); assertTrue(app.service.end() > 0); app.crash(); app.start();
        assertNull(app.service.ride); assertEquals(1, app.service.store.list().length());
    }
    @Test public void aRideUnderAMinuteIsNotKept() throws Exception {
        app.service.begin(App.RIDER); app.pedal(59); assertEquals(0, app.service.end()); assertEquals(0, app.service.store.list().length());
    }
    @Test public void noSecondIsMadeUpWhileTheBikeIsSilentOrStill() throws Exception {
        app.service.begin(App.RIDER); app.pedal(10); App.wait(20); assertEquals(10, app.service.ride.n); assertTrue(app.service.ride.still);
        for (int i = 0; i < 20; i++) { app.service.ride.reading(0, 0, 40); App.wait(1); }
        assertEquals("two seconds of rolling out count", 12, app.service.ride.n);
    }

    private static List<View> bars() {
        ShadowWindowManagerImpl w = Shadow.extract(App.context().getSystemService(Context.WINDOW_SERVICE));
        return w.getViews().stream().filter(v -> v instanceof HudView).collect(Collectors.toList());
    }
    private static Intent bar(int on) { return new Intent().putExtra("hud", on); }

    @Test public void theFloatingBarComesOnceAndGoes() {
        ShadowSettings.setCanDrawOverlays(true);
        app.command(bar(1)); app.command(bar(1)); assertEquals(1, bars().size());
        app.command(bar(0)); assertEquals(0, bars().size());
    }
    @Test public void withoutPermissionThereIsNoBarAndNoCrash() { ShadowSettings.setCanDrawOverlays(false); app.command(bar(1)); assertEquals(0, bars().size()); }
    @Test public void theBarsSizeHasLimitsAndIsKept() throws Exception {
        ShadowSettings.setCanDrawOverlays(true); app.command(bar(1)); app.command(new Intent().putExtra("hud_scale", 9f));
        assertEquals(1, bars().size()); assertEquals(Math.round(HudView.W * 1.2f), ((WindowManager.LayoutParams) bars().get(0).getLayoutParams()).width);
        app.crash(); app.start(); assertEquals(1.2f, app.service.hudScale, .001);
    }
}
