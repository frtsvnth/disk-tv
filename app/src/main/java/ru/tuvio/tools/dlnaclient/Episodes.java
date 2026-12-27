package ru.tuvio.tools.dlnaclient;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only an unambiguous consecutive episode from the same directory may autoplay. */
final class Episodes {
    private static final int NO_SEASON = -1;
    private static final int BARE_NUMBER = -2;
    private static final Pattern EXTENSION = Pattern.compile("\\.(?:mkv|mp4|avi|mov|ts|m2ts|webm|m4v|mpg|mpeg)$");
    private static final Pattern MARKER = Pattern.compile(
            "(?<![\\p{L}\\p{N}])(?:s([0-9]{1,2})[ ._-]*e|([0-9]{1,2})[xх]|(?:серия|episode|ep)[ ._№#-]*)"
                    + "([0-9]{1,3})(?![\\p{L}\\p{N}])");
    private static final Pattern RANGE = Pattern.compile(
            "\\s*[-–—+&/,._]\\s*e?[0-9]{1,3}(?![\\p{L}\\p{N}])");
    // Bare numbers must be at the beginning. Avoid years, dates and titles like "Film 2".
    private static final Pattern NUMBERED = Pattern.compile("([0-9]{2,3})(?:\\s*[-–—.]\\s+\\p{L}.*)?");
    private static final Pattern SEPARATORS = Pattern.compile("[\\s._–—-]+");

    private final String series;
    private final int season, episode;

    private Episodes(String series, int season, int episode) {
        this.series = series;
        this.season = season;
        this.episode = episode;
    }

    static DmsItem next(List<DmsItem> items, DmsItem current) {
        if (items == null || items.isEmpty()) return null;
        Episodes from = parse(current);
        if (from == null) return null;
        DmsItem result = null;
        boolean foundCurrent = false;
        for (DmsItem item : items) {
            if (item == null || !Objects.equals(current.parentId, item.parentId)) continue;
            Episodes candidate = item == current ? from : parse(item);
            if (candidate == null || candidate.season != from.season || !candidate.series.equals(from.series)) continue;
            if (candidate.episode == from.episode) {
                if (foundCurrent || !current.objectId.equals(item.objectId) || !current.title.equals(item.title)) return null;
                foundCurrent = true;
            } else if (candidate.episode == from.episode + 1) {
                if (result != null || current.objectId.equals(item.objectId)) return null;
                if (current.album != null && !current.album.isEmpty() && item.album != null
                        && !item.album.isEmpty() && !current.album.equalsIgnoreCase(item.album)) return null;
                result = item;
            }
        }
        return foundCurrent ? result : null;
    }

    private static Episodes parse(DmsItem item) {
        if (item == null || item.objectId == null || item.objectId.isEmpty() || item.title == null
                || !item.isVideo()) return null;
        String name = EXTENSION.matcher(item.title.trim().toLowerCase(Locale.ROOT)).replaceFirst("");
        Matcher marker = MARKER.matcher(name);
        if (marker.find()) {
            String prefix = SEPARATORS.matcher(name.substring(0, marker.start())).replaceAll(" ").trim();
            String number = marker.group(1) != null ? marker.group(1) : marker.group(2);
            int season = number == null ? NO_SEASON : Integer.parseInt(number);
            int episode = Integer.parseInt(marker.group(3));
            if (episode == 0 || RANGE.matcher(name).region(marker.end(), name.length()).lookingAt() || marker.find()) {
                return null;
            }
            return new Episodes(prefix, season, episode);
        }
        Matcher numbered = NUMBERED.matcher(name);
        if (!numbered.matches()) return null;
        int episode = Integer.parseInt(numbered.group(1));
        return episode > 0 ? new Episodes("", BARE_NUMBER, episode) : null;
    }
}
