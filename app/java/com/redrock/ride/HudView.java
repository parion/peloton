package com.redrock.ride;

import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.Locale;

/** The glass bar that floats over YouTube, Netflix and everything else. Drag to move it. */
final class HudView extends View {
    static final int W = 1500, H = 112;
    private static final int[] ZONE = {0xFFB9AEB4, 0xFF35D6BE, 0xFFA6E05A, 0xFFFFC44D, 0xFFFF7D45, 0xFFFF4483, 0xFFC27BFF};
    private final RideService svc;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF(2, 2, W - 2, H - 2);
    private final Typeface light = Typeface.create("sans-serif-light", Typeface.NORMAL), medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private WindowManager wm; private WindowManager.LayoutParams lp;
    private float dx, dy; private int sx, sy; private boolean moved;

    HudView(RideService s) { super(s); svc = s; setContentDescription("Ride metrics"); }
    void attach(WindowManager w, WindowManager.LayoutParams l) { wm = w; lp = l; }

    static int zone(double w, int ftp) {
        double f = ftp <= 0 ? 0 : w / ftp; double[] top = {.55, .75, .9, 1.05, 1.2, 1.5};
        int z = 0; while (z < 6 && f > top[z]) z++; return z;
    }

    /** 0..4 = Recovery..Max, the same limits as hzone in app.js. */
    static int hrZone(int b, int max) {
        double f = max <= 0 ? 0 : (double) b / max; double[] top = {.6, .7, .8, .9};
        int z = 0; while (z < 4 && f > top[z]) z++; return z;
    }

    @Override protected void onDraw(Canvas c) {
        c.scale(svc.hudScale, svc.hudScale);   // bar is designed at W x H, then scaled to taste
        Ride r = svc.ride; boolean ok = svc.link.live();
        p.setStyle(Paint.Style.FILL); p.setShader(new LinearGradient(0, 0, 0, H, 0xB8372A30, 0xD0140D12, Shader.TileMode.CLAMP)); c.drawRoundRect(box, H / 2f, H / 2f, p);
        p.setShader(new LinearGradient(0, 0, 0, H, 0xCCFFFFFF, 0x22FFFFFF, Shader.TileMode.CLAMP)); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2); c.drawRoundRect(box, H / 2f, H / 2f, p);
        p.setShader(null);
        icon(c, 58, "home"); icon(c, W - 58, r == null || r.paused ? "play" : "pause");
        volBtn(c, 1232, false); volBtn(c, 1324, true); text(c, "volume", 1278, 92, 22, 0xC8FFFFFF, medium, Paint.Align.CENTER);
        int b = svc.hrOn && svc.hr.live() ? svc.hr.bpm : 0;   // heart rate, coloured by zone
        metric(c, 1088, b > 0 ? String.valueOf(b) : svc.hrOn ? "\u2013" : "Off", b > 0 ? "bpm" : "heart rate", b > 0 ? ZONE[1 + hrZone(b, svc.hrMax())] : 0x99FFFFFF);
        if (!ok) { text(c, "Waiting for the bike sensors", 470, 68, 34, 0xFFFFFFFF, light, Paint.Align.CENTER); return; }
        int w = Math.round(svc.link.watts), ftp = r == null ? 0 : r.ftp;
        metric(c, 185, r == null ? "Ready" : time(r.n), r == null ? "press play" : r.paused ? "paused" : r.still ? "pedal to go" : "time", 0xFFFFFFFF);
        metric(c, 360, String.valueOf(w), "watts", ftp > 0 ? ZONE[zone(w, ftp)] : 0xFFFFFFFF);
        metric(c, 508, String.valueOf(svc.link.rpm), "cadence", 0xFFFFFFFF);
        metric(c, 656, String.valueOf(svc.link.resistance), "resistance", 0xFFFFFFFF);
        metric(c, 800, String.valueOf(Math.round(svc.mph(svc.link.watts))), "mph", 0xFFFFFFFF);
        JSONObject s = null; try { if (r != null) s = r.step(); } catch (JSONException ignored) { }
        String[] x = svc.hudText;   // what the running session wants to show
        if (r != null && x != null) metric(c, 944, x[0], x[1], 0xFFFFC44D);
        else if (s != null) metric(c, 944, s.optInt("target") + " W", time(s.optInt("left")) + " left", ZONE[zone(s.optInt("target"), ftp)]);
        else metric(c, 944, String.format(Locale.US, "%.0f", r == null ? 0 : r.joules / 1000), "kJ", 0xFFFFFFFF);
    }

    private void metric(Canvas c, float x, String v, String label, int color) {
        text(c, v, x, 62, 46, color, light, Paint.Align.CENTER); text(c, label, x, 92, 22, 0xC8FFFFFF, medium, Paint.Align.CENTER);
    }
    private void text(Canvas c, String s, float x, float y, float size, int color, Typeface t, Paint.Align a) {
        p.setStyle(Paint.Style.FILL); p.setTypeface(t); p.setTextSize(size); p.setColor(color); p.setTextAlign(a); c.drawText(s, x, y, p);
    }
    private void icon(Canvas c, float x, String k) {
        float y = H / 2f; p.setStyle(Paint.Style.FILL); p.setColor(0x30FFFFFF); c.drawCircle(x, y, 38, p); p.setColor(0xFFFFFFFF); Path a = new Path();
        if (k.equals("play")) { a.moveTo(x - 9, y - 15); a.lineTo(x + 16, y); a.lineTo(x - 9, y + 15); a.close(); c.drawPath(a, p); }
        else if (k.equals("pause")) { c.drawRoundRect(x - 13, y - 15, x - 4, y + 15, 3, 3, p); c.drawRoundRect(x + 4, y - 15, x + 13, y + 15, 3, 3, p); }
        else { a.moveTo(x - 17, y); a.lineTo(x, y - 16); a.lineTo(x + 17, y); a.lineTo(x + 12, y); a.lineTo(x + 12, y + 15); a.lineTo(x - 12, y + 15); a.lineTo(x - 12, y); a.close(); c.drawPath(a, p); }
    }
    private void volBtn(Canvas c, float x, boolean plus) {
        float y = 50; p.setStyle(Paint.Style.FILL); p.setColor(0x30FFFFFF); c.drawCircle(x, y, 28, p);
        p.setColor(0xFFFFFFFF); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(5); p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x - 12, y, x + 12, y, p); if (plus) c.drawLine(x, y - 12, x, y + 12, p);
        p.setStyle(Paint.Style.FILL); p.setStrokeCap(Paint.Cap.BUTT);
    }
    static String time(int s) { return s >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format(Locale.US, "%d:%02d", s / 60, s % 60); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN: dx = e.getRawX(); dy = e.getRawY(); sx = lp.x; sy = lp.y; moved = false; return true;
            case MotionEvent.ACTION_MOVE:
                float mx = e.getRawX() - dx, my = e.getRawY() - dy;
                if (moved || Math.hypot(mx, my) > 24) { moved = true; lp.x = sx + (int) mx; lp.y = Math.max(0, sy + (int) my); wm.updateViewLayout(this, lp); }
                return true;
            case MotionEvent.ACTION_UP: if (!moved) { performClick(); float ux = e.getX() / svc.hudScale;
                if (ux < 110) home();
                else if (ux >= 1186 && ux < 1278) svc.volume(-1);
                else if (ux >= 1278 && ux < 1370) svc.volume(1);
                else if (ux > W - 110) svc.toggle(); } return true;
            default: return true;
        }
    }
    @Override public boolean performClick() { return super.performClick(); }
    private void home() { svc.startActivity(new Intent(svc, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)); }
}
