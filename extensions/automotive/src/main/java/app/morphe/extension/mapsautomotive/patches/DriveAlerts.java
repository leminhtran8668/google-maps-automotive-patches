package app.morphe.extension.mapsautomotive.patches;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.util.Log;
import android.view.Gravity;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Rest reminder, charging stations and cameras on Maps' own screen. */
@SuppressWarnings("unused")
public final class DriveAlerts {
    private static final String TAG = "MorpheDriveAlerts";
    private static final long WARN_AFTER = 225 * 60_000L, BREAK = 15 * 60_000L;
    private static final List<Poi> points = new ArrayList<>();
    private static final Set<Poi> warned = new HashSet<>();
    private static Context app;
    private static Activity screen;
    private static LinearLayout list;
    private static TextView status;
    private static TextToSpeech tts;
    private static Location last;
    private static float bearing = -1;
    private static long lastRestWarn;

    private static final class Poi {
        String type, name;
        float heading = -1;
        final Location at = new Location("csv");
    }

    /** Injection point: MapsActivity.onCreate. */
    public static void install(Activity activity) {
        try {
            if (app == null) start(activity.getApplication());
            screen = activity;
            activity.getWindow().getDecorView().post(() -> addPanel(activity));
        } catch (Throwable error) {
            Log.w(TAG, "not installed", error);
        }
    }

    private static void start(Application application) {
        app = application;
        File external = app.getExternalFilesDir(null);
        if (external != null) load(new File(external, "points.csv"));
        load(new File(app.getFilesDir(), "mine.csv"));
        tts = new TextToSpeech(app, result -> {
            if (result == TextToSpeech.SUCCESS) tts.setLanguage(new Locale("vi", "VN"));
        });
        listen();
    }

    private static boolean listening;

    private static void listen() {
        if (listening) return;
        try {
            LocationManager manager = (LocationManager) app.getSystemService(Context.LOCATION_SERVICE);
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, new LocationListener() {
                @Override public void onLocationChanged(Location l) {
                    try {
                        update(l);
                    } catch (Throwable error) {
                        Log.w(TAG, "update failed", error);
                    }
                }
                @Override public void onProviderEnabled(String p) {}
                @Override public void onProviderDisabled(String p) {}
                @Override public void onStatusChanged(String p, int s, Bundle e) {}
            });
            listening = true;
        } catch (SecurityException notYet) {
            Log.i(TAG, "location permission not granted yet");
        }
    }

    // type,lat,lon,heading,name
    private static Poi load(String line) {
        String[] p = line.split(",", 5);
        if (p.length < 5) return null;
        try {
            Poi poi = new Poi();
            poi.type = p[0];
            poi.at.setLatitude(Double.parseDouble(p[1]));
            poi.at.setLongitude(Double.parseDouble(p[2]));
            if (!p[3].isEmpty()) poi.heading = Float.parseFloat(p[3]);
            poi.name = p[4];
            points.add(poi);
            return poi;
        } catch (NumberFormatException bad) {
            return null;
        }
    }

    private static void load(File file) {
        if (!file.exists()) return;
        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null; ) load(line);
        } catch (IOException error) {
            Log.w(TAG, "cannot read " + file, error);
        }
    }

    private static void addPanel(Activity activity) {
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        status = new TextView(activity);
        status.setTextSize(20);
        status.setTextColor(Color.YELLOW);
        status.setBackgroundColor(0xCC000000);
        LinearLayout buttons = new LinearLayout(activity);
        buttons.addView(button(activity, "SẠC", DriveAlerts::chargers));
        buttons.addView(button(activity, "+CAM", DriveAlerts::mark));
        list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        panel.addView(status);
        panel.addView(buttons);
        panel.addView(list);
        activity.addContentView(panel, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL | Gravity.END));
        listen();
    }

    private static Button button(Context context, String label, Runnable action) {
        Button b = new Button(context);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private static void say(String message) {
        TextView view = status;
        if (view != null) {
            view.setText(message);
            view.postDelayed(() -> view.setText(""), 8000);
        }
        tts.speak(message, TextToSpeech.QUEUE_ADD, null, message);
    }

    private static float angle(float a, float b) {
        return Math.abs((a - b + 540) % 360 - 180);
    }

    private static void update(Location l) {
        last = l;
        if (l.hasBearing() && l.getSpeed() > 3) bearing = l.getBearing();
        if (l.getSpeed() > 2) rest();
        warned.removeIf(p -> l.distanceTo(p.at) > 800);
        if (bearing < 0 || l.getSpeed() < 3) return;
        for (Poi p : points) {
            if (!p.type.equals("cam") || warned.contains(p)) continue;
            float d = l.distanceTo(p.at);
            if (d > 500 || angle(bearing, l.bearingTo(p.at)) > 35) continue;
            if (p.heading >= 0 && angle(bearing, p.heading) > 45) continue;
            warned.add(p);
            say("Phía trước " + (int) (d / 50) * 50 + " mét có camera. " + p.name);
        }
    }

    private static void rest() {
        SharedPreferences prefs = app.getSharedPreferences("morphe_drive_alerts", Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long from = prefs.getLong("start", now);
        if (now - prefs.getLong("move", now) >= BREAK) {
            from = now;
            lastRestWarn = 0;
        }
        prefs.edit().putLong("start", from).putLong("move", now).apply();
        long driven = now - from;
        if (driven >= WARN_AFTER && now - lastRestWarn >= BREAK) {
            lastRestWarn = now;
            long minutes = driven / 60_000;
            say("Bạn đã lái " + minutes / 60 + " giờ " + minutes % 60 + " phút. Hãy nghỉ ngơi.");
        }
    }

    private static void mark() {
        if (last == null) {
            say("Chưa có GPS");
            return;
        }
        String line = "cam," + last.getLatitude() + "," + last.getLongitude() + ","
                + (bearing < 0 ? "" : String.valueOf(bearing)) + ",Đã đánh dấu";
        try (Writer out = new OutputStreamWriter(
                new FileOutputStream(new File(app.getFilesDir(), "mine.csv"), true), StandardCharsets.UTF_8)) {
            out.write(line + "\n");
            warned.add(load(line));
            say("Đã lưu camera");
        } catch (IOException error) {
            say("Không lưu được");
        }
    }

    private static void chargers() {
        if (list.getChildCount() > 0) {
            list.removeAllViews();
            return;
        }
        Location here = last;
        if (here == null) {
            say("Chưa có GPS");
            return;
        }
        List<Poi> near = new ArrayList<>();
        for (Poi p : points) if (p.type.equals("charger")) near.add(p);
        near.sort(Comparator.comparingDouble(p -> here.distanceTo(p.at)));
        if (near.isEmpty()) say("Chưa có dữ liệu trạm sạc");
        for (Poi p : near.subList(0, Math.min(3, near.size()))) {
            String km = String.format(Locale.US, "%.1f", here.distanceTo(p.at) / 1000);
            list.addView(button(screen, p.name + " (" + km + " km)", () -> {
                list.removeAllViews();
                try {
                    screen.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
                            "google.navigation:q=" + p.at.getLatitude() + "," + p.at.getLongitude()))
                            .setPackage(screen.getPackageName()));
                } catch (Exception error) {
                    say("Không mở được dẫn đường");
                }
            }));
        }
    }
}
