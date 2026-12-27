package ru.tuvio.tools.dlnaclient;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlaybackPreferencesTest {
    @Test public void episodeAutoplayAndSeekPreviewsStartEnabled() {
        PlaybackPreferences prefs = new PlaybackPreferences(new MemoryPreferences());
        assertTrue(prefs.autoNext());
        assertTrue(prefs.seekPreviews());
    }

    @Test public void playbackSwitchesAreIndependentAndPersistAfterReopening() {
        MemoryPreferences store = new MemoryPreferences();
        PlaybackPreferences first = new PlaybackPreferences(store);
        first.setAutoNext(false);
        assertTrue(first.seekPreviews());
        first.setSeekPreviews(false);

        PlaybackPreferences reopened = new PlaybackPreferences(store);
        assertFalse(reopened.autoNext());
        assertFalse(reopened.seekPreviews());
        reopened.setAutoNext(true);
        assertTrue(first.autoNext());
        assertFalse(first.seekPreviews());
    }

    @Test public void invalidTypesFallBackToPlaybackDefaults() {
        MemoryPreferences store = new MemoryPreferences();
        store.edit().putString("auto_next", "bad").putInt("seek_previews", 0).apply();
        PlaybackPreferences prefs = new PlaybackPreferences(store);
        assertTrue(prefs.autoNext());
        assertTrue(prefs.seekPreviews());
    }
}
