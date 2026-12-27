package ru.tuvio.tools.dlnaclient;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Random access for a thumbnail decoder. Never fall back to streaming the entire movie. */
final class PreviewBytes {
    private static final Pattern RANGE = Pattern.compile("bytes (\\d+)-(\\d+)/(\\d+)", Pattern.CASE_INSENSITIVE);
    private final byte[] block = new byte[256 * 1024];
    private final URL url;
    private long length = -1, start = -1;
    private int count, requests;
    private long deadline;
    private volatile boolean closed;

    PreviewBytes(String url) throws IOException {
        this.url = new URL(url);
        if (!"http".equals(this.url.getProtocol()) && !"https".equals(this.url.getProtocol())) {
            throw new IOException("Not an HTTP stream");
        }
    }

    synchronized void beginFrame() {
        requests = 0;
        deadline = System.nanoTime() + 3_000_000_000L;
    }

    synchronized long size() throws IOException {
        if (length < 0) fetch(0);
        return length;
    }

    synchronized int read(long position, byte[] dest, int offset, int size) throws IOException {
        if (size == 0) return 0;
        if (position < 0 || closed) throw new IOException("Unavailable preview");
        if (length >= 0 && position >= length) return -1;
        if (start < 0 || position < start || position - start >= count) fetch(position);
        int index = (int) (position - start);
        int copied = Math.min(size, count - index);
        System.arraycopy(block, index, dest, offset, copied);
        return copied;
    }

    void close() { closed = true; }

    private void fetch(long from) throws IOException {
        if (closed || ++requests > 24 || System.nanoTime() - deadline >= 0 || from > Long.MAX_VALUE - block.length)
            throw new IOException("Preview read limit");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        try {
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(1500);
            conn.setReadTimeout(1500);
            conn.setRequestProperty("Accept-Encoding", "identity");
            conn.setRequestProperty("Range", "bytes=" + from + "-" + (from + block.length - 1));
            if (conn.getResponseCode() != 206) throw new IOException("Range requests unsupported");
            Matcher range = RANGE.matcher(String.valueOf(conn.getHeaderField("Content-Range")));
            if (!range.matches()) throw new IOException("Invalid range");
            long address = Long.parseLong(range.group(1)), end = Long.parseLong(range.group(2));
            long total = Long.parseLong(range.group(3));
            if (address != from || end < from || end >= total || (length >= 0 && total != length))
                throw new IOException("Unexpected video range");
            int bytes = (int) Math.min(block.length, end - from + 1);
            start = -1;
            try (DataInputStream in = new DataInputStream(conn.getInputStream())) {
                in.readFully(block, 0, bytes);
            }
            length = total;
            start = from;
            count = bytes;
        } catch (NumberFormatException e) {
            throw new IOException("Invalid range", e);
        } finally {
            conn.disconnect();
        }
    }
}
