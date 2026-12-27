package ru.tuvio.tools.dlnaclient;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Only published artwork on this DLNA host is eligible. Never probe guessed paths. */
final class PosterSource {
    private static final Pattern IMAGE = Pattern.compile("\\.(?:jpe?g|png|webp|gif|bmp|heic|avif)$",
            Pattern.CASE_INSENSITIVE);
    private static final String[] SUFFIXES = {"", "-poster", ".poster", "_poster", " poster",
            "-cover", ".cover", "_cover", " cover"};
    private static final String[] GENERIC = {"poster", "folder", "cover"};

    private final String baseUrl;
    private final Map<String, String> byName = new HashMap<>();

    PosterSource(String baseUrl) { this.baseUrl = baseUrl; }

    static boolean allowed(String baseUrl, String url) {
        if (baseUrl == null || url == null) return false;
        try {
            URI base = new URI(baseUrl);
            URI image = new URI(url);
            return http(base) && http(image) && image.getHost().equalsIgnoreCase(base.getHost());
        } catch (URISyntaxException ignored) {
            return false;
        }
    }

    private static boolean http(URI uri) {
        return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                && uri.getHost() != null && uri.getUserInfo() == null
                && uri.getPort() != 0 && uri.getPort() <= 65535;
    }

    static boolean image(String mimeType, String address) {
        String type = mimeType == null ? "" : mimeType.toLowerCase(Locale.ROOT);
        if (type.startsWith("image/") || type.startsWith("object.item.imageitem")) return true;
        if (type.startsWith("video/") || type.startsWith("object.item.videoitem")
                || type.startsWith("audio/") || type.startsWith("text/")) return false;
        return address != null && IMAGE.matcher(address.split("[?#]", 2)[0]).find();
    }

    void add(DmsItem item) {
        if (baseUrl != null && !allowed(baseUrl, item.url)) return;
        String name = IMAGE.matcher(item.title.trim().toLowerCase(Locale.ROOT)).replaceFirst("");
        if (!name.isEmpty()) byName.putIfAbsent(name, item.url);
    }

    void attach(DmsItem video, boolean onlyVideo) {
        if (video.posterUrl != null || byName.isEmpty()) return;
        String name = MediaDetails.stem(video.title.trim());
        for (String suffix : SUFFIXES) {
            if (select(video, name + suffix)) return;
        }
        if (onlyVideo) {
            for (String key : GENERIC) if (select(video, key)) return;
        }
    }

    private boolean select(DmsItem video, String key) {
        String candidate = byName.get(key);
        if (candidate == null || (baseUrl == null && !allowed(video.url, candidate))) return false;
        video.posterUrl = candidate;
        return true;
    }
}
