package com.redrock.ride;

import android.content.Context;
import android.content.SharedPreferences;
import android.health.connect.HealthConnectException;
import android.health.connect.HealthConnectManager;
import android.health.connect.InsertRecordsResponse;
import android.health.connect.ReadRecordsRequestUsingFilters;
import android.health.connect.ReadRecordsResponse;
import android.health.connect.TimeInstantRangeFilter;
import android.health.connect.datatypes.ActiveCaloriesBurnedRecord;
import android.health.connect.datatypes.CyclingPedalingCadenceRecord;
import android.health.connect.datatypes.CyclingPedalingCadenceRecord.CyclingPedalingCadenceRecordSample;
import android.health.connect.datatypes.Device;
import android.health.connect.datatypes.DistanceRecord;
import android.health.connect.datatypes.ExerciseSessionRecord;
import android.health.connect.datatypes.ExerciseSessionType;
import android.health.connect.datatypes.HeartRateRecord;
import android.health.connect.datatypes.HeartRateRecord.HeartRateSample;
import android.health.connect.datatypes.Metadata;
import android.health.connect.datatypes.PowerRecord;
import android.health.connect.datatypes.PowerRecord.PowerRecordSample;
import android.health.connect.datatypes.Record;
import android.health.connect.datatypes.TotalCaloriesBurnedRecord;
import android.health.connect.datatypes.WeightRecord;
import android.health.connect.datatypes.units.Energy;
import android.health.connect.datatypes.units.Length;
import android.health.connect.datatypes.units.Power;
import android.os.OutcomeReceiver;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * The newest weight goes from Health Connect to the companion, where the bike picks it up. Finished rides go the other way.
 * Which rides are already in Health Connect is kept in the preferences named "rides": ride id -> {u: version, t: seconds, by: rider}.
 */
final class PhoneSync {
    private static final List<Class<? extends Record>> WRITTEN = List.of(ExerciseSessionRecord.class, PowerRecord.class, HeartRateRecord.class,
        CyclingPedalingCadenceRecord.class, DistanceRecord.class, ActiveCaloriesBurnedRecord.class, TotalCaloriesBurnedRecord.class);
    private static final int CHUNK = 300;   // seconds of samples per record, to stay well below Health Connect's size limits

    static SharedPreferences cfg(Context c) { return c.getSharedPreferences("cfg", Context.MODE_PRIVATE); }

    private final SharedPreferences cfg, rides;
    private final HealthConnectManager health;
    private final Companion companion;

    private PhoneSync(Context c) {
        cfg = cfg(c); rides = c.getSharedPreferences("rides", Context.MODE_PRIVATE);
        health = c.getSystemService(HealthConnectManager.class); companion = new Companion(cfg, "switchback-phone");
    }

    /** One sync, for the button and the background job alike. The outcome is left in "status" for the screen. */
    static synchronized void run(Context c) {
        SharedPreferences cfg = cfg(c); String s;
        if (cfg.getString("backup_url", "").isEmpty()) return;
        try { s = new PhoneSync(c).sync(); } catch (Exception e) { Log.w("RedRock", "sync", e); s = "Not synced: " + reason(e); }
        cfg.edit().putString("status", s).putLong("status_at", System.currentTimeMillis()).apply();
    }

