package ru.tuvio.tools.dlnaclient;

import org.junit.Test;
import java.util.List;

import static org.junit.Assert.*;

public class HomeLibraryTest {
    private final MemoryPreferences prefs = new MemoryPreferences();
    private final ResumeStore history = new ResumeStore(prefs);
    private final RecentStore folders = new RecentStore(prefs);
    private final Server nas = new Server("uuid:nas", "NAS", "http://nas/", "/control", "nas", 80);
    private final Server tv = new Server("uuid:tv", "TV", "http://tv/", "/control", "tv", 80);

    private static DmsItem movie(String id) {
        return new DmsItem(id, "films", "Фильм " + id, "video/mp4", "http://nas/" + id,
                0, false, null, null, 120_000, "", "", "");
    }

    private static DmsItem folder(String id) {
        return new DmsItem(id, "0", "NAS / " + id, null, null, 0, true, null, null);
    }

    @Test public void storesArtworkWithProgressAndCanStillLoadEntriesWithoutIt() {
        DmsItem video = movie("42");
        video.posterUrl = "http://nas/art/42";
        history.save(nas, "films", "NAS / Фильмы", video, 10_000, 120_000);
        assertEquals(video.posterUrl, new ResumeStore(prefs).inProgress().get(0).progress.posterUrl);
        history.save(nas.udn, "1", "Фильм", "http://nas/1", 5000, 120_000);
        assertNull(history.load(nas.udn, "1").posterUrl);
    }

    @Test public void resumeUsesLatestFolderAndPositionForEachServerAndVideo() {
        history.save(nas, "films", "NAS / Фильмы", movie("42"), 10_000, 120_000);
        history.save(tv, "0", "TV", movie("42"), 30_000, 120_000);
        history.save(nas, "all", "NAS / Всё", movie("42"), 50_000, 130_000);

        List<ResumeStore.ContinueItem> row = new ResumeStore(prefs).inProgress();
        assertEquals(2, row.size());
        ResumeStore.ContinueItem first = row.get(0);
        assertTrue(first.location.matches(nas.udn, "42"));
        assertEquals("all", first.location.folderId);
        assertEquals("NAS / Всё", first.location.title);
        assertEquals("Фильм 42", first.progress.title);
        assertEquals(50_000, first.progress.positionMs);
        assertEquals(130_000, first.progress.durationMs);
        assertTrue(row.get(1).location.matches(tv.udn, "42"));
        assertEquals("0", row.get(1).location.folderId);

        history.hide(first.location);
        assertEquals(1, history.inProgress().size());
        assertTrue(history.inProgress().get(0).location.matches(tv.udn, "42"));
        assertEquals(50_000, history.load(nas.udn, "42").positionMs);
        assertFalse(history.isWatched(nas.udn, "42"));
    }

    @Test public void onlyTenLatestShortcutsAreKeptButOlderPositionsSurvive() {
        for (int i = 1; i <= 12; i++)
            history.save(nas, "films", "NAS / Фильмы", movie("" + i), 20_000, 120_000);
        List<ResumeStore.ContinueItem> row = history.inProgress();
        assertEquals(10, row.size());
        for (int i = 0; i < row.size(); i++) assertEquals("" + (12 - i), row.get(i).location.videoId);
        assertEquals(20_000, history.load(nas.udn, "1").positionMs);
    }

    @Test public void watchingAgainRestoresProgressAndClearsWatchedFlag() {
        history.save(nas, "films", "NAS / Фильмы", movie("42"), 45_000, 120_000);
        history.setWatched(nas.udn, "42", true);
        assertTrue(history.inProgress().isEmpty());
        assertNull(history.load(nas.udn, "42"));
        assertTrue(history.isWatched(nas.udn, "42"));

        history.save(nas, "films", "NAS / Фильмы", movie("42"), 18_000, 120_000);
        assertFalse(history.isWatched(nas.udn, "42"));
        assertEquals(18_000, history.inProgress().get(0).progress.positionMs);
        history.remove(nas.udn, "42");
        assertTrue(history.inProgress().isEmpty());
        assertNull(history.load(nas.udn, "42"));
    }

