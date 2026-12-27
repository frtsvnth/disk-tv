package ru.tuvio.tools.dlnaclient;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.annotation.MainThread;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** SSDP responses are unicast to the ephemeral search socket. Works over Ethernet and Wi-Fi. */
public class Discovery {
    public interface Callback {
        default void onServerFound(Server server) {}
        void onServers(List<Server> servers);
        void onError(String message);
    }

    private final Context context;
    private final Callback callback;
    private final Handler main = new Handler(Looper.getMainLooper());
    // Only touched on the main thread. Queued results must still belong to this search.
    private Search active;

    public Discovery(Context context, Callback callback) {
        this.context = context.getApplicationContext();
        this.callback = callback;
    }

    @MainThread public void start() {
        if (active != null) return;
        active = new Search();
        active.start();
    }

    @MainThread public void stop() {
        if (active == null) return;
        active.cancel();
        active = null;
        main.removeCallbacksAndMessages(null);
    }

    private final class Search extends Thread {
        private volatile DatagramSocket socket;

        Search() { super("dlna-discovery"); }

        void cancel() {
            interrupt();
            DatagramSocket s = socket;
            if (s != null) s.close();
        }

        @Override public void run() {
            List<Server> found;
            try (DiscoveryDescriptions descriptions = new DiscoveryDescriptions(server ->
                    main.post(() -> {
                        if (active == this) callback.onServerFound(server);
                    }))) {
                listen(descriptions);
                if (isInterrupted()) return;
                found = descriptions.finish();
            } catch (Exception e) {
                main.post(() -> {
                    if (active != this) return;
                    active = null;
                    callback.onError(e.getMessage());
                });
                return;
            }
            main.post(() -> {
                if (active != this) return;
                active = null;
                callback.onServers(found);
            });
        }

        private void listen(DiscoveryDescriptions descriptions) throws Exception {
            WifiManager.MulticastLock lock = null;
            try (DatagramSocket s = new DatagramSocket()) {
                socket = s;
                if (isInterrupted()) return;
                WifiManager wifi = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
                if (wifi != null) {
                    lock = wifi.createMulticastLock("DiskTV-discovery");
                    lock.setReferenceCounted(false);
                    lock.acquire();
                }
                s.setSoTimeout(250);
                InetAddress group = InetAddress.getByName("239.255.255.250");
                String request = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n"
                        + "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:schemas-upnp-org:device:MediaServer:1\r\n\r\n";
                byte[] data = request.getBytes(StandardCharsets.US_ASCII);
                byte[] response = new byte[8192];
                long deadline = SystemClock.elapsedRealtime() + 4500, nextSend = 0;
                while (!isInterrupted() && SystemClock.elapsedRealtime() < deadline) {
                    if (SystemClock.elapsedRealtime() >= nextSend) {
                        s.send(new DatagramPacket(data, data.length, group, 1900));
                        nextSend = SystemClock.elapsedRealtime() + 1500;
                    }
                    try {
                        DatagramPacket packet = new DatagramPacket(response, response.length);
                        s.receive(packet);
                        descriptions.accept(new String(response, 0, packet.getLength(), StandardCharsets.UTF_8));
                    } catch (SocketTimeoutException ignored) {}
                }
            } finally {
                socket = null;
                if (lock != null && lock.isHeld()) lock.release();
            }
        }
    }
}
