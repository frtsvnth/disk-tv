package ru.tuvio.tools.dlnaclient;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

public class FolderItemsTest {
    private final FolderItems folder = new FolderItems();
    private final SortPreferences order = new SortPreferences(new MemoryPreferences());

    private DmsItem movie(String id, String title) {
        return new DmsItem(id, "root", title, "video/mp4", "http://nas/" + id, 42, false, null, null);
    }

    private DmsItem sub(String id, String title) {
        return new DmsItem(id, "root", title, "text/srt", "http://nas/" + id, 5, false, null, null);
    }

    @Test public void searchHandlesMixedCaseYoAndSeveralWordsAcrossFilenamesAndFolders() {
        DmsItem video = movie("a", "Ёлки.S02E10.2020.mp4");
        DmsItem directory = new DmsItem("b", "root", "Елки 2020", null, null, 0, true, null, null);
        folder.load(Arrays.asList(video, directory, movie("c", "Елки 2021.mp4")));
        folder.update(order, " 2020   еЛкИ ");
        assertEquals(Arrays.asList(directory, video), folder.visible);
        assertEquals(1, folder.position("a"));
        folder.update(order, "Елки s02");
        assertEquals(Arrays.asList(video), folder.visible);
        folder.update(order, "Елки 999");
        assertTrue(folder.visible.isEmpty());
        assertEquals(-1, folder.position("a"));
        folder.update(order, "  ");
        assertEquals(3, folder.visible.size());
    }

    @Test public void changingOrderPreservesQueryAndServerOrderCanBeRestored() {
        DmsItem tenth = movie("10", "Series 10");
        DmsItem second = movie("2", "Series 2");
        List<DmsItem> source = Arrays.asList(tenth, movie("5", "Movie"), second);
        folder.load(source);
        folder.update(order, "series");
        assertEquals(Arrays.asList(second, tenth), folder.visible);
        order.field(2);
        folder.update(order, "series");
        assertEquals(Arrays.asList(tenth, second), folder.visible);
        order.descending(true);
        folder.update(order, "series");
        assertEquals(Arrays.asList(second, tenth), folder.visible);
        order.descending(false);
        folder.update(order, "");
        assertEquals(source, folder.visible);
    }

    @Test public void resumeFindsFreshUrlByIdAndKeepsSubtitlesExcludedFromSearch() {
        DmsItem video = movie("42", "Film.mkv");
        DmsItem copy = movie("41", "Film.mkv");
        folder.load(Arrays.asList(copy, sub("11", "Film.ru.srt"), video));
        folder.update(order, ".mkv");
        ResumeStore.ResumeEntry progress = new ResumeStore.ResumeEntry("Film.mkv", "http://old/42", 42000, 80000);
        DmsItem target = folder.resumeTarget("42", progress);
        assertSame(video, target);
        assertEquals("http://nas/42", target.url);
        assertEquals("http://nas/11", target.subtitles.get(0).url);
        assertEquals("ru", target.subtitles.get(0).language);
        assertNull(folder.resumeTarget("43", progress));
        assertNull(folder.resumeTarget("42", null));
        assertNull(folder.resumeTarget("42", new ResumeStore.ResumeEntry("Film.mkv", "", 0, 0)));
        assertNull(folder.resumeTarget("42", new ResumeStore.ResumeEntry("Other.mkv", "", 3000, 12000)));
    }

    @Test public void indexedSubtitlesKeepExactAndLanguageMatchesInServerOrder() {
        DmsItem first = movie("1", "Series.03.mkv");
        DmsItem second = movie("2", "Series.03.ru.mkv");
        folder.load(Arrays.asList(first, sub("10", "Series.03.ru.srt"), sub("11", "Series.03.srt"),
                second, sub("12", "Series.03.en-US.srt"), sub("13", "Series.03.director.srt")));
        assertEquals(3, first.subtitles.size());
        assertEquals("ru", first.subtitles.get(0).language);
        assertNull(first.subtitles.get(1).language);
        assertEquals("en-us", first.subtitles.get(2).language);
        assertEquals(1, second.subtitles.size());
        assertNull(second.subtitles.get(0).language);
        assertEquals("http://nas/10", second.subtitles.get(0).url);
    }

    @Test public void sortsEpisodesByMultipleNumericRunsWithoutIntegerOverflow() {
        DmsItem a = movie("1", "S2E02.mp4");
        DmsItem b = movie("2", "S02E10.mp4");
        DmsItem c = movie("3", "S10E1.mp4");
        DmsItem d = movie("4", "S1000000000000000000000E1.mp4");
        DmsItem e = movie("5", "S0E0.mp4");
        List<DmsItem> items = new ArrayList<>(Arrays.asList(c, d, b, e, a));
        order.sort(items);
        assertEquals(Arrays.asList(e, a, b, c, d), items);
        order.descending(true);
        order.sort(items);
        assertEquals(Arrays.asList(d, c, b, a, e), items);
        order.field(1); // Identical sizes use the same natural name order.
        order.descending(false);
        order.sort(items);
        assertEquals(Arrays.asList(e, a, b, c, d), items);
    }
}
