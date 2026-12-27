package ru.tuvio.tools.dlnaclient;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Positions are keyed by persistent server UDN and media object ID, independently of the home row. */
public class ResumeStore {
    private static final String CONTINUE = "continue_v1";
    private static final int LIMIT = 10;
    private final SharedPreferences prefs;

    public ResumeStore(Context context) {
        this(PreferenceManager.getDefaultSharedPreferences(context));
    }

    ResumeStore(SharedPreferences prefs) { this.prefs = prefs; }

    public String entryKey(String server, String objectId) {
        return "resume_" + server.length() + ":" + server + objectId;
    }

    void save(Server server, String folderId, String path, DmsItem item, long position, long duration) {
        if (folderId == null || folderId.isEmpty()) folderId = item.parentId;
        if (path == null || path.isEmpty()) path = server.friendlyName;
        MediaLocation location = folderId == null || folderId.isEmpty() ? null
                : new MediaLocation(server, folderId, path, item.objectId, false);
        save(server.udn, item.objectId, item.title, item.url, position,
                duration > 0 ? duration : item.durationMs, location, item.posterUrl);
    }

    public void save(String server, String id, String title, String url, long position, long duration) {
        save(server, id, title, url, position, duration, null, null);
    }

    private void save(String server, String id, String title, String url, long position, long duration,
                      MediaLocation location, String posterUrl) {
        if (server == null || id == null) return;
        try {
            JSONObject value = new JSONObject().put("title", title).put("url", url)
                    .put("pos", Math.max(0, position)).put("dur", duration).put("poster", posterUrl);
            String key = entryKey(server, id);
            SharedPreferences.Editor edit = prefs.edit().putString(key, value.toString());
            boolean resumable = new ResumeEntry(title, url, position, duration).hasResume();
            if (resumable) edit.remove("watched:" + key);
            if (location != null) {
                List<MediaLocation> entries = MediaLocation.read(prefs, CONTINUE);
                entries.removeIf(r -> r.matches(server, id));
                if (resumable) entries.add(0, location);
                MediaLocation.write(edit, CONTINUE, entries.subList(0, Math.min(LIMIT, entries.size())));
            }
            edit.apply();
        } catch (JSONException ignored) {}
    }

    public ResumeEntry load(String server, String id) {
        try {
            String raw = prefs.getString(entryKey(server, id), null);
            if (raw == null) return null;
            JSONObject value = new JSONObject(raw);
            return new ResumeEntry(value.optString("title"), value.optString("url"),
                    value.getLong("pos"), value.optLong("dur", -1), value.optString("poster", null));
        } catch (JSONException | ClassCastException e) { return null; }
    }

    static final class ContinueItem {
        final MediaLocation location;
        final ResumeEntry progress;

        ContinueItem(MediaLocation location, ResumeEntry progress) {
            this.location = location;
            this.progress = progress;
        }
    }

    List<ContinueItem> inProgress() {
        List<ContinueItem> result = new ArrayList<>();
        for (MediaLocation r : MediaLocation.read(prefs, CONTINUE)) {
            if (r.videoId == null) continue;
            ResumeEntry progress = load(r.server.udn, r.videoId);
            if (progress != null && progress.hasResume() && !isWatched(r.server.udn, r.videoId)) {
                result.add(new ContinueItem(r, progress));
            }
        }
        return result;
    }

    // Removing a shortcut leaves the progress in the folder intact.
    void hide(MediaLocation location) {
        SharedPreferences.Editor edit = prefs.edit();
        removeShortcut(edit, location.server.udn, location.videoId);
        edit.apply();
    }

    private void removeShortcut(SharedPreferences.Editor edit, String server, String id) {
        List<MediaLocation> entries = MediaLocation.read(prefs, CONTINUE);
        if (entries.removeIf(r -> r.matches(server, id))) MediaLocation.write(edit, CONTINUE, entries);
    }

    public boolean isWatched(String server, String id) {
        return prefs.getBoolean("watched:" + entryKey(server, id), false);
    }

    public void setWatched(String server, String id, boolean watched) {
        String key = entryKey(server, id);
        SharedPreferences.Editor edit = prefs.edit();
        if (watched) {
            edit.putBoolean("watched:" + key, true).remove(key);
            removeShortcut(edit, server, id);
        } else {
            edit.remove("watched:" + key);
        }
        edit.apply();
    }

    public void remove(String server, String id) {
        SharedPreferences.Editor edit = prefs.edit().remove(entryKey(server, id));
        removeShortcut(edit, server, id);
        edit.apply();
    }

    public static class ResumeEntry {
        public final String title, url, posterUrl;
        public final long positionMs, durationMs;
        public ResumeEntry(String title, String url, long position, long duration) {
            this(title, url, position, duration, null);
        }
        ResumeEntry(String title, String url, long position, long duration, String posterUrl) {
            this.posterUrl = posterUrl;
            this.title = title; this.url = url; positionMs = position; durationMs = duration;
        }
        public boolean hasResume() {
            return positionMs > 1000 && (durationMs <= 0 || durationMs - positionMs > 5000);
        }
    }
}
