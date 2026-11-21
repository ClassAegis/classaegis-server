package io.github.classaegis.server.campus;

import io.github.classaegis.server.common.*;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import static org.assertj.core.api.Assertions.*;

class CampusPolicyTest {
    final Json json=new Json(new ObjectMapper());
    @Test void mergesOnlySelectedFieldsAndRejectsActionsAndNulls() {
        var before=json.read("{\"audio\":{\"volume\":30,\"muted\":true}}");
        var patch=json.read("{\"audio\":{\"volume\":60}}");
        ConfigurationPolicy.validate(patch,true);
        assertThat(json.read(json.write(ConfigurationPolicy.merge(before,patch)))).isEqualTo(json.read("{\"audio\":{\"volume\":60,\"muted\":true}}"));
        for(String invalid:new String[]{"{\"reboot\":true}","{\"audio\":{\"volume\":101}}","{\"audio\":null}","{\"notifications\":{\"quietHours\":[{\"start\":\"25:00\",\"end\":\"08:00\"}]}}"})
            assertThatThrownBy(()->ConfigurationPolicy.validate(json.read(invalid),true)).isInstanceOf(ApiException.class);
    }
    @Test void quietHoursSpanMidnightAndUseSpecifiedTimeZone() {
        var config=json.read("{\"notifications\":{\"timeZone\":\"Asia/Shanghai\",\"quietHours\":[{\"start\":\"22:00\",\"end\":\"07:00\"}]}}");
        assertThat(ConfigurationPolicy.quiet(config,Instant.parse("2026-11-13T15:00:00Z").toEpochMilli())).isTrue();
        assertThat(ConfigurationPolicy.quiet(config,Instant.parse("2026-11-13T22:00:00Z").toEpochMilli())).isTrue();
        assertThat(ConfigurationPolicy.quiet(config,Instant.parse("2026-11-13T23:00:00Z").toEpochMilli())).isFalse();
    }
    @Test void diagnosticsRemoveHeadersSecretsAndQueryCredentials() {
        String report=DiagnosticPrivacy.redact("Authorization: Bearer abc123\nCookie: session=foo\n{\"mqttToken\":\"xyz\",\"password\":\"secret-value\"}\nhttps://host/?access_token=qwerty&ok=1");
        assertThat(report).doesNotContain("abc123","session=foo","xyz","secret-value","qwerty").contains("[REDACTED]","ok=1");
    }
    @Test void diagnosticsRedactionHandlesLongUnbrokenInput() {
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(2),()->{
            String input="x".repeat(256*1024);
            assertThat(DiagnosticPrivacy.redact(input)).isEqualTo(input);
        });
    }
}
