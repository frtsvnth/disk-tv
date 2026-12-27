package ru.tuvio.tools.dlnaclient;

import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.OneShotPreDrawListener;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** History is usable right away, even while the local network is being scanned. */
public class MainActivity extends AppCompatActivity implements Discovery.Callback {
    private final Map<String, Server> servers = new LinkedHashMap<>();
    private AppUpdates updates;
    private Discovery discovery;
    private RecentStore folders;
    private ResumeStore history;
    private HomeRow<Server> drives;
    private HomeRow<MediaLocation> recent;
    private HomeRow<ResumeStore.ContinueItem> movies;
    private RecyclerView serversList, recentList, continueList;
    private TextView networkStatus, refresh;
    private View emptyServers;
    private boolean searching, failed, showRecents, initialFocus = true;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        updates = new AppUpdates(this);
        discovery = new Discovery(this, this);
        history = new ResumeStore(this);
        folders = new RecentStore(this);

        serversList = findViewById(R.id.serversList);
        recentList = findViewById(R.id.recentList);
        continueList = findViewById(R.id.continueList);
        networkStatus = findViewById(R.id.networkStatus);
        emptyServers = findViewById(R.id.emptyServers);
        emptyServers.setClipToOutline(true);
        emptyServers.setOnClickListener(v -> startDiscovery());
        refresh = findViewById(R.id.btnRefresh);
        refresh.setOnClickListener(v -> startDiscovery());
        findViewById(R.id.btnSettings).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));

        drives = new HomeRow<>(serversList, R.layout.item_server, true, s -> Ui.identity(s.udn), this::bindDrive);
        recent = new HomeRow<>(recentList, R.layout.item_recent, false, MediaLocation::stableId, this::bindFolder);
        movies = new HomeRow<>(continueList, R.layout.item_continue, true, m -> m.location.stableId(), this::bindMovie);
        startDiscovery();
        MigrationData.importOnStart(this, () -> {
            if (isFinishing() || isDestroyed()) return;
            loadLibrary();
            Toast.makeText(this, R.string.migration_ready, Toast.LENGTH_SHORT).show();
        });
    }

    @Override protected void onResume() {
        super.onResume();
        loadLibrary();
        updates.check(false);
    }

    @Override protected void onDestroy() {
        discovery.stop();
        super.onDestroy();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        // An asynchronous result should never steal focus from someone using the remote.
        if (event.getAction() == KeyEvent.ACTION_DOWN) initialFocus = false;
        return super.dispatchKeyEvent(event);
    }

    private void startDiscovery() {
        if (searching) return;
        searching = true;
        failed = false;
        showDrives();
        discovery.start();
    }

    @Override public void onServerFound(Server server) {
        servers.put(server.udn, server);
        showDrives();
    }

    @Override public void onServers(List<Server> result) {
        searching = false;
        servers.clear();
        for (Server server : result) servers.put(server.udn, server);
        showDrives();
    }

    @Override public void onError(String message) {
        searching = false;
        failed = true;
        showDrives();
    }

    private boolean connected() {
        ConnectivityManager manager = getSystemService(ConnectivityManager.class);
        if (manager == null) return true;
        // A DLNA network does not need Internet access.
        for (android.net.Network network : manager.getAllNetworks()) {
            NetworkCapabilities caps = manager.getNetworkCapabilities(network);
            if (caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) return true;
        }
        return false;
    }

    private void showDrives() {
        boolean empty = servers.isEmpty();
        boolean featured = movies.getItemCount() == 0;
        boolean retry = empty && !searching;
        boolean lostFocus = (empty && serversList.hasFocus()) || (!retry && emptyServers.hasFocus());
        refresh.setText(searching ? R.string.search_short : R.string.refresh);
        refresh.setClickable(!searching);
        refresh.setAlpha(searching ? 0.78f : 1f);
        networkStatus.setText(failed ? getString(R.string.home_network_error)
                : empty ? "" : getResources().getQuantityString(R.plurals.server_count, servers.size(), servers.size()));
        int height = getResources().getDimensionPixelSize(featured ? R.dimen.home_servers_height : R.dimen.home_recent_height);
        setHeight(serversList, height);
        setHeight(emptyServers, featured ? height - Ui.dp(this, 12) : Ui.dp(this, retry ? 126 : 84));
        drives.submit(new ArrayList<>(servers.values()), featured ? R.layout.item_drive_featured : R.layout.item_server);
        serversList.setVisibility(empty ? View.GONE : View.VISIBLE);
        emptyServers.setVisibility(empty ? View.VISIBLE : View.GONE);
        emptyServers.setFocusable(retry);
        emptyServers.setClickable(retry);
        if (empty) {
            boolean offline = retry && !connected();
            findViewById(R.id.emptyLandscape).setVisibility(featured ? View.VISIBLE : View.GONE);
            ((TextView) findViewById(R.id.emptyTitle)).setText(searching ? R.string.home_search
                    : offline ? R.string.home_no_network : R.string.home_no_drives);
            ((TextView) findViewById(R.id.emptyDetail)).setText(searching ? R.string.home_search_tip
                    : offline ? R.string.home_no_network_tip : R.string.home_no_drives_tip);
            findViewById(R.id.emptyAction).setVisibility(retry ? View.VISIBLE : View.GONE);
        }
        boolean hasFolders = recent.getItemCount() > 0;
        boolean showHint = !hasFolders && !empty && showRecents;
        findViewById(R.id.recentHeading).setVisibility(hasFolders || showHint ? View.VISIBLE : View.GONE);
        findViewById(R.id.emptyRecent).setVisibility(showHint ? View.VISIBLE : View.GONE);
        if (lostFocus) refresh.requestFocus();
        if (initialFocus && (!empty || retry || !featured || hasFolders)) {
            OneShotPreDrawListener.add(findViewById(R.id.homeScroll), () -> {
                if (!initialFocus || isFinishing() || isDestroyed()) return;
                initialFocus = !focusContent();
            });
        }
    }

    private static void setHeight(View view, int height) {
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params.height == height) return;
        params.height = height;
        view.setLayoutParams(params);
    }

    private boolean focusContent() {
        if (movies.getItemCount() > 0) return continueList.requestFocus();
        if (!servers.isEmpty()) return serversList.requestFocus();
        if (recent.getItemCount() > 0) return recentList.requestFocus();
        return emptyServers.requestFocus();
    }

    private void loadLibrary() {
        boolean hadMovieFocus = continueList.hasFocus();
        boolean hadFolderFocus = recentList.hasFocus();
        PlaybackPreferences preferences = new PlaybackPreferences(this);
        movies.submit(preferences.bool("show_progress", true) ? history.inProgress() : Collections.emptyList());
        showRecents = preferences.bool("show_recent", true);
        List<MediaLocation> entries = folders.load();
        if (!showRecents) entries.removeIf(r -> !r.pinned);
        recent.submit(entries);
        boolean hasMovies = movies.getItemCount() > 0;
        boolean hasPins = !entries.isEmpty() && entries.get(0).pinned;
        findViewById(R.id.continueHeading).setVisibility(hasMovies ? View.VISIBLE : View.GONE);
        continueList.setVisibility(hasMovies ? View.VISIBLE : View.GONE);
        recentList.setVisibility(entries.isEmpty() ? View.GONE : View.VISIBLE);
        ((TextView) findViewById(R.id.recentTitle)).setText(hasPins ? R.string.home_folders : R.string.recent_folders);
        findViewById(R.id.recentHint).setVisibility(entries.isEmpty() ? View.GONE : View.VISIBLE);
        showDrives();
        if ((hadMovieFocus && !hasMovies) || (hadFolderFocus && entries.isEmpty())) {
            OneShotPreDrawListener.add(findViewById(R.id.homeScroll), () -> {
                if (!focusContent()) refresh.requestFocus();
            });
        }
    }

    private void open(Server saved, String folderId, String path, String videoId) {
        Intent intent = folderIntent(saved, folderId, path);
        if (videoId != null) intent.putExtra("resumeObjectId", videoId);
        startActivity(intent);
    }

    private Intent folderIntent(Server saved, String folderId, String path) {
        Server resolved = servers.getOrDefault(saved.udn, saved);
        return new Intent(this, BrowserActivity.class)
                .putExtra("server", resolved).putExtra("objectId", folderId).putExtra("path", path);
    }

    private void bindDrive(View card, Server server, int position, boolean single) {
        ((TextView) card.findViewById(R.id.serverName)).setText(server.friendlyName);
        ((TextView) card.findViewById(R.id.serverAddress)).setText(getString(R.string.home_address, server.address, server.port));
        View hint = card.findViewById(R.id.serverHint);
        if (hint != null) hint.setVisibility(single ? View.VISIBLE : View.GONE);
        ImageView art = card.findViewById(R.id.landscape);
        if (art != null) setArt(art, position, single ? 488 : 350);
        card.setOnClickListener(v -> open(server, "0", server.friendlyName, null));
    }

    private void bindFolder(View card, MediaLocation folder, int position, boolean single) {
        String title = Ui.leaf(folder.title);
        ((TextView) card.findViewById(R.id.itemTitle)).setText(title);
        String parent = Ui.parent(folder.title);
        ((TextView) card.findViewById(R.id.itemSubtitle)).setText(parent.isEmpty() ? folder.server.friendlyName : parent);
        ImageView icon = card.findViewById(R.id.itemIcon);
        icon.setImageResource(folder.pinned ? R.drawable.ic_pin_home : R.drawable.ic_folder);
        icon.setContentDescription(folder.pinned ? getString(R.string.home_pinned) : null);
        card.setOnClickListener(v -> open(folder.server, folder.folderId, folder.title, null));
        card.setOnLongClickListener(v -> {
            String[] actions = {getString(folder.pinned ? R.string.home_unpin : R.string.home_pin),
                    getString(R.string.home_remove)};
            showActions(title, actions, which -> {
                if (which == 1) folders.remove(folder);
                else if (!folders.togglePin(folder)) {
                    Toast.makeText(this, R.string.home_pin_limit, Toast.LENGTH_SHORT).show();
                    return;
                }
                loadLibrary();
                if (which == 0) recent.focusItem(recentList, folder.stableId());
            });
            return true;
        });
    }

    private void bindMovie(View card, ResumeStore.ContinueItem movie, int position, boolean single) {
        MediaLocation location = movie.location;
        ResumeStore.ResumeEntry progress = movie.progress;
        setArt(card.findViewById(R.id.landscape), position, 360);
        Posters.bind(card.findViewById(R.id.homePoster), location.server, location.videoId,
                progress.title, progress.posterUrl);
        ((TextView) card.findViewById(R.id.itemTitle)).setText(progress.title);
        String time = Ui.time(progress.positionMs);
        boolean known = progress.durationMs > 0;
        ((TextView) card.findViewById(R.id.itemSubtitle)).setText(known
                ? getString(R.string.home_time, time, Ui.time(progress.durationMs))
                : getString(R.string.progress_at, time));
        ProgressBar bar = card.findViewById(R.id.itemProgress);
        bar.setVisibility(known ? View.VISIBLE : View.INVISIBLE);
        if (known) bar.setProgress((int) (progress.positionMs * 1000.0 / progress.durationMs));
        card.setOnClickListener(v -> open(location.server, location.folderId, location.title, location.videoId));
        card.setOnLongClickListener(v -> {
            String[] actions = {getString(R.string.home_open_folder), getString(R.string.home_hide),
                    getString(R.string.mark_watched)};
            showActions(progress.title, actions, which -> {
                if (which == 0) {
                    startActivity(folderIntent(location.server, location.folderId, location.title)
                            .putExtra("focusObjectId", location.videoId));
                    return;
                }
                if (which == 1) history.hide(location);
                else history.setWatched(location.server.udn, location.videoId, true);
                loadLibrary();
            });
            return true;
        });
    }

    private void setArt(ImageView art, int position, int width) {
        art.setImageResource(position % 2 == 0 ? R.drawable.lake : R.drawable.dunes);
        art.getLayoutParams().width = Ui.dp(this, width);
        art.requestLayout();
    }

    private void showActions(String title, String[] actions, java.util.function.IntConsumer listener) {
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title)
                .setItems(actions, (d, index) -> listener.accept(index)).show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(R.drawable.dialog_bg);
            int width = Math.min(Ui.dp(this, 480), getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 96));
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }
}
