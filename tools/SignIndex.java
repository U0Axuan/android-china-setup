import java.nio.file.*;
import java.security.*;
import java.util.Base64;

class SignIndex {
    public static void main(String[] args) throws Exception {
        var store = KeyStore.getInstance(Path.of(args[0]).toFile(), System.getenv("STORE_PASS").toCharArray());
        var alias = System.getenv("ALIAS");
        var key = (PrivateKey) store.getKey(alias, System.getenv("KEY_PASS").toCharArray());
        var sig = Signature.getInstance(key.getAlgorithm().equals("EC") ? "SHA256withECDSA" : "SHA256withRSA");
        var payload = "ACS-index-v1:" + Base64.getEncoder().encodeToString(Files.readAllBytes(Path.of("index.json")));
        sig.initSign(key);
        sig.update(payload.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        byte[] signature = sig.sign();
        sig.initVerify(store.getCertificate(alias));
        sig.update(payload.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        if (!sig.verify(signature)) throw new SignatureException();
        Files.writeString(Path.of("index.txt"), payload + "." + Base64.getEncoder().encodeToString(signature));
    }
}
