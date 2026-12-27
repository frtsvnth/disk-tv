package ru.tuvio.tools.dlnaclient;

import java.io.Serializable;
import java.util.Locale;
import java.util.regex.Pattern;

/** Single browse item: a folder or a file exposed by a DLNA MediaServer. */
public class DmsItem implements Serializable {
    private static final long serialVersionUID = 1L;
    public final String objectId;
    public final String parentId;
    public final String title;
    public final String mimeType;
    public final String url;          // http://... for playable items, null for folders
    public String posterUrl;          // Optional local artwork, resolved from the server listing.
    public final long size;
    public final boolean isFolder;
    public final String album;
    public final String artist;
    public final long durationMs;
    public final String date, genre, description;
    public final java.util.List<Subtitle> subtitles = new java.util.ArrayList<>();
    public static final class Subtitle implements Serializable {
        private static final long serialVersionUID = 1L;
        public final String url, mime, language, label;
        public Subtitle(String url, String mime, String language, String label) {
            this.url=url; this.mime=mime; this.language=language; this.label=label;
        }
    }

    public DmsItem(String objectId, String parentId, String title, String mimeType,
                   String url, long size, boolean isFolder, String album, String artist) {
        this(objectId,parentId,title,mimeType,url,size,isFolder,album,artist,0,"","","");
    }
    public DmsItem(String objectId, String parentId, String title, String mimeType,
                   String url, long size, boolean isFolder, String album, String artist,
                   long durationMs, String date, String genre, String description) {
        this.durationMs=durationMs; this.date=date; this.genre=genre; this.description=description;
        this.objectId = objectId;
        this.parentId = parentId;
        this.title = title;
        this.mimeType = mimeType;
        this.url = url;
        this.size = size;
        this.isFolder = isFolder;
        this.album = album;
        this.artist = artist;
    }

    private static final Pattern VIDEO = Pattern.compile("\\.(?:mp4|mkv|avi|mov|ts|m2ts|webm|m4v|mpg|mpeg)$",
            Pattern.CASE_INSENSITIVE);

    boolean isVideo() {
        if (isFolder || url == null || url.trim().isEmpty()) return false;
        String mime = mimeType == null ? "" : mimeType.trim().toLowerCase(Locale.ROOT);
        if (mime.startsWith("video/") || mime.startsWith("object.item.videoitem")) return true;
        if (mime.startsWith("audio/") || mime.startsWith("object.item.audioitem")
                || mime.startsWith("text/") || PosterSource.image(mime, url)
                || MediaDetails.subtitleMime(mime, url) != null) return false;
        return (title != null && VIDEO.matcher(title).find()) || VIDEO.matcher(url.split("[?#]", 2)[0]).find();
    }

    @Override
    public String toString() {
        return title;
    }
}
