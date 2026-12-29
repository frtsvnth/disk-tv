package ru.tuvio.tools.dlnaclient;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URL;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class UpdateReleaseTest {
    private JSONObject manifest() throws JSONException {
        return new JSONObject()
                .put("versionCode", 6).put("versionName", "1.4.0").put("size", 4096)
                .put("sha256", "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef")
                .put("apkUrl", "https://github.com/frtsvnth/disk-tv/releases/download/v1.4.0/DiskTV-New.apk");
    }

    @Test public void readsVersionAndAssetFromRelease() throws Exception {
        UpdateRelease update = UpdateRelease.parse(manifest().toString());
        assertEquals(6L, update.versionCode);
        assertEquals(4096L, update.size);
        assertEquals(manifest().getString("apkUrl"), update.apkUrl());
        assertNull(update.releaseSignature);
    }

    private JSONObject modernManifest() throws JSONException {
        return manifest().put("versionCode", 16).put("versionName", "1.7.2")
                .put("apkUrl", "https://github.com/frtsvnth/disk-tv/releases/download/v1.7.2/DiskTV-New.apk");
    }

    @Test public void requiresCanonicalSignatureFromVersion16Onward() throws Exception {
        assertNull(UpdateRelease.parse(manifest().put("versionCode", 15).toString()).releaseSignature);
        assertThrows(JSONException.class, () -> UpdateRelease.parse(modernManifest().toString()));
        assertThrows(JSONException.class, () -> UpdateRelease.parse(modernManifest().put("versionCode", 17).toString()));
        String encoded = Base64.getEncoder().encodeToString(new byte[512]);
        for (String invalid : new String[] {"", "AA==", encoded.substring(1), encoded + "\n",
                " " + encoded, encoded.substring(0, encoded.length() - 1), "_" + encoded.substring(1)}) {
            assertThrows(JSONException.class, () -> UpdateRelease.parse(
                    modernManifest().put("releaseSignature", invalid).toString()));
        }
    }

    @Test public void signatureCoversEntireApkIncludingLastPartialBuffer() throws Exception {
        // Use a throwaway test key. The release key is never needed by the tests.
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(4096);
        KeyPair keys = generator.generateKeyPair();
        byte[] file = new byte[65537];
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(keys.getPrivate());
        signer.update(file);
        byte[] signature = signer.sign();
        UpdateRelease release = UpdateRelease.parse(modernManifest().put("size", file.length)
                .put("releaseSignature", Base64.getEncoder().encodeToString(signature)).toString());
        assertArrayEquals(signature, release.releaseSignature);
        UpdateClient.verifyRelease(new ByteArrayInputStream(file), keys.getPublic(), release.releaseSignature);
        assertThrows(IOException.class, () -> UpdateClient.verifyRelease(
                new ByteArrayInputStream(file), keys.getPublic(), null));
        signature[0] ^= 1;
        assertThrows(IOException.class, () -> UpdateClient.verifyRelease(
                new ByteArrayInputStream(file), keys.getPublic(), signature));
        file[file.length - 1] = 1;
        assertThrows(IOException.class, () -> UpdateClient.verifyRelease(
                new ByteArrayInputStream(file), keys.getPublic(), release.releaseSignature));
    }

    @Test public void acceptsOnlyTheCurrentDistribution() throws Exception {
        assertEquals("https://github.com/frtsvnth/disk-tv/releases/latest/download/update-new.json",
                UpdateRelease.manifestUrl());
        String oldAsset = "https://github.com/frtsvnth/disk-tv/releases/download/v1.4.0/DiskTV.apk";
        assertThrows(JSONException.class, () -> UpdateRelease.parse(manifest().put("apkUrl", oldAsset).toString()));
    }

    @Test public void rejectsForeignAssetAndInvalidHashOrSize() throws Exception {
        assertThrows(JSONException.class, () -> UpdateRelease.parse(
                manifest().put("apkUrl", "https://example.invalid/DiskTV-New.apk").toString()));
        assertThrows(JSONException.class, () -> UpdateRelease.parse(
                manifest().put("sha256", "incomplete").toString()));
        assertThrows(JSONException.class, () -> UpdateRelease.parse(
                manifest().put("size", UpdateRelease.MAX_APK_BYTES + 1).toString()));
    }

    @Test public void permitsOnlyGitHubReleaseRedirectHostsOverHttps() throws Exception {
        UpdateRelease.requireTrustedUrl(new URL("https://release-assets.githubusercontent.com/file"));
        assertThrows(IOException.class, () -> UpdateRelease.requireTrustedUrl(new URL("http://github.com/file")));
        assertThrows(IOException.class, () -> UpdateRelease.requireTrustedUrl(new URL("https://github.com.example.org/file")));
        assertThrows(IOException.class, () -> UpdateRelease.requireTrustedUrl(new URL("https://github.com:444/file")));
    }
}
