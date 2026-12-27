package ru.tuvio.tools.dlnaclient;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The complete server response and the ordered, filtered rows shown on screen. */
final class FolderItems {
    private List<DmsItem> source;
    private final List<DmsItem> sorted = new ArrayList<>();
    final List<DmsItem> visible = new ArrayList<>();
    private int field = -1;
    private boolean descending, foldersFirst;
    private String query;

    void load(List<DmsItem> items) {
        load(items, null);
    }

    void load(List<DmsItem> items, String baseUrl) {
        source = items;
        // Match against the full folder, even when search hides artwork or subtitles.
        MediaDetails.attachSidecars(source, baseUrl);
        field = -1;
    }

    DmsItem nextEpisode(DmsItem item) { return Episodes.next(source, item); }

    boolean loaded() { return source != null; }

    /** Returns true if the order or the set of visible rows has changed. */
    boolean update(SortPreferences order, String search) {
        boolean changed = field != order.field() || descending != order.descending()
                || foldersFirst != order.foldersFirst();
        if (changed) {
            field = order.field();
            descending = order.descending();
            foldersFirst = order.foldersFirst();
            sorted.clear();
            sorted.addAll(source);
            order.sort(sorted);
        } else if (search.equals(query)) {
            return false;
        }
        query = search;
        visible.clear();
        if (query.trim().isEmpty()) {
            visible.addAll(sorted);
            return true;
        }
        String[] words = normalize(query.trim()).split("\\s+");
        for (DmsItem item : sorted) {
            String title = normalize(item.title);
            boolean match = true;
            for (String word : words) {
                if (!title.contains(word)) {
                    match = false;
                    break;
                }
            }
            if (match) visible.add(item);
        }
        return true;
    }

    int position(String id) {
        if (id != null) {
            for (int i = 0; i < visible.size(); i++) {
                if (id.equals(visible.get(i).objectId)) return i;
            }
        }
        return -1;
    }

    DmsItem resumeTarget(String id, ResumeStore.ResumeEntry progress) {
        int position = position(id);
        if (position < 0 || progress == null || !progress.hasResume()) return null;
        DmsItem item = visible.get(position);
        // Servers can reassign an object ID after reindexing. URLs can legitimately change.
        return !item.isFolder && item.title.equals(progress.title) ? item : null;
    }

    private static String normalize(String text) {
        return text.toLowerCase(Locale.ROOT).replace('ё', 'е');
    }
}