    private static String reason(Exception e) { return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); }

    private String sync() throws Exception {
        companion.reach();
        JSONArray all = new JSONArray(companion.call("GET", "/v1/phone/riders", "")); JSONObject me = null;
        cfg.edit().putString("riders", all.toString()).apply();
        for (int i = 0; i < all.length(); i++) if (all.getJSONObject(i).getString("id").equals(cfg.getString("rider", ""))) me = all.getJSONObject(i);
        if (me == null) return "Choose who you are.";
        String weight;
        try { weight = weight(me.getString("id")); } catch (Exception e) { Log.w("RedRock", "weight", e); weight = "Weight not read: " + reason(e); }   // rides can still go
        return weight + "\n" + rides(me);
    }

    private String weight(String rider) throws Exception {
        Instant now = Instant.now();
        ReadRecordsRequestUsingFilters<WeightRecord> q = new ReadRecordsRequestUsingFilters.Builder<>(WeightRecord.class)
            .setTimeRangeFilter(new TimeInstantRangeFilter.Builder().setStartTime(now.minus(Duration.ofDays(30))).setEndTime(now).build()).setAscending(false).setPageSize(1).build();
        List<WeightRecord> r = this.<ReadRecordsResponse<WeightRecord>>wait(o -> health.readRecords(q, Runnable::run, o)).getRecords();
        if (r.isEmpty()) return "No weight in Health Connect from the last 30 days.";
        double kg = r.get(0).getWeight().getInGrams() / 1000;
        companion.call("PUT", "/v1/phone/weight/" + rider, new JSONObject().put("kg", kg).put("at", r.get(0).getTime().toEpochMilli()).toString());
        return String.format(java.util.Locale.US, "Weight sent: %.1f lb (%.1f kg).", kg * 2.2046, kg);
    }

    private String rides(JSONObject me) throws Exception {
        String rider = me.getString("id"); JSONObject o = new JSONObject(companion.call("GET", "/v1/phone/rides/" + rider, "")); int added = 0;
        JSONArray gone = o.getJSONArray("deleted");
        for (int i = 0; i < gone.length(); i++) remove(gone.getString(i));
        for (String id : rides.getAll().keySet()) if (!new JSONObject(rides.getString(id, "{}")).optString("by").equals(rider)) remove(id);   // someone else was chosen before
        JSONArray a = o.getJSONArray("rides");
        for (int i = 0; i < a.length(); i++) {
            String id = a.getJSONArray(i).getString(0), version = a.getJSONArray(i).getString(1) + me.getString("sex");   // the calories depend on the formula chosen on the bike
            if (new JSONObject(rides.getString(id, "{}")).optString("u").equals(version)) continue;
            JSONObject doc = new JSONObject(companion.call("GET", "/v1/phone/ride/" + id, "")); int t = doc.optBoolean("sim") ? 0 : doc.getJSONArray("w").length();   // 0: nothing to add
            if (t > 0) { remove(id); List<Record> r = records(doc, me); this.<InsertRecordsResponse>wait(x -> health.insertRecords(r, Runnable::run, x)); added++; }
            rides.edit().putString(id, new JSONObject().put("u", version).put("t", t).put("by", rider).toString()).commit();
        }
        int n = 0; for (String id : rides.getAll().keySet()) if (new JSONObject(rides.getString(id, "{}")).optInt("t") > 0) n++;
        return n == 0 ? "No rides from the bike yet." : n + (n == 1 ? " ride" : " rides") + " in Health Connect" + (added > 0 ? ", " + added + " of them new or updated." : ".");
    }

    /** Takes a ride out of Health Connect again. An app can only delete what it wrote itself, so other apps' data in that time is safe. */
    private void remove(String id) throws Exception {
        if (!rides.contains(id)) return;
        Instant from = Instant.ofEpochMilli(Long.parseLong(id)), to = from.plusSeconds(Math.max(1, new JSONObject(rides.getString(id, "{}")).optInt("t")));
        TimeInstantRangeFilter when = new TimeInstantRangeFilter.Builder().setStartTime(from).setEndTime(to).build();
        for (Class<? extends Record> k : WRITTEN) this.<Void>wait(x -> health.deleteRecords(k, when, Runnable::run, x));
        rides.edit().remove(id).commit();
    }

    /** A ride as Health Connect records. Like the recording itself it has no pauses, so the end is the start plus the time pedalled. */
    private static List<Record> records(JSONObject d, JSONObject me) throws Exception {
        long id = d.getLong("id"), version = System.currentTimeMillis();
        JSONArray w = d.getJSONArray("w"), c = d.getJSONArray("c"), h = d.getJSONArray("h"); int n = w.length();
        Instant t0 = Instant.ofEpochMilli(id), t1 = t0.plusSeconds(n); ZoneOffset z = ZoneId.systemDefault().getRules().getOffset(t0);
        double kg = d.optDouble("kg", 0), sum = 0; if (!(kg > 0)) kg = me.getDouble("kg");
        for (int i = 0; i < n; i++) sum += w.getInt(i);
        double total = Calories.total(d.optDouble("kj", sum / 1000) * 1000, n, kg, me.getString("sex")), active = total - Calories.resting(n, kg);
        List<Record> out = new ArrayList<>();
        out.add(new ExerciseSessionRecord.Builder(meta(id, "session", version), t0, t1, ExerciseSessionType.EXERCISE_SESSION_TYPE_BIKING_STATIONARY).setTitle(d.optString("name", "Ride")).setStartZoneOffset(z).setEndZoneOffset(z).build());
        out.add(new DistanceRecord.Builder(meta(id, "distance", version), t0, t1, Length.fromMeters(Math.max(0, d.optDouble("m", 0)))).setStartZoneOffset(z).setEndZoneOffset(z).build());
        out.add(new TotalCaloriesBurnedRecord.Builder(meta(id, "total", version), t0, t1, Energy.fromCalories(total * 1000)).setStartZoneOffset(z).setEndZoneOffset(z).build());   // small calories, 1000 to a kcal
        out.add(new ActiveCaloriesBurnedRecord.Builder(meta(id, "active", version), t0, t1, Energy.fromCalories(active * 1000)).setStartZoneOffset(z).setEndZoneOffset(z).build());
        for (int from = 0; from < n; from += CHUNK) {
            int to = Math.min(n, from + CHUNK); Instant a = t0.plusSeconds(from), b = t0.plusSeconds(to);
            List<PowerRecordSample> ps = new ArrayList<>(); List<CyclingPedalingCadenceRecordSample> cs = new ArrayList<>(); List<HeartRateSample> hs = new ArrayList<>();
            for (int i = from; i < to; i++) {
                Instant t = t0.plusSeconds(i); int bpm = h.optInt(i);
                ps.add(new PowerRecordSample(Power.fromWatts(Math.max(0, w.getInt(i))), t)); cs.add(new CyclingPedalingCadenceRecordSample(Math.max(0, c.optInt(i)), t));
                if (bpm > 0 && bpm <= 300) hs.add(new HeartRateSample(bpm, t));
            }
            out.add(new PowerRecord.Builder(meta(id, "power" + from, version), a, b, ps).setStartZoneOffset(z).setEndZoneOffset(z).build());
            out.add(new CyclingPedalingCadenceRecord.Builder(meta(id, "cadence" + from, version), a, b, cs).setStartZoneOffset(z).setEndZoneOffset(z).build());
            if (!hs.isEmpty()) out.add(new HeartRateRecord.Builder(meta(id, "heart" + from, version), a, b, hs).setStartZoneOffset(z).setEndZoneOffset(z).build());
        }
        return out;
    }

    /** The fixed id makes Health Connect replace a record instead of adding it twice, for example after reinstalling this app. */
    private static Metadata meta(long ride, String part, long version) {
        return new Metadata.Builder().setClientRecordId("switchback-" + ride + "-" + part).setClientRecordVersion(version).setRecordingMethod(Metadata.RECORDING_METHOD_ACTIVELY_RECORDED)
            .setDevice(new Device.Builder().setManufacturer("Peloton").setModel("Bike+").setType(Device.DEVICE_TYPE_UNKNOWN).build()).build();
    }

    private <T> T wait(Consumer<OutcomeReceiver<T, HealthConnectException>> call) throws Exception {
        CompletableFuture<T> f = new CompletableFuture<>();
        call.accept(new OutcomeReceiver<>() {
            @Override public void onResult(T r) { f.complete(r); }
            @Override public void onError(HealthConnectException e) { f.completeExceptionally(e); }
        });
        try { return f.get(60, TimeUnit.SECONDS); } catch (ExecutionException e) { throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e; }
    }
}
