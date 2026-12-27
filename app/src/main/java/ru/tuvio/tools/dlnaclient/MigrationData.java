package ru.tuvio.tools.dlnaclient;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.preference.PreferenceManager;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class MigrationData {
    private static final String LEGACY_PACKAGE = "ru.tuvio.tools.dlnaclient";
    private static Uri historyUri() {
        return Uri.parse("content://" + LEGACY_PACKAGE + ".migration/history");
    }
    private static final String[] SETTINGS = {"history", "browse_settings", "player_settings", "playback_settings"};
    private static final int MAX_BYTES = 16 * 1024 * 1024;
    private static final ExecutorService BACKGROUND = Executors.newSingleThreadExecutor();

    private MigrationData() {}

    private static SharedPreferences settings(Context context, String name) {
        if (name.equals("history")) return PreferenceManager.getDefaultSharedPreferences(context);
        return context.getSharedPreferences(name, Context.MODE_PRIVATE);
    }

    static void importOnStart(android.app.Activity activity, Runnable onImported) {
        Context context = activity.getApplicationContext();
        BACKGROUND.execute(() -> {
            SharedPreferences state = context.getSharedPreferences("migration", Context.MODE_PRIVATE);
            if (state.getBoolean("imported", false)) return;
            if (context.getPackageManager().checkSignatures(context.getPackageName(), LEGACY_PACKAGE)
                    != PackageManager.SIGNATURE_MATCH) return;
            try (InputStream in = context.getContentResolver().openInputStream(historyUri())) {
                if (in == null) return;
                byte[] buffer = new byte[8192];
                ByteArrayOutputStream data = new ByteArrayOutputStream();
                for (int n; (n = in.read(buffer)) != -1;) {
                    if (data.size() + n > MAX_BYTES) return;
                    data.write(buffer, 0, n);
                }
                JSONObject payload = new JSONObject(new String(data.toByteArray(), StandardCharsets.UTF_8));
                for (String name : SETTINGS) {
                    SharedPreferences preferences = settings(context, name);
                    if (!mergeMissing(preferences, payload.getJSONObject(name))) return;
                }
                if (state.edit().putBoolean("imported", true).commit()) {
                    activity.runOnUiThread(onImported);
                }
            } catch (Exception ignored) {
                // The legacy app may be missing or still on a version without the migration provider.
            }
        });
    }

    static boolean mergeMissing(SharedPreferences preferences, JSONObject source) throws JSONException {
        SharedPreferences.Editor editor = preferences.edit();
        for (Iterator<String> it = source.keys(); it.hasNext();) {
            String key = it.next();
            if (preferences.contains(key)) continue;
            Object value = source.get(key);
            if (value instanceof String) editor.putString(key, (String) value);
            else if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
            else if (value instanceof Integer) editor.putInt(key, (Integer) value);
        }
        return editor.commit();
    }
}
