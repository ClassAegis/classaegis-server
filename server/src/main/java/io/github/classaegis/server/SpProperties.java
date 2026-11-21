package io.github.classaegis.server;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("sp")
public record SpProperties(String schoolCode, String schoolName, String masterKeyFile,
                           String jwtKeyFile, String brokerSecretFile, Mqtt mqtt, Cloud cloud) {
    public record Mqtt(boolean enabled, String uri, String username, String trustStore, String trustStorePassword) {}
    public record Cloud(boolean enabled, String baseUrl, String enrollmentCode, long pollMs,
                        long pollMinMs, long pollMaxMs, long heartbeatMs, boolean allowHttpForTests) {}
}