    @Test public void fallsBackToServerDurationAndExcludesVeryShortAndNearEndPositions() {
        history.save(nas, null, null, movie("1"), 1_000, -1);
        assertTrue(history.inProgress().isEmpty());
        history.save(nas, null, null, movie("1"), 1_001, -1);
        ResumeStore.ContinueItem item = history.inProgress().get(0);
        assertEquals("films", item.location.folderId);
        assertEquals("NAS", item.location.title);
        assertEquals(120_000, item.progress.durationMs);
        history.save(nas, null, null, movie("1"), 115_000, -1);
        assertTrue(history.inProgress().isEmpty());

        DmsItem unknown = new DmsItem("2", "films", "Видео", "video/mp4", "http://nas/2",
                0, false, null, null);
        history.save(nas, "films", "NAS / Фильмы", unknown, 400_000, -1);
        assertEquals(400_000, history.inProgress().get(0).progress.positionMs);
    }

    @Test public void oldProgressWithoutAFolderStillWorksInsideTheFolder() {
        history.save(nas.udn, "42", "Фильм", "http://nas/42", 25_000, 120_000);
        assertTrue(history.inProgress().isEmpty());
        assertEquals(25_000, history.load(nas.udn, "42").positionMs);
        history.save(nas, "films", "NAS / Фильмы", movie("42"), 30_000, 120_000);
        assertEquals(30_000, history.inProgress().get(0).progress.positionMs);
    }

    @Test public void pinnedFoldersStayAheadOfRecentsAndRefreshTheirServerAddress() {
        folders.add(nas, folder("0"));
        assertTrue(folders.load().isEmpty());
        folders.add(nas, folder("series"));
        assertTrue(folders.togglePin(folders.load().get(0)));
        folders.add(tv, folder("series"));
        folders.add(tv, folder("series"));
        Server moved = new Server(nas.udn, "NAS", "http://new/", "/control", "new", 80);
        folders.add(moved, folder("series"));
        List<MediaLocation> row = new RecentStore(prefs).load();
        assertEquals(2, row.size());
        assertTrue(row.get(0).pinned);
        assertEquals("new", row.get(0).server.address);
        assertTrue(row.get(1).matches(tv.udn, "series"));

        assertTrue(folders.togglePin(row.get(0)));
        assertFalse(folders.load().get(0).pinned);
        folders.add(tv, folder("series"));
        assertEquals(tv.udn, folders.load().get(0).server.udn);
        folders.remove(folders.load().get(0));
        assertEquals(1, folders.load().size());
        assertEquals(nas.udn, folders.load().get(0).server.udn);
    }

    @Test public void pinsAndRecentFoldersHaveIndependentLimits() {
        for (int i = 0; i < 10; i++) {
            folders.add(nas, folder("pin" + i));
            assertTrue(folders.togglePin(folders.load().get(i)));
        }
        for (int i = 0; i < 12; i++) folders.add(nas, folder("recent" + i));
        List<MediaLocation> row = folders.load();
        assertEquals(20, row.size());
        for (int i = 0; i < 10; i++) assertTrue(row.get(i).pinned);
        assertEquals("recent11", row.get(10).folderId);
        assertEquals("recent2", row.get(19).folderId);
        assertFalse(folders.togglePin(row.get(10)));
        assertTrue(folders.togglePin(row.get(0)));
        assertEquals(19, folders.load().size());
        assertEquals(row.get(0).folderId, folders.load().get(9).folderId);
        assertFalse(folders.load().get(9).pinned);
    }

    @Test public void legacyFoldersSkipRootAndBrokenRowsAndCanBePinned() {
        String old = "{\"udn\":\"uuid:nas\",\"name\":\"NAS\",\"base\":\"http://nas/\","
                + "\"control\":\"/control\",\"address\":\"nas\",\"port\":80,"
                + "\"type\":\"urn:schemas-upnp-org:service:ContentDirectory:1\","
                + "\"id\":\"42\",\"title\":\"NAS / Архив\"}";
        prefs.edit().putString("recent_folders_v1", "[" + old.replace("42", "0") + ",{}," + old + "]").apply();
        List<MediaLocation> row = folders.load();
        assertEquals(1, row.size());
        assertEquals("NAS / Архив", row.get(0).title);
        assertFalse(row.get(0).pinned);
        assertNull(row.get(0).videoId);
        assertTrue(folders.togglePin(row.get(0)));
        assertTrue(new RecentStore(prefs).load().get(0).pinned);
    }
}
