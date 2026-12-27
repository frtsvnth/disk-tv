package ru.tuvio.tools.dlnaclient;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import java.util.List;

final class RecentStore {
    private static final String KEY = "recent_folders_v1";
    private static final int LIMIT = 10;
    private final SharedPreferences prefs;

    RecentStore(Context context) { this(PreferenceManager.getDefaultSharedPreferences(context)); }
    RecentStore(SharedPreferences prefs) { this.prefs = prefs; }

    List<MediaLocation> load() {
        List<MediaLocation> entries = MediaLocation.read(prefs, KEY);
        entries.removeIf(r -> "0".equals(r.folderId) || r.videoId != null);
        return entries;
    }

    void add(Server server, DmsItem folder) {
        if ("0".equals(folder.objectId)) return;
        List<MediaLocation> entries = load();
        for (int i = 0; i < entries.size(); i++) {
            MediaLocation r = entries.get(i);
            if (r.pinned && r.matches(server.udn, folder.objectId)) {
                entries.set(i, new MediaLocation(server, folder.objectId, folder.title, null, true));
                save(entries);
                return;
            }
        }
        insert(entries, new MediaLocation(server, folder.objectId, folder.title, null, false));
    }

    boolean togglePin(MediaLocation folder) {
        List<MediaLocation> entries = load();
        if (!folder.pinned && pinnedCount(entries) >= LIMIT) return false;
        insert(entries, new MediaLocation(folder.server, folder.folderId, folder.title, null, !folder.pinned));
        return true;
    }

    void remove(MediaLocation folder) {
        List<MediaLocation> entries = load();
        entries.removeIf(r -> r.matches(folder.server.udn, folder.folderId));
        save(entries);
    }

    private static int pinnedCount(List<MediaLocation> entries) {
        int count = 0;
        for (MediaLocation r : entries) if (r.pinned) count++;
        return count;
    }

    private void insert(List<MediaLocation> entries, MediaLocation folder) {
        entries.removeIf(r -> r.matches(folder.server.udn, folder.folderId));
        int pins = pinnedCount(entries);
        entries.add(folder.pinned ? 0 : pins, folder);
        if (!folder.pinned && entries.size() > pins + LIMIT) entries.remove(entries.size() - 1);
        save(entries);
    }

    private void save(List<MediaLocation> entries) {
        SharedPreferences.Editor editor = prefs.edit();
        MediaLocation.write(editor, KEY, entries);
        editor.apply();
    }
}
