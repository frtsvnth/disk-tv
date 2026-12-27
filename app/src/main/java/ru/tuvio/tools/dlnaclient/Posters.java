package ru.tuvio.tools.dlnaclient;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Artwork is fetched only from the media server. Captured frames never leave memory. */
final class Posters {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ThreadPoolExecutor LOAD = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(12), new ThreadPoolExecutor.DiscardOldestPolicy());
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(6 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getAllocationByteCount(); }
    };
    private static final int LIMIT = 4 * 1024 * 1024;

    private static String frameKey(Server server, String id, String title) {
        return server.udn + "\n" + id + "\n" + title;
    }

    static boolean available(Server server, DmsItem item) {
        return item.posterUrl != null || CACHE.get(frameKey(server, item.objectId, item.title)) != null;
    }

    static void bind(ImageView view, Server server, String id, String title, String url) {
        String key = frameKey(server, id, title);
        boolean remote = PosterSource.allowed(server.baseUrl, url);
        String tag = remote ? key + "\n" + url : key;
        view.setTag(tag);
        Bitmap art = remote ? CACHE.get(tag) : null;
        show(view, art != null ? art : CACHE.get(key));
        if (!remote || art != null) return;
        // Don't open a connection for every intermediate row while scrolling with the D-pad.
        WeakReference<ImageView> target = new WeakReference<>(view);
        MAIN.postDelayed(() -> {
            ImageView image = target.get();
            if (image == null || !image.isAttachedToWindow() || image.getTag() != tag) return;
            LOAD.execute(() -> {
                Bitmap result = CACHE.get(tag);
                if (result == null) {
                    try {
                        result = download(url);
                    } catch (IOException | RuntimeException | OutOfMemoryError ignored) { return; }
                    if (result == null) return;
                    CACHE.put(tag, result);
                }
                Bitmap bitmap = result;
                MAIN.post(() -> {
                    ImageView dest = target.get();
                    if (dest != null && dest.getTag() == tag) show(dest, bitmap);
                });
            });
        }, 120);
    }

    private static void show(ImageView view, Bitmap bitmap) {
        view.setImageBitmap(bitmap);
        view.setVisibility(bitmap != null ? View.VISIBLE : View.INVISIBLE);
        view.setClipToOutline(true);
    }

    private static Bitmap download(String url) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        byte[] data;
        try {
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(2500);
            conn.setReadTimeout(3500);
            if (conn.getResponseCode() != 200 || conn.getContentLengthLong() > LIMIT) return null;
            try (InputStream stream = conn.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[16384];
                for (int n; (n = stream.read(buffer)) != -1;) {
                    if (out.size() + n > LIMIT) return null;
                    out.write(buffer, 0, n);
                }
                data = out.toByteArray();
            }
        } finally {
            conn.disconnect();
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, opts);
        if (opts.outWidth <= 0 || opts.outHeight <= 0 || (long) opts.outWidth * opts.outHeight > 48_000_000L)
            return null;
        opts.inJustDecodeBounds = false;
        opts.inSampleSize = 1;
        while (Math.max(opts.outWidth, opts.outHeight) / opts.inSampleSize > 768) opts.inSampleSize *= 2;
        return BitmapFactory.decodeByteArray(data, 0, data.length, opts);
    }

    static void capture(View surface, Server server, DmsItem item) {
        if (!(surface instanceof SurfaceView) || surface.getHeight() == 0 || surface.getWidth() == 0) return;
        String key = frameKey(server, item.objectId, item.title);
        if (CACHE.get(key) != null || (item.posterUrl != null && CACHE.get(key + "\n" + item.posterUrl) != null)) return;
        int height = Math.min(300, Math.max(1, Math.round(384f * surface.getHeight() / surface.getWidth())));
        try {
            Bitmap frame = Bitmap.createBitmap(384, height, Bitmap.Config.ARGB_8888);
            PixelCopy.request((SurfaceView) surface, frame, result -> {
                if (result != PixelCopy.SUCCESS) return;
                // Avoid keeping a black intro frame as the thumbnail.
                for (int y = height / 5; y < height; y += 12) {
                    for (int x = 20; x < 384; x += 16) {
                        int color = frame.getPixel(x, y);
                        if (Color.red(color) + Color.green(color) + Color.blue(color) > 160) {
                            CACHE.put(key, frame);
                            return;
                        }
                    }
                }
            }, MAIN);
        } catch (IllegalArgumentException | IllegalStateException ignored) {
            // The video surface may have gone away when switching activities.
        }
    }
}
