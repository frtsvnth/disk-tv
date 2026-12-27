package ru.tuvio.tools.dlnaclient;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

public class SettingsActivity extends AppCompatActivity {
    private final List<Runnable> refreshers = new ArrayList<>();
    private PlaybackPreferences playback;
    private ScrollView options;
    private View currentTab;
    private ViewGroup currentGroup;
    private TextView hint;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_settings);
        options = findViewById(R.id.settingsOptions);
        hint = findViewById(R.id.settingsHint);
        findViewById(R.id.settingsBack).setOnClickListener(v -> finish());
        ((TextView) findViewById(R.id.settingsVersion)).setText(getString(
                R.string.settings_version, getString(R.string.app_name), BuildConfig.VERSION_NAME));

        playback = new PlaybackPreferences(this);
        configurePlayback();
        configureFolders();
        configureApplication();

        tab(R.id.tabPlayback, R.id.playbackOptions, R.string.default_player_hint);
        tab(R.id.tabTracks, R.id.trackOptions, R.string.settings_tracks_hint);
        tab(R.id.tabFolders, R.id.folderOptions, R.string.settings_sort_hint);
        tab(R.id.tabApplication, R.id.applicationOptions, R.string.settings_home_hint);

        int initialTab = state == null ? R.id.tabPlayback : state.getInt("tab", R.id.tabPlayback);
        findViewById(initialTab).setFocusedByDefault(true);
        findViewById(initialTab).requestFocus();
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (options.hasFocus()) currentTab.requestFocus();
                else finish();
            }
        });
    }

    @Override protected void onResume() {
        super.onResume();
        for (Runnable refresh : refreshers) refresh.run();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("tab", currentTab.getId());
        super.onSaveInstanceState(state);
    }

    // Focus previews a section. Right and OK enter it at the last focused row.
    private void tab(int tabId, int groupId, int help) {
        View tab = findViewById(tabId);
        ViewGroup group = findViewById(groupId);
        tab.setNextFocusRightId(group.getChildAt(0).getId());
        View last = null;
        for (int i = 0; i < group.getChildCount(); i++) {
            View row = group.getChildAt(i);
            if (row.getVisibility() == View.GONE) continue;
            row.setNextFocusLeftId(tabId);
            row.setNextFocusUpId(last == null ? row.getId() : last.getId());
            if (last != null) last.setNextFocusDownId(row.getId());
            last = row;
        }
        if (last != null) last.setNextFocusDownId(last.getId());

        Runnable show = () -> {
            if (tab != currentTab) {
                if (currentTab != null) {
                    currentTab.setSelected(false);
                    currentGroup.setVisibility(View.GONE);
                }
                currentTab = tab;
                currentGroup = group;
                tab.setSelected(true);
                group.setVisibility(View.VISIBLE);
                options.scrollTo(0, 0);
                findViewById(R.id.settingsBack).setNextFocusDownId(tabId);
            }
            hint.setText(help);
        };
        tab.setOnFocusChangeListener((v, focused) -> { if (focused) show.run(); });
        tab.setOnClickListener(v -> {
            show.run();
            findViewById(tab.getNextFocusRightId()).requestFocus();
        });
        if (currentTab == null) show.run();
    }

    private View row(int id, int label, int help) {
        View row = findViewById(id);
        ((TextView) row.findViewById(R.id.settingLabel)).setText(label);
        row.setOnFocusChangeListener((v, focused) -> {
            if (!focused) return;
            currentTab.setNextFocusRightId(id);
            hint.setText(help);
        });
        return row;
    }

    private void configurePlayback() {
        View player = row(R.id.chooseDefaultPlayer, R.string.default_player, R.string.external_progress_hint);
        TextView value = player.findViewById(R.id.settingValue);
        refreshers.add(() -> value.setText(PlayerPreferences.INTERNAL.equals(new PlayerPreferences(this).get())
                ? getString(R.string.internal_player) : PlayerResolver.preferredLabel(this)));
        player.setOnClickListener(v -> PlayerPicker.show(this, null, (option, remember) -> {
            new PlayerPreferences(this).set(option.id);
            value.setText(option.label);
        }));

        toggle(R.id.autoNext, R.string.settings_auto_next, R.string.settings_auto_next_hint,
                R.string.settings_on, R.string.settings_off, playback::autoNext,
                () -> playback.setAutoNext(!playback.autoNext()));
        intChoice(R.id.seekStep, R.string.settings_seek, R.string.settings_seek_hint,
                R.array.settings_seek_steps, "seek", 1, 1, 2, 5, 10);
        toggle(R.id.seekPreviews, R.string.settings_seek_previews, R.string.settings_seek_previews_hint,
                R.string.settings_on, R.string.settings_off, playback::seekPreviews,
                () -> playback.setSeekPreviews(!playback.seekPreviews()));
        stringChoice(R.id.aspectMode, R.string.settings_aspect, R.string.settings_aspect_hint,
                R.array.settings_aspect_modes, "aspect", "fit", "fit", "zoom", "fill");
        intChoice(R.id.networkBuffer, R.string.settings_buffer, R.string.settings_buffer_hint,
                R.array.settings_buffer_sizes, "buffer", 32, 16, 32, 64);
        preferenceToggle(R.id.frameMatching, R.string.settings_frame_match, R.string.settings_frame_hint,
                "frame_match", false);

        stringChoice(R.id.audioLanguage, R.string.settings_audio, R.string.settings_tracks_hint,
                R.array.settings_audio_languages, "audio_language", "ru",
                "system", "ru", "en", "uk", "ja", "de", "fr");
        stringChoice(R.id.subtitleLanguage, R.string.settings_captions, R.string.settings_captions_hint,
                R.array.settings_caption_languages, "subtitle_language", "forced",
                "forced", "off", "system", "ru", "en", "uk", "ja", "de", "fr");
        intChoice(R.id.subtitleSize, R.string.settings_caption_size, R.string.settings_tracks_hint,
                R.array.settings_caption_sizes, "subtitle_size", 22, 18, 22, 28, 34);
        stringChoice(R.id.subtitleStyle, R.string.settings_caption_style, R.string.settings_tracks_hint,
                R.array.settings_caption_styles, "subtitle_style", "original", "original", "white", "yellow");
    }

    private void configureFolders() {
        SortPreferences sort = new SortPreferences(this);
        choice(R.id.sortField, R.string.browser_sort, R.string.settings_sort_hint,
                R.array.settings_sort_fields, sort::field, sort::field);
        toggle(R.id.sortDirection, R.string.settings_direction, R.string.settings_sort_hint,
                R.string.browser_sort_descending, R.string.browser_sort_ascending, sort::descending,
                () -> sort.descending(!sort.descending()));
        toggle(R.id.sortFolders, R.string.browser_folders_first, R.string.settings_first_hint,
                R.string.settings_on, R.string.settings_off, sort::foldersFirst,
                () -> sort.foldersFirst(!sort.foldersFirst()));
    }

    private void configureApplication() {
        preferenceToggle(R.id.showProgress, R.string.settings_show_progress, R.string.settings_progress_hint,
                "show_progress", true);
        preferenceToggle(R.id.showRecent, R.string.settings_show_recent, R.string.settings_recent_hint,
                "show_recent", true);

        AppUpdates updates = new AppUpdates(this);
        View check = row(R.id.checkUpdates, R.string.update_check, R.string.settings_update_hint);
        check.findViewById(R.id.settingValue).setVisibility(View.GONE);
        check.setOnClickListener(v -> updates.check(true));
    }

    private void preferenceToggle(int id, int label, int help, String key, boolean fallback) {
        BooleanSupplier read = () -> playback.bool(key, fallback);
        toggle(id, label, help, R.string.settings_on, R.string.settings_off, read,
                () -> playback.set(key, !read.getAsBoolean()));
    }

    private void toggle(int id, int label, int help, int on, int off, BooleanSupplier read, Runnable flip) {
        View row = row(id, label, help);
        TextView value = row.findViewById(R.id.settingValue);
        row.findViewById(R.id.settingArrow).setVisibility(View.INVISIBLE);
        Runnable refresh = () -> value.setText(read.getAsBoolean() ? on : off);
        refreshers.add(refresh);
        row.setOnClickListener(v -> {
            flip.run();
            refresh.run();
        });
    }

    private void stringChoice(int id, int label, int help, int labels, String key, String fallback,
                              String... values) {
        List<String> choices = Arrays.asList(values);
        choice(id, label, help, labels, () -> {
            int index = choices.indexOf(playback.string(key, fallback));
            return index < 0 ? choices.indexOf(fallback) : index;
        }, index -> playback.set(key, values[index]));
    }

    private void intChoice(int id, int label, int help, int labels, String key, int fallback,
                           Integer... values) {
        List<Integer> choices = Arrays.asList(values);
        choice(id, label, help, labels, () -> {
            int index = choices.indexOf(playback.integer(key, fallback));
            return index < 0 ? choices.indexOf(fallback) : index;
        }, index -> {
            playback.set(key, values[index]);
            if (key.equals("subtitle_size")) playback.set("subtitle_size_custom", true);
        });
    }

    private void choice(int id, int label, int help, int labels, IntSupplier read, IntConsumer save) {
        View row = row(id, label, help);
        TextView value = row.findViewById(R.id.settingValue);
        String[] items = getResources().getStringArray(labels);
        Runnable refresh = () -> value.setText(items[read.getAsInt()]);
        refreshers.add(refresh);
        row.setOnClickListener(v -> {
            int selected = read.getAsInt();
            AlertDialog dialog = new AlertDialog.Builder(this).setTitle(label)
                    .setSingleChoiceItems(items, selected, (d, index) -> {
                        save.accept(index);
                        refresh.run();
                        d.dismiss();
                    }).show();
            dialog.getListView().setSelection(selected);
            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawableResource(R.drawable.dialog_bg);
                int maxWidth = getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 96);
                window.setLayout(Math.min(Ui.dp(this, 480), maxWidth), ViewGroup.LayoutParams.WRAP_CONTENT);
            }
        });
    }
}
