package ru.tuvio.tools.dlnaclient;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** A folder or a video inside it. The URL of the video is resolved again on open. */
final class MediaLocation {
    final Server server;
    final String folderId;
    final String title; // Full folder path, including the drive name.
    final String videoId;
    final boolean pinned;

    MediaLocation(Server server, String folderId, String title, String videoId, boolean pinned) {
        this.server = server;
        this.folderId = folderId;
        this.title = title;
        this.videoId = videoId;
        this.pinned = pinned;
    }

    boolean matches(String udn, String id) {
        return server.udn.equals(udn) && (videoId == null ? folderId : videoId).equals(id);
    }

    long stableId() {
        return Ui.identity(server.udn.length() + ":" + server.udn + (videoId == null ? folderId : videoId));
    }

    static List<MediaLocation> read(SharedPreferences prefs, String key) {
        List<MediaLocation> result = new ArrayList<>();
        try {
            JSONArray entries = new JSONArray(prefs.getString(key, "[]"));
            for (int i = 0; i < entries.length(); i++) {
                try {
                    JSONObject row = entries.getJSONObject(i);
                    Server s = new Server(row.getString("udn"), row.getString("name"), row.getString("base"),
                            row.getString("control"), row.getString("address"), row.getInt("port"), row.getString("type"));
                    result.add(new MediaLocation(s, row.getString("id"), row.getString("title"),
                            row.optString("video", null), row.optBoolean("pinned")));
                } catch (JSONException ignored) {
                    // A broken record must not hide the rest of the library.
                }
            }
        } catch (JSONException | ClassCastException ignored) {}
        return result;
    }

    static void write(SharedPreferences.Editor editor, String key, List<MediaLocation> entries) {
        JSONArray array = new JSONArray();
        for (MediaLocation entry : entries) {
            Server s = entry.server;
            try {
                array.put(new JSONObject().put("udn", s.udn).put("name", s.friendlyName)
                        .put("base", s.baseUrl).put("control", s.controlUrl).put("address", s.address)
                        .put("port", s.port).put("type", s.serviceType).put("id", entry.folderId)
                        .put("title", entry.title).put("video", entry.videoId).put("pinned", entry.pinned));
            } catch (JSONException ignored) {}
        }
        editor.putString(key, array.toString());
    }
}
