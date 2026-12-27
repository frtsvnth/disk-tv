package ru.tuvio.tools.dlnaclient;

import java.io.InputStreamReader;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** One SSDP search. Two readers keep slow devices from delaying the others or blocking UDP. */
final class DiscoveryDescriptions implements AutoCloseable {
    private static final int MAX_LOCATIONS = 64;
    private static final int MAX_DESCRIPTION_CHARS = 1024 * 1024;
    private final ExecutorService readers = Executors.newFixedThreadPool(2,
            runnable -> new Thread(runnable, "dlna-description"));
    private final Set<String> locations = new HashSet<>();
    private final Set<HttpURLConnection> connections = new HashSet<>();
    private final Map<String, Server> found = new LinkedHashMap<>();
    private Consumer<Server> publish;

    DiscoveryDescriptions(Consumer<Server> publish) {
        this.publish = publish;
    }

    // Only the UDP receiver adds work. Cap the queue as well as the number of readers.
    void accept(String response) {
        if (locations.size() >= MAX_LOCATIONS) return;
        for (String line : response.split("\\r?\\n")) {
            int colon = line.indexOf(':');
            if (colon < 1 || !line.substring(0, colon).trim().equalsIgnoreCase("location")) continue;
            String location = line.substring(colon + 1).trim();
            if (location.isEmpty() || !locations.add(location)) return;
            readers.execute(() -> fetch(location));
            return;
        }
    }

    private void fetch(String location) {
        try {
            URL url = new URL(location);
            if (!"http".equals(url.getProtocol()) && !"https".equals(url.getProtocol())) return;
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            synchronized (this) {
                if (publish == null) return;
                connections.add(connection);
            }
            try {
                connection.setConnectTimeout(3000);
                connection.setReadTimeout(3000);
                StringBuilder body = new StringBuilder();
                try (Reader reader = new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8)) {
                    char[] buffer = new char[8192];
                    for (int n; (n = reader.read(buffer)) != -1;) {
                        if (Thread.currentThread().isInterrupted() || body.length() + n > MAX_DESCRIPTION_CHARS) return;
                        body.append(buffer, 0, n);
                    }
                }
                Server server = UpnpXml.description(location, body.toString());
                synchronized (this) {
                    if (publish != null && server != null && found.putIfAbsent(server.udn, server) == null)
                        publish.accept(server);
                }
            } finally {
                synchronized (this) { connections.remove(connection); }
                connection.disconnect();
            }
        } catch (Exception ignored) {
            // An offline or incompatible device should not fail the whole scan.
        }
    }

    List<Server> finish() throws InterruptedException {
        readers.shutdown();
        // One grace period for all outstanding requests, including late SSDP responses.
        readers.awaitTermination(3, TimeUnit.SECONDS);
        synchronized (this) {
            publish = null;
            return new ArrayList<>(found.values());
        }
    }

    @Override public void close() {
        List<HttpURLConnection> pending;
        synchronized (this) {
            publish = null;
            pending = new ArrayList<>(connections);
        }
        readers.shutdownNow();
        for (HttpURLConnection connection : pending) connection.disconnect();
    }
}
