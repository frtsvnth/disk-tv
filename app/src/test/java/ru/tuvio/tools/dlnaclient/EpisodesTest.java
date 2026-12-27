package ru.tuvio.tools.dlnaclient;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;

public class EpisodesTest {
    private static DmsItem movie(String id, String title) {
        return new DmsItem(id, "series", title, "video/mp4", "http://nas/" + id, 42, false, null, null);
    }

    private static void consecutive(String first, String second) {
        DmsItem current = movie("a", first);
        DmsItem next = movie("b", second);
        assertSame(next, Episodes.next(Arrays.asList(next, current), current));
        assertNull(Episodes.next(Arrays.asList(current, next), next));
    }

    private static void unrelated(String first, String second) {
        DmsItem current = movie("a", first);
        assertNull(Episodes.next(Arrays.asList(movie("b", second), current), current));
    }

    @Test public void acceptsCommonSeasonMarkersAndDifferentEpisodeTitles() {
        consecutive("S01E02.mkv", "S01E03.mkv");
        consecutive("Наш.Город.s01e09.Парк.1080p.mkv", "Наш город S1E10 - Дом.mp4");
        consecutive("Show - 1x02 (Pilot)", "Show - 1x03 (Bridge)");
        consecutive("Show 2х09", "Show S02E10");
    }

    @Test public void acceptsExplicitAndNumberOnlyEpisodes() {
        consecutive("Серия 2", "Серия 3");
        consecutive("Приключения.серия.01.море", "Приключения - Серия 02. Горы");
        consecutive("EPISODE 09.mp4", "Episode 10.mp4");
        consecutive("02.mkv", "03.mkv");
        consecutive("09. Название", "10. Другая серия");
        consecutive("010.mkv", "011. Финал.mkv");
    }

    @Test public void noGapsSeasonChangesOrDifferentSeries() {
        unrelated("Серия 02", "Серия 04");
        unrelated("Show S01E01", "Show S02E02");
        unrelated("Show 1x02", "Other 1x03");
        unrelated("Первый.серия 2", "Второй.серия 3");
        unrelated("S01E02", "Серия 3");
        unrelated("02.mkv", "S01E03.mkv");
    }

    @Test public void avoidsMoviesDatesResolutionAndMultiEpisodeRanges() {
        unrelated("Фильм 1.mkv", "Фильм 2.mkv");
        unrelated("2024.mkv", "2025.mkv");
        unrelated("12.Monkeys.mkv", "13.Assassins.mkv");
        unrelated("12.03.2025.mkv", "13.03.2025.mkv");
        unrelated("1080p.mkv", "1081p.mkv");
        unrelated("S01E01-E02.mkv", "S01E02.mkv");
        unrelated("Show S01E01", "Show S01E02.S01E03");
        unrelated("S01E01", "S01E02E03");
        unrelated("S01E01", "S01E02-03");
    }

    @Test public void ambiguousVersionsOfEitherEpisodeDisableAutoplay() {
        DmsItem current = movie("a", "Film S1E1.mkv");
        DmsItem next = movie("b", "Film S1E2.mkv");
        assertNull(Episodes.next(Arrays.asList(current, next, movie("c", "Film.S01E02.1080p")), current));
        assertNull(Episodes.next(Arrays.asList(current, next, movie("d", "Film.S01E01.HD")), current));
    }

    @Test public void excludesNonVideoMissingUrlsAndOtherDirectories() {
        DmsItem current = movie("a", "S01E01");
        DmsItem folder = new DmsItem("b", "series", "S01E02", null, null, 0, true, null, null);
        DmsItem audio = new DmsItem("c", "series", "S01E02.mp4", "audio/mp4", "http://nas/c", 3, false, null, null);
        DmsItem missing = new DmsItem("d", "series", "S01E02", "video/mp4", "", 0, false, null, null);
        DmsItem other = new DmsItem("e", "other", "S01E02", "video/mp4", "http://nas/e", 3, false, null, null);
        assertNull(Episodes.next(Arrays.asList(current, folder, audio, missing, other), current));
        DmsItem next = movie("f", "S01E02");
        assertSame(next, Episodes.next(Arrays.asList(folder, current, other, next, audio, missing), current));
    }

    @Test public void inconsistentAlbumMetadataIsAmbiguous() {
        DmsItem a = new DmsItem("a", "series", "01.mkv", "video/mp4", "http://nas/a", 4, false, "A", null);
        DmsItem b = new DmsItem("b", "series", "02.mkv", "video/mp4", "http://nas/b", 4, false, "B", null);
        assertNull(Episodes.next(Arrays.asList(a, b), a));
    }

    @Test public void noAutoplayForEmptyOrReplacedListing() {
        DmsItem current = movie("a", "Series S01E01");
        DmsItem next = movie("b", "Series S01E02");
        assertNull(Episodes.next(null, current));
        assertNull(Episodes.next(Collections.emptyList(), current));
        assertNull(Episodes.next(Arrays.asList(current, next), null));
        assertNull(Episodes.next(Collections.singletonList(next), current));
        assertNull(Episodes.next(Arrays.asList(movie("c", current.title), next), current));
        assertNull(Episodes.next(Arrays.asList(current, movie("a", next.title)), current));
    }

    @Test public void searchAndOrderingDoNotChangeTheEpisodeChosen() {
        DmsItem current = movie("a", "Show S01E02");
        DmsItem next = movie("b", "Show S01E03");
        DmsItem later = movie("c", "Show S01E04");
        FolderItems folder = new FolderItems();
        folder.load(Arrays.asList(next, later, current));
        SortPreferences order = new SortPreferences(new MemoryPreferences());
        order.descending(true);
        folder.update(order, "E02");
        assertEquals(Collections.singletonList(current), folder.visible);
        assertSame(next, folder.nextEpisode(current));
        folder.update(order, "");
        assertSame(next, folder.nextEpisode(current));
        assertSame(later, folder.nextEpisode(next));
        assertNull(folder.nextEpisode(later));
    }
}
