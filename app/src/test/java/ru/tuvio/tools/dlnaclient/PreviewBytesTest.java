package ru.tuvio.tools.dlnaclient;

import org.junit.Test;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class PreviewBytesTest {
    private static String partial(String range, String data) {
        return "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes " + range
                + "\r\nContent-Length: " + data.length() + "\r\nConnection: close\r\n\r\n" + data;
    }

    private PreviewBytes open(TestHttpServer http) throws IOException {
        PreviewBytes reader = new PreviewBytes("http://127.0.0.1:" + http.port() + "/test.mp4");
        reader.beginFrame();
        return reader;
    }

    @Test public void reusesOneRangeAndReadsTailOfLargeVideo() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        try (TestHttpServer http = new TestHttpServer((range, body) -> {
            hits.incrementAndGet();
            if (range.startsWith("bytes=0-")) return partial("0-3/5000000000", "head");
            return partial("4999999996-4999999999/5000000000", "tail");
        })) {
            PreviewBytes reader = open(http);
            assertEquals(5_000_000_000L, reader.size());
            byte[] data = new byte[8];
            assertEquals(2, reader.read(2, data, 0, 2));
            assertEquals(2, reader.read(0, data, 2, 2));
            assertEquals(1, hits.get());
            assertEquals(4, reader.read(4_999_999_996L, data, 4, 4));
            assertEquals("adhetail", new String(data, StandardCharsets.US_ASCII));
            assertEquals(-1, reader.read(5_000_000_000L, data, 0, 1));
            assertEquals(0, reader.read(0, data, 0, 0));
            assertEquals(2, hits.get());
            reader.close();
            assertThrows(IOException.class, () -> reader.read(0, data, 0, 1));
        }
    }

    @Test public void refusesFullStreamsAndWrongOffsets() throws Exception {
        try (TestHttpServer http = new TestHttpServer(body -> "entire movie")) {
            assertThrows(IOException.class, () -> open(http).size());
        }
        try (TestHttpServer http = new TestHttpServer((range, body) -> partial("20-23/50", "data"))) {
            assertThrows(IOException.class, () -> open(http).size());
        }
        assertThrows(IOException.class, () -> new PreviewBytes("file:///data/movie.mp4"));
    }
}
