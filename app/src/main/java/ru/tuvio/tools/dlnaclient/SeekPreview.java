package ru.tuvio.tools.dlnaclient;

import android.graphics.Bitmap;
import android.media.MediaDataSource;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Coalesces key repeats into one in-flight decode and the latest target, off the UI thread. */
final class SeekPreview {
    private static final ExecutorService DECODER = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ImageView view;
    private final String url;
    private final LruCache<Long, Bitmap> frames = new LruCache<>(10);
    private long wanted = -1, displayed = -1;
    private boolean running, failed, stopped;
    private MediaMetadataRetriever retriever;
    private volatile PreviewBytes bytes;
    private final Runnable idle = () -> DECODER.execute(this::release);

    SeekPreview(ImageView view, String url) {
        this.view = view;
        this.url = url;
    }

    void show(long ms) {
        if (stopped || failed) return;
        main.removeCallbacks(idle);
        wanted = Math.max(0, ms / 1000);
        Bitmap frame = frames.get(wanted);
        if (frame != null) display(frame, wanted);
        else {
            if (displayed >= 0 && Math.abs(displayed - wanted) > 5) clear();
            if (!running) request();
        }
    }

    private void request() {
        long target = wanted;
        running = true;
        DECODER.execute(() -> {
            Bitmap frame = decode(target);
            main.post(() -> {
                running = false;
                if (stopped) return;
                if (frame == null) {
                    failed = true;
                    clear();
                    return;
                }
                frames.put(target, frame);
                if (wanted < 0) return;
                if (target == wanted) display(frame, target);
                else if (frames.get(wanted) == null) {
                    if (Math.abs(wanted - target) <= 5 && displayed < 0) display(frame, target);
                    request();
                }
            });
        });
    }

    private Bitmap decode(long second) {
        try {
            if (retriever == null) {
                PreviewBytes input = new PreviewBytes(url);
                bytes = input;
                input.beginFrame();
                retriever = new MediaMetadataRetriever();
                retriever.setDataSource(new MediaDataSource() {
                    @Override public int readAt(long at, byte[] data, int offset, int size) throws IOException {
                        return input.read(at, data, offset, size);
                    }
                    @Override public long getSize() throws IOException { return input.size(); }
                    @Override public void close() { input.close(); }
                });
            }
            bytes.beginFrame();
            int option = MediaMetadataRetriever.OPTION_CLOSEST_SYNC;
            Bitmap image;
            if (Build.VERSION.SDK_INT >= 27) {
                image = retriever.getScaledFrameAtTime(second * 1_000_000, option, 352, 198);
            } else {
                // Android 8.0 can only decode the original size. Avoid large 4K allocations.
                int w = Integer.parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                int h = Integer.parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                if (w <= 0 || h <= 0 || (long) w * h > 1920 * 1080) throw new IOException("Large preview");
                Bitmap full = retriever.getFrameAtTime(second * 1_000_000, option);
                if (full == null) throw new IOException("No video frame");
                float scale = Math.min(352f / full.getWidth(), 198f / full.getHeight());
                image = Bitmap.createScaledBitmap(full, Math.round(full.getWidth() * scale),
                        Math.round(full.getHeight() * scale), true);
                if (image != full) full.recycle();
            }
            if (image != null) return image;
        } catch (Exception | OutOfMemoryError ignored) {
            // Missing range support, codec limits or slow NAS: seeking still works with the time label.
        }
        release();
        return null;
    }

    private void display(Bitmap frame, long second) {
        displayed = second;
        view.setImageBitmap(frame);
        view.setVisibility(View.VISIBLE);
    }

    private void clear() {
        displayed = -1;
        view.setImageDrawable(null);
        view.setVisibility(View.GONE);
    }

    void hide() {
        wanted = -1;
        clear();
        main.removeCallbacks(idle);
        if (!stopped && (running || bytes != null)) main.postDelayed(idle, 3000);
    }

    void stop() {
        stopped = true;
        hide();
        frames.evictAll();
        PreviewBytes input = bytes;
        if (input != null) input.close();
        DECODER.execute(this::release);
    }

    private void release() {
        try {
            if (retriever != null) retriever.release();
        } catch (Exception ignored) {}
        retriever = null;
        bytes = null;
    }
}
