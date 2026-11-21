package io.github.classaegis.server.auth;

import io.github.classaegis.server.SpProperties;
import org.springframework.stereotype.Component;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

@Component
public class Secrets {
    private final byte[] master;
    private final byte[] jwt;
    private final String broker;
    private final SecureRandom random = new SecureRandom();
    public Secrets(SpProperties props) {
        master = key(props.masterKeyFile()); jwt = key(props.jwtKeyFile());
        broker = Base64.getEncoder().encodeToString(key(props.brokerSecretFile()));
        if (MessageDigest.isEqual(master, jwt)) throw new IllegalStateException("master and JWT keys must differ");
    }
    private byte[] key(String file) {
        try {
            byte[] key = Base64.getDecoder().decode(Files.readString(Path.of(file)).trim());
            if (key.length != 32) throw new IllegalArgumentException("expected 32 bytes");
            return key;
        } catch (Exception e) { throw new IllegalStateException("cannot read 32-byte base64 key: " + file, e); }
    }
    public byte[] jwtKey() { return jwt.clone(); }
    public String brokerKey() { return broker; }
    public String token() { byte[] bytes = new byte[32]; random.nextBytes(bytes); return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes); }
    public static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }
    public String encrypt(String value) {
        try {
            byte[] iv = new byte[12]; random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(master, "AES"), new GCMParameterSpec(128, iv));
            return Base64.getEncoder().encodeToString(iv) + "." + Base64.getEncoder().encodeToString(cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) { throw new IllegalStateException("credential encryption failed", e); }
    }
    public String decrypt(String value) {
        try {
            String[] parts = value.split("\\.");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(master, "AES"), new GCMParameterSpec(128, Base64.getDecoder().decode(parts[0])));
            return new String(cipher.doFinal(Base64.getDecoder().decode(parts[1])), StandardCharsets.UTF_8);
        } catch (Exception e) { throw new IllegalStateException("credential decryption failed", e); }
    }
    public static boolean equal(String a, String b) { return a != null && b != null && MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8)); }
}
