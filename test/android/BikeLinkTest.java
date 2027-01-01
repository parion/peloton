package com.redrock.ride;

import static org.junit.Assert.*;
import android.content.Intent;
import android.os.SystemClock;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.nio.file.Files;
import java.util.Arrays;

/** From the USB cable to the saved ride: the real BikeUsb in the real service, with a recording in place of the bike. */
@RunWith(RobolectricTestRunner.class) @Config(sdk = 29, shadows = {PretendUsb.Manager.class, PretendUsb.Connection.class, App.NoTrainer.class})
public class BikeLinkTest {
    private final App app = new App();
    private final PretendUsb usb = new PretendUsb();
    private long started;

    private void start() throws Exception { started = SystemClock.uptimeMillis(); app.start(); usb.ready(); }
    @After public void stop() throws Exception { app.stop(); usb.finish(); }
    private void ask(int level) { app.command(new Intent().putExtra("set_res", level)); }
    /** Until readings come in, then some more. */
    private void ride(int polls) throws Exception {
        for (int i = 0; i < 20 && !app.service.link.live(); i++) usb.step();
        assertTrue(app.service.link.error, app.service.link.live()); usb.steps(polls);
    }
    private int last() { return usb.motor.isEmpty() ? -1 : usb.motor.get(usb.motor.size() - 1).level; }
    private void gentle(int from) {
        int was = from; long at = 0;
        for (PretendUsb.Step s : usb.motor) {
            assertTrue("from " + was + " to " + s.level, s.level - was <= 3 && was - s.level <= 10 && s.level <= 90);
            assertTrue("two steps within " + (s.at - at) + " ms", at == 0 || s.at - at >= 500); was = s.level; at = s.at;
        }
    }

    /** What the service records is worked out a second time here, straight from the recording. */
    @Test public void aRecordedRideIsSavedSecondBySecond() throws Exception {
        start(); app.service.begin(App.RIDER); ride(0);
        long tick = started + 1000 - usb.began; while (tick <= 0) tick += 1000;
        while (!usb.tape.over()) usb.step();
        Ride got = app.service.ride, want = new Ride(new JSONObject(App.RIDER));
        Replay tape = Replay.connections(Files.readAllLines(PretendUsb.TAPE)).get(0); BikeWire w = new BikeWire(tape, 64); w.open();
        while (!tape.over()) {
            BikeWire.Reading x = w.poll(); want.reading(x.watts, x.rpm, x.resistance);
            for (; tick <= tape.now() + 90; tick += 1000) want.second();      // BikeUsb rests 90 ms after every reading
        }
        assertTrue("only " + want.n + " seconds", want.n > 200); assertEquals(want.n, got.n);
        assertArrayEquals(Arrays.copyOf(want.w, want.n), Arrays.copyOf(got.w, want.n));
        assertArrayEquals(Arrays.copyOf(want.c, want.n), Arrays.copyOf(got.c, want.n));
        assertArrayEquals(Arrays.copyOf(want.r, want.n), Arrays.copyOf(got.r, want.n));
        assertEquals("the link dropped", 1, usb.opened); assertEquals("nobody asked for resistance", 0, usb.motor.size());
        app.saved(); long id = app.service.end();
        assertEquals(want.n, new JSONObject(app.service.store.doc(id)).getJSONArray("w").length());
    }

    @Test public void resistanceReachesTheMotorInSmallStepsAndNeverAbove90() throws Exception {
        start(); ride(5); int from = app.service.link.resistance; ask(100);
        for (int i = 0; i < 250 && last() != 90; i++) usb.step();
        assertEquals(90, last()); ask(20);                               // at once: the recording does not follow the motor, and after 2 seconds the limiter goes by what the bike says
        usb.steps(100); assertEquals(20, last()); gentle(from);
    }

    @Test public void afterACablePullTheRideGoesOnAndTheMotorStaysStill() throws Exception {
        start(); app.service.begin(App.RIDER);
        ride(500); ask(80); usb.steps(10); int sent = usb.motor.size(), n = app.service.ride.n; assertTrue(sent > 0); assertTrue(n > 5);
        usb.plugged = false; usb.steps(4);
        assertFalse(app.service.link.live()); assertEquals("Bike controller not found", app.service.link.error);
        int out = app.service.ride.n; assertTrue(out - n <= 1); usb.steps(10); assertEquals("seconds made up without a bike", out, app.service.ride.n);
        ask(70);                                                         // someone taps while there is no bike
        usb.plugged = true; ride(500);
        assertEquals(2, usb.opened); assertEquals("", app.service.link.error); assertFalse(app.service.ride.paused); assertTrue(app.service.ride.n > out + 5);
        assertEquals("an old request moved the motor", sent, usb.motor.size()); assertEquals(-1, app.service.link.wanted());
        ask(40); usb.steps(10); assertTrue("new requests work again", usb.motor.size() > sent);
    }

    @Test public void aControllerThatFallsSilentIsOpenedAgain() throws Exception {
        start(); ride(20); usb.silent = true; usb.steps(3);
        assertFalse(app.service.link.live()); assertEquals("Bike link dropped, reconnecting", app.service.link.error);
        usb.silent = false; ride(20); assertEquals("", app.service.link.error); assertTrue(usb.opened > 1);
    }

    @Test public void withoutPermissionItAsksNowAndThenAndConnectsOnceAllowed() throws Exception {
        usb.allowed = false; start(); usb.steps(20);                     // 12 seconds
        assertEquals("Allow USB access to the bike", app.service.link.error); assertEquals(0, usb.opened);
        assertTrue("asked " + usb.asked + " times", usb.asked >= 2 && usb.asked <= 4);
        usb.allowed = true; ride(5); assertEquals(1, usb.opened);
    }
}
