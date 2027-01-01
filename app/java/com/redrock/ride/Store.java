package com.redrock.ride;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;

/** Rides live on the tablet: one JSON file each, plus a TCX copy that Strava and Garmin can import. */
final class Store {
    private static final Map<String, String> SUMMARIES = new ConcurrentHashMap<>();   // file name + modified time -> summary, so totals do not re-read every sample
    private final File dir, tcx;
    private final SharedPreferences prefs;
    Store(Context c) { prefs = c.getSharedPreferences("p", Context.MODE_PRIVATE); dir = new File(c.getFilesDir(), "rides"); dir.mkdirs(); tcx = c.getExternalFilesDir("tcx"); }

    private File file(long id) { return new File(dir, id + ".json"); }

    void save(Ride r) throws Exception { write(file(r.startedAt), r.full().toString()); }

    void finish(Ride r) throws Exception { save(r); if (tcx != null) write(new File(tcx, r.startedAt + ".tcx"), tcx(r)); }

    void delete(long id) { file(id).delete(); if (tcx != null) new File(tcx, id + ".tcx").delete(); }

    String read(long id) throws Exception { return calories(new JSONObject(text(file(id)))).toString(); }

    private static String text(File f) throws IOException { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }

    /** Adds calories. The weight is the one saved with the ride (today's weight for rides older than that field);
     *  the equation follows the rider's current setting, so choosing it later corrects every past ride. */
    private JSONObject calories(JSONObject o) throws JSONException {
        String u = o.optString("user", ""); double sec = o.optDouble("t", 0), kg = o.optDouble("kg", 0);
        if (!(kg > 0)) try { kg = Double.parseDouble(prefs.getString("kg_" + u, prefs.getString("kg", "79.4"))); } catch (NumberFormatException e) { kg = 79.4; }
        return o.put("kcal", Calories.total(o.optDouble("kj", 0) * 1000, sec, kg, prefs.getString("sex_" + u, ""))).put("restKcal", Calories.resting(sec, kg));
    }

    JSONArray list() {
        File[] f = dir.listFiles((d, n) -> n.endsWith(".json"));
        JSONArray out = new JSONArray(); if (f == null) return out;
        Arrays.sort(f, (a, b) -> b.getName().compareTo(a.getName()));
        for (File x : f) try {
            String key = x.getName() + "@" + x.lastModified() + ":" + x.length(), s = SUMMARIES.get(key);
            if (s == null) {
                JSONObject o = new JSONObject(text(x));
                for (String k : new String[]{"w", "c", "r", "h", "steps"}) o.remove(k);
                SUMMARIES.put(key, s = o.toString());
            }
            out.put(calories(new JSONObject(s)));
        } catch (Exception ignored) { }
        return out;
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
