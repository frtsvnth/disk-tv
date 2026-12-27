package ru.tuvio.tools.dlnaclient;

import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class DiscoveryDescriptionsTest {
    private static String device(String id) {
        return "<root><device><UDN>" + id + "</UDN><serviceList><service>"
                + "<serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>"
                + "<controlURL>/control</controlURL></service></serviceList></device></root>";
    }

    private static String response(TestHttpServer http, String path) {
        return "HTTP/1.1 200 OK\r\nLoCaTiOn:  http://127.0.0.1:" + http.port() + "/" + path + "  \r\n\r\n";
    }

    @Test public void publishesWhileListeningEvenIfAnotherDeviceIsSlow() throws Exception {
        CountDownLatch slowStarted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch quickFound = new CountDownLatch(1);
        List<Server> published = new ArrayList<>();
        try (TestHttpServer slow = new TestHttpServer(request -> {
                 slowStarted.countDown();
                 try { release.await(3, TimeUnit.SECONDS); }
                 catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                 return device("slow");
             });
             TestHttpServer quick = new TestHttpServer(request -> device("quick"));
             DiscoveryDescriptions descriptions = new DiscoveryDescriptions(server -> {
                 published.add(server);
                 if ("quick".equals(server.udn)) quickFound.countDown();
             })) {
            descriptions.accept(response(slow, "device.xml"));
            try {
                assertTrue(slowStarted.await(2, TimeUnit.SECONDS));
                descriptions.accept(response(quick, "device.xml"));
                assertTrue(quickFound.await(2, TimeUnit.SECONDS));
            } finally {
                release.countDown();
            }
            List<Server> result = descriptions.finish();
            assertEquals(2, result.size());
            assertEquals("quick", result.get(0).udn);
            assertEquals("slow", result.get(1).udn);
            assertEquals(published, result);
        }
    }

    @Test public void deduplicatesAddressesAndIdsOnlyWithinTheCurrentScan() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        List<Server> published = new ArrayList<>();
        try (TestHttpServer http = new TestHttpServer(request -> {
                 requests.incrementAndGet();
                 return device("nas");
             })) {
            for (int scan = 1; scan <= 2; scan++) {
                try (DiscoveryDescriptions descriptions = new DiscoveryDescriptions(published::add)) {
                    descriptions.accept("LOCATION: not-an-address\r\n");
                    descriptions.accept(response(http, "one"));
                    descriptions.accept(response(http, "one"));
                    descriptions.accept(response(http, "two"));
                    List<Server> result = descriptions.finish();
                    assertEquals(1, result.size());
                    assertEquals(scan, published.size());
                    assertSame(published.get(scan - 1), result.get(0));
                    assertEquals(2 * scan, requests.get());
                }
            }
        }
    }
}
