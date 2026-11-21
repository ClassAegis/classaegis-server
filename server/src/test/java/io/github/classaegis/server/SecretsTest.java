package io.github.classaegis.server;
import io.github.classaegis.server.auth.Secrets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
class SecretsTest {
    @TempDir Path folder;
    @Test void encryptsCredentialsWithAuthenticatedRandomNonce() throws Exception {
        for(String key:List.of("master","jwt","broker")) { byte[] bytes=new byte[32]; new java.security.SecureRandom().nextBytes(bytes); Files.writeString(folder.resolve(key),Base64.getEncoder().encodeToString(bytes)); }
        var secrets=new Secrets(new SpProperties("demo","Demo",folder.resolve("master").toString(),folder.resolve("jwt").toString(),folder.resolve("broker").toString(),null,null));
        String first=secrets.encrypt("device-secret"), second=secrets.encrypt("device-secret");
        assertThat(first).isNotEqualTo(second).doesNotContain("device-secret"); assertThat(secrets.decrypt(first)).isEqualTo("device-secret");
        String[] parts=first.split("\\."); byte[] cipher=Base64.getDecoder().decode(parts[1]); cipher[0]^=1;
        assertThatThrownBy(()->secrets.decrypt(parts[0]+"."+Base64.getEncoder().encodeToString(cipher))).isInstanceOf(IllegalStateException.class);
    }
}
