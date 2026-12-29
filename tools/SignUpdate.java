import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;
import java.util.Arrays;
import java.util.Base64;

// Detached signature for the built-in updater, including devices using the compatibility signer.
class SignUpdate {
    public static void main(String[] args) throws Exception {
        var input = new BufferedReader(new InputStreamReader(System.in));
        char[] password = input.readLine().toCharArray();
        KeyStore store = KeyStore.getInstance("PKCS12");
        PrivateKey key;
        try (var stream = Files.newInputStream(Path.of(args[0]))) {
            store.load(stream, password);
            key = (PrivateKey) store.getKey("disktv", password);
        } finally {
            Arrays.fill(password, '\0');
        }
        var certificate = store.getCertificate("disktv");
        if (!Arrays.equals(certificate.getEncoded(), Files.readAllBytes(Path.of(args[1])))) {
            throw new IllegalStateException("Release certificate does not match the app");
        }
        byte[] apk = Files.readAllBytes(Path.of(args[2]));
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(key);
        signature.update(apk);
        byte[] result = signature.sign();
        signature.initVerify(certificate);
        signature.update(apk);
        if (result.length != 512 || !signature.verify(result)) {
            throw new IllegalStateException("APK signature self-check failed");
        }
        System.out.println(Base64.getEncoder().encodeToString(result));
    }
}
