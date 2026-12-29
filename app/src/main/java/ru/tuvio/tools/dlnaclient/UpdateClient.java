package ru.tuvio.tools.dlnaclient;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.Arrays;
import java.util.HashSet;
import javax.net.ssl.HttpsURLConnection;

final class UpdateClient {
    private static final int MAX_MANIFEST_BYTES = 8192;

    private UpdateClient() {}

    static UpdateRelease latest() throws Exception {
        HttpURLConnection connection = open(UpdateRelease.manifestUrl());
        try {
            requireSuccess(connection);
            try (InputStream in = connection.getInputStream()) {
                ByteArrayOutputStream data = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                for (int n; (n = in.read(buffer)) != -1;) {
                    if (data.size() + n > MAX_MANIFEST_BYTES) throw new IOException("Manifest too large");
                    data.write(buffer, 0, n);
                }
                return UpdateRelease.parse(new String(data.toByteArray(), StandardCharsets.UTF_8));
            }
        } finally {
            connection.disconnect();
        }
    }

    static File download(Context context, UpdateRelease release) throws Exception {
        File directory = new File(context.getCacheDir(), "updates");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("No update cache");
        File[] oldFiles = directory.listFiles();
        if (oldFiles != null) {
            long cutoff = System.currentTimeMillis() - 24L * 60 * 60 * 1000;
            for (File old : oldFiles) if (old.lastModified() < cutoff) old.delete();
        }
        File apk = File.createTempFile("update-", ".apk", directory);
        boolean verified = false;
        try {
            HttpURLConnection connection = open(release.apkUrl());
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long bytes = 0;
            try {
                requireSuccess(connection);
                try (InputStream in = connection.getInputStream(); FileOutputStream out = new FileOutputStream(apk)) {
                    byte[] buffer = new byte[64 * 1024];
                    for (int n; (n = in.read(buffer)) != -1;) {
                        bytes += n;
                        if (bytes > release.size) throw new IOException("APK exceeds declared size");
                        digest.update(buffer, 0, n);
                        out.write(buffer, 0, n);
                    }
                }
            } finally {
                connection.disconnect();
            }
            if (bytes != release.size || !release.sha256.equals(hex(digest.digest()))) {
                throw new IOException("APK hash or size mismatch");
            }
            verifyPackage(context, apk, release);
            verified = true;
            return apk;
        } finally {
            if (!verified) apk.delete();
        }
    }

    @SuppressWarnings("deprecation")
    private static void verifyPackage(Context context, File apk, UpdateRelease release) throws Exception {
        PackageManager pm = context.getPackageManager();
        // Android 9 needs GET_SIGNATURES to collect signing data for an uninstalled APK.
        int flags = PackageManager.GET_SIGNATURES;
        if (Build.VERSION.SDK_INT >= 28) flags |= PackageManager.GET_SIGNING_CERTIFICATES;
        PackageInfo installed = pm.getPackageInfo(context.getPackageName(), flags);
        PackageInfo candidate = pm.getPackageArchiveInfo(apk.getPath(), flags);
        if (candidate == null || !installed.packageName.equals(candidate.packageName)
                || version(candidate) != release.versionCode || release.versionCode <= version(installed)
                || !release.versionName.equals(candidate.versionName) || apk.length() != release.size) {
            throw new IOException("APK package, version or size mismatch");
        }
        Certificate trusted;
        try (InputStream in = context.getResources().openRawResource(R.raw.release_signer)) {
            trusted = CertificateFactory.getInstance("X.509").generateCertificate(in);
        }
        if (!signersMatch(installed, candidate, trusted.getEncoded())) {
            throw new IOException("APK signing certificate mismatch");
        }
        // The detached signature covers the complete APK, including all platform signing blocks.
        try (InputStream in = new FileInputStream(apk)) {
            verifyRelease(in, trusted.getPublicKey(), release.releaseSignature);
        }
    }

    @SuppressWarnings("deprecation")
    private static long version(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    @SuppressWarnings("deprecation")
    private static boolean signersMatch(PackageInfo installed, PackageInfo candidate, byte[] trusted) {
        if (Build.VERSION.SDK_INT < 28) {
            return installed.signatures != null && installed.signatures.length != 0
                    && candidate.signatures != null
                    && new HashSet<>(Arrays.asList(installed.signatures)).equals(
                            new HashSet<>(Arrays.asList(candidate.signatures)));
        }
        if (installed.signingInfo == null || candidate.signingInfo == null) return false;
        Signature[] current = installed.signingInfo.getApkContentsSigners();
        Signature[] next = candidate.signingInfo.getApkContentsSigners();
        if (current == null || current.length != 1 || next == null || next.length != 1) return false;
        // Rotation targets Android 13+. Older devices must retain their current APK signer.
        if (Build.VERSION.SDK_INT < 33) return current[0].equals(next[0]);
        if (!Arrays.equals(next[0].toByteArray(), trusted)) return false;
        return current[0].equals(next[0]) || Arrays.equals(candidate.signingInfo.getSigningCertificateHistory(),
                new Signature[] {current[0], next[0]});
    }

    static void verifyRelease(InputStream apk, PublicKey trusted, byte[] signature) throws IOException {
        if (signature == null) throw new IOException("Missing release signature");
        try {
            java.security.Signature verifier = java.security.Signature.getInstance("SHA256withRSA");
            verifier.initVerify(trusted);
            byte[] buffer = new byte[64 * 1024];
            for (int n; (n = apk.read(buffer)) != -1;) verifier.update(buffer, 0, n);
            if (!verifier.verify(signature)) throw new IOException("Invalid release signature");
        } catch (GeneralSecurityException error) {
            throw new IOException("Release verification failed", error);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            result.append(Character.forDigit((value >> 4) & 15, 16));
            result.append(Character.forDigit(value & 15, 16));
        }
        return result.toString();
    }

    private static HttpURLConnection open(String address) throws IOException {
        URL url = new URL(address);
        for (int hop = 0; hop < 6; hop++) {
            UpdateRelease.requireTrustedUrl(url);
            HttpURLConnection connection = (HttpsURLConnection) url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("User-Agent", "DiskTV-Android");
            int status;
            try {
                status = connection.getResponseCode();
            } catch (IOException error) {
                connection.disconnect();
                throw error;
            }
            if (status != 301 && status != 302 && status != 303 && status != 307 && status != 308) {
                return connection;
            }
            String redirect = connection.getHeaderField("Location");
            connection.disconnect();
            if (redirect == null) throw new IOException("Missing update redirect");
            url = new URL(url, redirect);
        }
        throw new IOException("Too many redirects");
    }

    private static void requireSuccess(HttpURLConnection connection) throws IOException {
        int code = connection.getResponseCode();
        if (code != 200) throw new IOException("Update HTTP " + code);
    }
}
