package ru.tuvio.tools.dlnaclient;

import org.junit.Test;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

public class PosterSourceTest {
    private static final String BASE = "http://nas:8200/upnp/desc.xml";

    private static DmsItem browse(String body) throws Exception {
        return UpnpXml.browse(UpnpTest.soap(UpnpTest.didl(body), 1, 1), BASE).items.get(0);
    }

    private static DmsItem item(String name, String type, String url) {
        return new DmsItem(name, "root", name, type, url, 0, false, null, null);
    }

    @Test public void restrictsAbsolutePosterUrlsToTheMediaServersHost() {
        assertTrue(PosterSource.allowed(BASE, "https://NAS:8443/art?id=1"));
        assertTrue(PosterSource.allowed("http://[::1]:8200/", "http://[::1]/art"));
        for (String invalid : Arrays.asList(null, "cover.jpg", "file:///cover.jpg", "ftp://nas/test",
                "//other/cover.jpg", "https://nas.example.org/cover", "http://nas@other/cover",
                "http://user@nas/cover", "http://nas:99999/cover", "http://[bad", "http://nas/%")) {
            assertFalse(invalid, PosterSource.allowed(BASE, invalid));
        }
    }

    @Test public void localAlbumArtBeatsAlternateResourceAndMatchingSidecar() throws Exception {
        DmsItem movie = browse("<item id='1'><t:title>Film.mkv</t:title>"
                + "<c:albumArtURI>//other/remote.jpg</c:albumArtURI>"
                + "<c:albumArtURI>../art/Film Poster.jpg?x=1&amp;y=2</c:albumArtURI>"
                + "<res protocolInfo='http-get:*:video/mp4:*'>/video</res>"
                + "<res protocolInfo='http-get:*:image/jpeg:*'>/thumb</res></item>");
        MediaDetails.attachSidecars(Arrays.asList(movie, item("Film.jpg", "image/jpeg", "http://nas/image")), BASE);
        assertEquals("http://nas:8200/video", movie.url);
        assertEquals("http://nas:8200/art/Film%20Poster.jpg?x=1&y=2", movie.posterUrl);

        DmsItem folder = browse("<container id='2'><c:albumArtURI>folder.jpg</c:albumArtURI></container>");
        assertEquals("http://nas:8200/upnp/folder.jpg", folder.posterUrl);
        assertFalse(folder.isVideo());
    }

    @Test public void brokenLinksAndImagesCannotReplaceTheActualVideo() throws Exception {
        DmsItem video = browse("<item id='1'><t:title>Film.mkv</t:title>"
                + "<c:albumArtURI>http://[bad</c:albumArtURI>"
                + "<res protocolInfo='http-get:*:image/png:*'>http://[bad</res>"
                + "<res protocolInfo='http-get:*:image/png:*'>http://other/cover.png</res>"
                + "<res size='42' protocolInfo='http-get:*:image/jpeg:*'>cover</res>"
                + "<res protocolInfo='http-get:*:application/octet-stream:*'>/film</res></item>");
        assertTrue(video.isVideo());
        assertEquals("http://nas:8200/film", video.url);
        assertEquals("http://nas:8200/upnp/cover", video.posterUrl);
        assertEquals(0, video.size);

        DmsItem noStream = browse("<item id='2'><c:class>object.item.videoItem.movie</c:class>"
                + "<res>/cover.jpg</res></item>");
        assertNull(noStream.url);
        assertFalse(noStream.isVideo());
        assertEquals("http://nas:8200/cover.jpg", noStream.posterUrl);
    }

    @Test public void matchesPublishedNamesCaseInsensitivelyWithoutHidingOtherItems() {
        for (String name : Arrays.asList("Film.jpg", "FILM-poster.JPEG", "film.poster.png", "Film_cover.webp")) {
            DmsItem first = item("Film.MKV", null, "http://nas/video");
            DmsItem second = item("Film 2", "video/mp4", "http://nas/2");
            DmsItem poster = item(name, "image/jpeg", "http://nas/1");
            DmsItem unrelated = item("folder.jpg", "image/jpeg", "http://nas/folder");
            List<DmsItem> items = Arrays.asList(first, poster, second, unrelated);
            FolderItems folder = new FolderItems();
            folder.load(items, BASE);
            SortPreferences order = new SortPreferences(new MemoryPreferences());
            folder.update(order, "");
            assertEquals(4, folder.visible.size());
            folder.update(order, ".mkv");
            assertEquals(Arrays.asList(first), folder.visible);
            assertEquals(name, poster.url, first.posterUrl);
            assertNull(second.posterUrl);
            assertFalse(poster.isVideo());
        }
    }

    @Test public void genericCoverRequiresOnlyOneMovieAndUsesHostOfDirectoryNotStream() {
        for (String name : Arrays.asList("poster.jpg", "folder.png", "cover.webp")) {
            DmsItem movie = item("Film", "video/mp4", "https://stream/film");
            DmsItem external = item("Film.jpg", "image/jpeg", "https://stream/art");
            DmsItem local = item(name, null, "http://nas/cover");
            MediaDetails.attachSidecars(Arrays.asList(movie, external, local,
                    item("Film.mp4", "audio/mp4", "http://nas/audio"),
                    item("Film.mkv", "text/srt", "http://nas/captions")), BASE);
            assertEquals(name, local.url, movie.posterUrl);
        }
    }

    @Test public void incompatibleMimeTypesAndMissingStreamsAreNotVideos() {
        for (String type : Arrays.asList("image/jpeg", "audio/mp4", "text/plain", "object.item.imageItem")) {
            assertFalse(item("Film.mkv", type, "http://nas/42").isVideo());
        }
        assertFalse(item("Film.mkv", "video/mp4", "").isVideo());
        assertFalse(item("Film.mkv", null, "http://nas/cover.jpg?item=2").isVideo());
        assertTrue(item("Film", "object.item.videoItem.movie", "http://nas/42").isVideo());
    }
}
