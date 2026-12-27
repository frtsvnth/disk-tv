package ru.tuvio.tools.dlnaclient;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.OneShotPreDrawListener;
import androidx.lifecycle.Lifecycle;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * File/folder browser for a DLNA MediaServer.
 * - Shows children of the current objectId.
 * - Click a folder -> descend into it (new BrowserActivity on the back stack).
 * - Click "up" -> go back to parent folder.
 * - Click a video file -> check resume store, then play.
 */
public class BrowserActivity extends AppCompatActivity implements UpnpClient.Callback {

    private static final int VIMU_PLAYBACK_REQUEST = 121;
    private static final int INTERNAL_PLAYBACK_REQUEST = 122;
    private DmsItem pendingVimuItem;
    private String pendingVimuPackage;
    // Keep the offer in this activity only. A recreated browser has a fresh directory listing.
    private String offeredAfter;
    private DmsItem offeredEpisode, pendingEpisode;
    private Server server;
    private String objectId;
    private String path;

    private RecyclerView list;
    private LinearLayoutManager layout;
    private TextView status;
    private View searchButton, sortButton;
    private BrowseAdapter adapter;
    private SortPreferences order;
    private final FolderItems folder = new FolderItems();
    private final List<DmsItem> items = folder.visible;
    private String query = "";
    private String beforeSearch, restoreFocus, pendingResume;
    private boolean loading;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_browser);
        server = (Server) getIntent().getSerializableExtra("server");
        if (server == null) {
            finish();
            return;
        }
        objectId = getIntent().getStringExtra("objectId");
        if (objectId == null) objectId = "0";
        path = getIntent().getStringExtra("path");
        if (path == null) path = server.friendlyName;
        if (state == null) {
            pendingResume = getIntent().getStringExtra("resumeObjectId");
            restoreFocus = getIntent().getStringExtra("focusObjectId");
        } else {
            pendingVimuItem = (DmsItem) state.getSerializable("vimuItem");
            pendingVimuPackage = state.getString("vimuPackage");
            pendingResume = state.getString("pendingResume");
            restoreFocus = state.getString("focus");
            query = state.getString("query", "");
            beforeSearch = state.getString("beforeSearch");
        }

        status = findViewById(R.id.emptyBrowse);
        searchButton = findViewById(R.id.btnSearch);
        sortButton = findViewById(R.id.btnSort);
        order = new SortPreferences(this);
        searchButton.setOnClickListener(v -> FolderDialogs.search(this, query, this::search));
        sortButton.setOnClickListener(v -> {
            String selected = focusedId();
            FolderDialogs.sort(this, order, () -> showRows(selected, true));
        });
        findViewById(R.id.btnUp).setOnClickListener(v -> goUp());
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { goUp(); }
        });

        list = findViewById(R.id.browseList);
        adapter = new BrowseAdapter(this, server.udn, items, this::onItemClicked, this::onItemLongClicked, this::showFilm);
        layout = new LinearLayoutManager(this);
        list.setLayoutManager(layout);
        list.setAdapter(adapter);
        list.setItemAnimator(null);
        updateTitle();
        loadFolder();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (list != null && list.hasFocus() && !items.isEmpty()
                && (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                (key == KeyEvent.KEYCODE_DPAD_LEFT ? searchButton : sortButton).performClick();
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override protected void onResume() {
        super.onResume();
        if (adapter == null) return;
        adapter.readPins();
        if (folder.loaded()) {
            showRows(restoreFocus != null ? restoreFocus : focusedId(), pendingResume != null || restoreFocus != null);
        }
    }

    private void loadFolder() {
        if (loading) return;
        loading = true;
        searchButton.setEnabled(false);
        sortButton.setEnabled(false);
        status.setOnClickListener(null);
        status.setClickable(false);
        status.setFocusable(false);
        status.setText(R.string.browsing);
        status.setVisibility(View.VISIBLE);
        UpnpClient.browse(server, objectId, 0, 200, this);
    }

    @Override public void onItems(List<DmsItem> result) {
        if (isFinishing() || isDestroyed()) return;
        loading = false;
        folder.load(result, server.baseUrl);
        new RecentStore(this).add(server, new DmsItem(objectId, null, path, null, null, 0, true, null, null));
        searchButton.setEnabled(!result.isEmpty());
        sortButton.setEnabled(!result.isEmpty());
        // Loading may have finished while the user was on the Android TV home screen.
        if (getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) showRows(restoreFocus, true);
    }

    @Override public void onError(String message) {
        if (isFinishing() || isDestroyed()) return;
        loading = false;
        status.setText(R.string.browse_retry);
        status.setVisibility(View.VISIBLE);
        status.setOnClickListener(v -> loadFolder());
        status.setFocusable(true);
        status.requestFocus();
    }

    private void updateTitle() {
        String parent = Ui.parent(path);
        String subtitle = parent.isEmpty() ? getString(R.string.network_drives) : parent;
        String title = Ui.leaf(path);
        if (!query.isEmpty()) {
            subtitle = getString(R.string.browser_search_folder, title);
            title = getString(R.string.browser_search_query, query);
        }
        ((TextView) findViewById(R.id.tvPath)).setText(subtitle);
        ((TextView) findViewById(R.id.folderTitle)).setText(title);
    }

    private void search(String text) {
        String selected = focusedId();
        if (query.isEmpty()) beforeSearch = selected;
        query = text;
        updateTitle();
        showRows(text.isEmpty() && selected == null ? beforeSearch : selected, true);
    }

    private void showFilm(DmsItem item) {
        if (findViewById(R.id.filmInfo).getVisibility() != View.VISIBLE) return;
        Posters.bind(findViewById(R.id.filmPoster), server, item.objectId, item.title, item.posterUrl);
        ((TextView) findViewById(R.id.filmTitle)).setText(item.title);
        String year = MediaDetails.date(item.date) > 0 && item.date.length() >= 4 ? item.date.substring(0, 4) : "";
        String genre = item.genre == null ? "" : item.genre;
        String details = year + (year.isEmpty() || genre.isEmpty() ? "" : " · ") + genre;
        ((TextView) findViewById(R.id.filmDetails)).setText(details.isEmpty() ? Ui.fileInfo(this, item) : details);
    }

    private void showRows(String selected, boolean moveFocus) {
        boolean changed = folder.update(order, query);
        boolean artwork = false;
        for (DmsItem row : items) {
            if (Posters.available(server, row)) { artwork = true; break; }
        }
        findViewById(R.id.filmInfo).setVisibility(artwork ? View.VISIBLE : View.GONE);
        if (changed) {
            // Sorting in a child folder can move the selected row when returning.
            adapter.notifyDataSetChanged();
        } else {
            // Rebind progress after playback without discarding scroll and focus.
            adapter.notifyItemRangeChanged(0, items.size());
            if (!moveFocus) return;
        }
        int folders = 0;
        for (DmsItem item : items) if (item.isFolder) folders++;
        int files = items.size() - folders;
        String counts = folders == 0 ? "" : getResources().getQuantityString(R.plurals.folder_count, folders, folders);
        if (files > 0) counts += (counts.isEmpty() ? "" : " · ")
                + getResources().getQuantityString(R.plurals.file_count, files, files);
        ((TextView) findViewById(R.id.folderCount)).setText(counts);
        TextView hint = findViewById(R.id.browserHint);
        hint.setText(query.isEmpty() ? R.string.browser_help : R.string.browser_search_help);
        hint.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
        status.setText(query.isEmpty() ? R.string.empty_folder : R.string.browser_no_matches);
        status.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        int position = Math.max(0, folder.position(pendingResume != null ? pendingResume : selected));
        if (!items.isEmpty()) layout.scrollToPositionWithOffset(position, 0);
        // Wait until the selected row exists, even when it is on a distant DLNA page.
        OneShotPreDrawListener.add(list, () -> {
            if (isFinishing() || !getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) return;
            restoreFocus = null;
            View row = layout.findViewByPosition(position);
            if (row != null) {
                row.requestFocus();
                if (position < items.size()) showFilm(items.get(position));
            }
            else if (!query.isEmpty() && searchButton.isEnabled()) searchButton.requestFocus();
            else findViewById(R.id.btnUp).requestFocus();
            if (pendingEpisode != null) playNextEpisode(position);
            else if (pendingResume != null) resumeFromHome();
        });
    }

    private String focusedId() {
        if (list == null) return null;
        View row = list.getFocusedChild();
        int position = row == null ? RecyclerView.NO_POSITION : list.getChildAdapterPosition(row);
        return position >= 0 && position < items.size() ? items.get(position).objectId : null;
    }

    private void resumeFromHome() {
        String id = pendingResume;
        pendingResume = null;
        ResumeStore.ResumeEntry progress = new ResumeStore(this).load(server.udn, id);
        DmsItem item = folder.resumeTarget(id, progress);
        if (item == null) Toast.makeText(this, R.string.browser_resume_missing, Toast.LENGTH_LONG).show();
        else playPreferred(item, progress.positionMs);
    }

    private void onItemClicked(DmsItem item) {
        if (item.isFolder) {
            // Descend into folder.
            String newPath = (path == null || path.isEmpty()) ? item.title : path + " / " + item.title;
            Intent intent = new Intent(this, BrowserActivity.class);
            intent.putExtra("server", server);
            intent.putExtra("objectId", item.objectId);
            intent.putExtra("path", newPath);
            startActivity(intent);
        } else {
            playPreferred(item, 0);
        }
    }

    private void playPreferred(DmsItem item, long resumeMs) {
        if (!canPlay(item)) return;
        String preferred = new PlayerPreferences(this).get();
        if (PlayerPreferences.INTERNAL.equals(preferred)) {
            if (resumeMs > 0) play(item, resumeMs);
            else playInternal(item);
            return;
        }
        PlayerResolver.Option option = PlayerResolver.find(this, item, preferred);
        if (option == null || !playExternal(item, option, resumeMs)) {
            Toast.makeText(this, R.string.player_unavailable_hint, Toast.LENGTH_LONG).show();
            choosePlayer(item);
        }
    }

    private boolean canPlay(DmsItem item) {
        if (item.isVideo()) return true;
        Toast.makeText(this, R.string.unsupported_file, Toast.LENGTH_SHORT).show();
        return false;
    }

    private void onItemLongClicked(DmsItem item) {
        if (!item.isFolder) {
            if (canPlay(item)) choosePlayer(item);
            return;
        }
        boolean pinned = adapter.pinned.contains(item.objectId);
        MediaLocation location = new MediaLocation(server, item.objectId,
                path + " / " + item.title, null, pinned);
        if (!new RecentStore(this).togglePin(location)) {
            Toast.makeText(this, R.string.home_pin_limit, Toast.LENGTH_SHORT).show();
            return;
        }
        adapter.readPins();
        int position = items.indexOf(item);
        if (position >= 0) adapter.notifyItemChanged(position);
        Toast.makeText(this, pinned ? R.string.folder_unpinned : R.string.folder_pinned, Toast.LENGTH_SHORT).show();
    }

    private void choosePlayer(DmsItem item) {
        ResumeStore history = new ResumeStore(this);
        boolean watched = history.isWatched(server.udn, item.objectId);
        PlayerPicker.show(this, item, (option, remember) -> {
            if (option.internal()) {
                if (remember) new PlayerPreferences(this).set(option.id);
                playInternal(item);
            } else if (playExternal(item, option, 0)) {
                if (remember) new PlayerPreferences(this).set(option.id);
            } else {
                Toast.makeText(this, R.string.player_unavailable_hint, Toast.LENGTH_LONG).show();
                choosePlayer(item);
            }
        }, watched ? R.string.mark_unwatched : R.string.mark_watched, () -> {
            history.setWatched(server.udn, item.objectId, !watched);
            int position = items.indexOf(item);
            if (position >= 0) adapter.notifyItemChanged(position);
        });
    }

    private void playInternal(DmsItem item) {
        ResumeStore.ResumeEntry entry = new ResumeStore(this).load(server.udn, item.objectId);
        if (entry != null && entry.hasResume()) showResumeDialog(item, entry, ms -> play(item, ms));
        else play(item, 0);
    }

    private boolean playExternal(DmsItem item, PlayerResolver.Option option, long resumeMs) {
        String target = option.component.getPackageName();
        if (!target.equals("net.gtvbox.videoplayer") && !target.equals("net.gtvbox.vimuhd")) {
            return PlayerResolver.launch(this, item, option);
        }
        if (resumeMs > 0) return launchVimu(item, option, resumeMs);
        ResumeStore.ResumeEntry entry = new ResumeStore(this).load(server.udn, item.objectId);
        if (entry != null && entry.hasResume()) {
            showResumeDialog(item, entry, ms -> launchVimu(item, option, ms));
            return true;
        }
        return launchVimu(item, option, 0);
    }

    private boolean launchVimu(DmsItem item, PlayerResolver.Option option, long startMs) {
        Intent intent = PlayerResolver.videoIntent(item).setComponent(option.component)
                .putExtra("forcename", item.title)
                .putExtra("startfrom", (int) Math.min(Integer.MAX_VALUE, startMs));
        pendingVimuItem = item;
        pendingVimuPackage = option.component.getPackageName();
        try {
            startActivityForResult(intent, VIMU_PLAYBACK_REQUEST);
            return true;
        } catch (android.content.ActivityNotFoundException | SecurityException error) {
            pendingVimuItem = null;
            pendingVimuPackage = null;
            Toast.makeText(this, R.string.player_unavailable_hint, Toast.LENGTH_LONG).show();
            return false;
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("query", query);
        state.putString("beforeSearch", beforeSearch);
        state.putString("focus", restoreFocus != null ? restoreFocus : focusedId());
        state.putString("pendingResume", pendingResume);
        state.putSerializable("vimuItem", pendingVimuItem);
        state.putString("vimuPackage", pendingVimuPackage);
        super.onSaveInstanceState(state);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == INTERNAL_PLAYBACK_REQUEST) {
            DmsItem next = offeredEpisode;
            String after = offeredAfter;
            offeredEpisode = null;
            offeredAfter = null;
            if (data == null || server == null || isFinishing() || isDestroyed()) return;
            if (result == RESULT_FIRST_USER) {
                DmsItem failed = (DmsItem) data.getSerializableExtra("item");
                if (failed != null) choosePlayer(failed);
            } else if (result == RESULT_OK && next != null && after != null
                    && after.equals(data.getStringExtra("playNextAfter")) && folder.loaded()
                    && new PlaybackPreferences(this).autoNext()) {
                // The next episode may not match a search for this episode's number.
                if (!query.isEmpty() && folder.position(next.objectId) < 0) {
                    query = "";
                    beforeSearch = null;
                    updateTitle();
                }
                restoreFocus = next.objectId;
                pendingEpisode = next;
                // Activity results normally precede onResume. Launch only after foreground layout.
                if (getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) showRows(restoreFocus, true);
            }
            return;
        }
        if (request != VIMU_PLAYBACK_REQUEST) return;
        DmsItem item = pendingVimuItem;
        String source = pendingVimuPackage;
        pendingVimuItem = null;
        pendingVimuPackage = null;
        if (item == null || server == null || source == null || data == null) return;
        String action = data.getAction();
        if (!"net.gtvbox.videoplayer.result".equals(action) && !(source + ".result").equals(action)) return;

        ResumeStore history = new ResumeStore(this);
        if (result == 1) {
            history.setWatched(server.udn, item.objectId, true);
        } else if (result == 0) {
            long position = data.getIntExtra("position", -1);
            long duration = data.getIntExtra("duration", -1);
            if (position > 1000 && (duration <= 0 || position <= duration)) {
                history.save(server, objectId, path, item, position, duration);
            }
        }
    }

    private void goUp() {
        if (folder.loaded() && !query.isEmpty()) search("");
        else finish();
    }

    private void showResumeDialog(DmsItem item, ResumeStore.ResumeEntry entry, java.util.function.LongConsumer start) {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(R.layout.dialog_resume);
        d.setCanceledOnTouchOutside(false);

        TextView body = d.findViewById(R.id.dialogBody);
        body.setText(item.title);
        ((TextView) d.findViewById(R.id.dialogPosition)).setText(Ui.time(entry.positionMs));
        ProgressBar progress = d.findViewById(R.id.dialogProgress);
        progress.setVisibility(entry.durationMs > 0 ? View.VISIBLE : View.GONE);
        if (entry.durationMs > 0) progress.setProgress((int) Math.min(1000, entry.positionMs * 1000 / entry.durationMs));

        Button btnResume = d.findViewById(R.id.btnResume);
        Button btnStart = d.findViewById(R.id.btnStartOver);

        btnResume.setOnClickListener(v -> {
            d.dismiss();
            start.accept(entry.positionMs);
        });
        btnStart.setOnClickListener(v -> {
            d.dismiss();
            start.accept(0);
        });

        Ui.showDialog(this, d);
        btnResume.requestFocus();
    }

    private void play(DmsItem item, long startMs) {
        Intent intent = new Intent(this, PlayerActivity.class);
        intent.putExtra("server", server);
        intent.putExtra("item", item);
        intent.putExtra("startMs", startMs);
        intent.putExtra("folderId", objectId);
        intent.putExtra("folderPath", path);
        offeredEpisode = new PlaybackPreferences(this).autoNext() ? folder.nextEpisode(item) : null;
        offeredAfter = offeredEpisode == null ? null : item.objectId;
        if (offeredEpisode != null) intent.putExtra("nextTitle", offeredEpisode.title);
        startActivityForResult(intent, INTERNAL_PLAYBACK_REQUEST);
    }

    private void playNextEpisode(int position) {
        DmsItem next = pendingEpisode;
        pendingEpisode = null;
        if (position >= items.size() || items.get(position) != next || !new PlaybackPreferences(this).autoNext()) return;
        ResumeStore.ResumeEntry progress = new ResumeStore(this).load(server.udn, next.objectId);
        boolean resume = progress != null && next.title.equals(progress.title) && progress.hasResume();
        play(next, resume ? progress.positionMs : 0);
    }

    // ---- adapter ----

    private static class BrowseAdapter extends RecyclerView.Adapter<BrowseAdapter.ViewHolder> {
        private final Context ctx;
        private final List<DmsItem> items;
        private final ItemListener listener;
        private final ItemListener longListener, focusListener;
        private final String serverId;
        private final ResumeStore resume;
        private final Set<String> pinned = new HashSet<>();

        void readPins() {
            pinned.clear();
            for (MediaLocation entry : new RecentStore(ctx).load()) {
                if (entry.pinned && serverId.equals(entry.server.udn)) pinned.add(entry.folderId);
            }
        }

        BrowseAdapter(Context ctx, String serverId, List<DmsItem> items, ItemListener listener,
                      ItemListener longListener, ItemListener focusListener) {
            this.ctx = ctx;
            this.serverId = serverId;
            this.resume = new ResumeStore(ctx);
            this.items = items;
            this.listener = listener;
            this.longListener = longListener;
            this.focusListener = focusListener;
            setHasStableIds(true);
        }

        @Override
        public ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(ctx).inflate(R.layout.item_browse, parent, false);
            Ui.focus(v, false);
            ViewHolder holder = new ViewHolder(v);
            View.OnFocusChangeListener animate = v.getOnFocusChangeListener();
            v.setOnFocusChangeListener((row, focused) -> {
                animate.onFocusChange(row, focused);
                holder.title.setSelected(focused);
                int index = holder.getBindingAdapterPosition();
                if (focused && index >= 0 && index < items.size()) focusListener.onItem(items.get(index));
            });
            return holder;
        }

        @Override
        public void onBindViewHolder(ViewHolder h, int pos) {
            DmsItem it = items.get(pos);
            if (h.itemView.hasFocus()) focusListener.onItem(it);
            h.title.setText(it.title);
            h.subtitle.setText(Ui.fileInfo(ctx, it));
            ResumeStore.ResumeEntry progress = it.isFolder ? null : resume.load(serverId, it.objectId);
            boolean resumable = progress != null && progress.hasResume();
            boolean watched = !it.isFolder && resume.isWatched(serverId, it.objectId);
            boolean pin = it.isFolder && pinned.contains(it.objectId);
            h.status.setVisibility(resumable || watched || pin ? View.VISIBLE : View.GONE);
            if (pin) h.status.setText(R.string.home_pinned);
            else if (resumable) h.status.setText(Ui.time(progress.positionMs));
            else if (watched) h.status.setText(R.string.watched);
            boolean showProgress = resumable && progress.durationMs > 0;
            h.progress.setVisibility(showProgress ? View.VISIBLE : View.GONE);
            if (showProgress) h.progress.setProgress((int) Math.min(1000, progress.positionMs * 1000 / progress.durationMs));
            h.icon.setImageResource(it.isFolder ? R.drawable.ic_folder : R.drawable.ic_file);
            h.arrow.setImageResource(it.isFolder ? R.drawable.ic_chevron : R.drawable.ic_play);
            h.itemView.setOnClickListener(v -> listener.onItem(it));
            h.itemView.setOnLongClickListener(v -> {
                longListener.onItem(it);
                return true;
            });
        }

        @Override
        public int getItemCount() { return items.size(); }
        @Override public long getItemId(int position) { return Ui.identity(serverId + ":" + items.get(position).objectId); }

        static class ViewHolder extends RecyclerView.ViewHolder {
            final ImageView icon;
            final TextView title;
            final TextView subtitle;
            final ImageView arrow;
            final TextView status;
            final ProgressBar progress;
            ViewHolder(View v) {
                super(v);
                icon = v.findViewById(R.id.itemIcon);
                title = v.findViewById(R.id.itemTitle);
                subtitle = v.findViewById(R.id.itemSubtitle);
                arrow = v.findViewById(R.id.itemArrow);
                status = v.findViewById(R.id.itemStatus);
                progress = v.findViewById(R.id.itemProgress);
            }
        }
    }

    private interface ItemListener { void onItem(DmsItem item); }
}
