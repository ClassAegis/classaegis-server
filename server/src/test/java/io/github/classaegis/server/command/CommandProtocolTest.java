package io.github.classaegis.server.command;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class CommandProtocolTest {
    @Test void canonicalPreservesNumbersAndRecursivelySortsKeys() {
        assertThat(CommandProtocol.canonicalPayload("{\"z\":1e+09,\"a\":{\"x\":9007199254740993,\"b\":[-0,1.2300]}}"))
            .isEqualTo("{\"a\":{\"b\":[-0,1.2300],\"x\":9007199254740993},\"z\":1e+09}");
        assertThatThrownBy(()->CommandProtocol.canonicalPayload("{\"a\":1,\"a\":2}")).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void emitsVectorsForActualGoCore() throws Exception {
        var vectors=new ArrayList<Map<String,Object>>();
        for(String payload:List.of("{}","{\"z\":1,\"a\":{\"y\":true,\"b\":null}}","{\"整数\":9007199254740993,\"指数\":1e+09,\"负零\":-0,\"小数\":1.2300}","{\"text\":\"中文<&>\\n\\t\u2028\u2029\"}","{\"\uD800\uDC00\":1,\"\uE000\":2}","{\"array\":[{\"z\":2,\"a\":1},false,null,\"\\\\\\\"\"]}")) {
            String id="12345678-1234-4234-8234-123456789abc", type="DEVICE_INFO", secret="contract-test-only"; long ts=1794484800000L;
            vectors.add(Map.of("msgId",id,"type",type,"payload",payload,"secret",secret,"ts",ts,"canonicalPayload",CommandProtocol.canonicalPayload(payload),"sig",CommandProtocol.sign(secret,id,type,payload,ts)));
        }
        Files.createDirectories(Path.of("target")); new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(Path.of("target/go-vectors.json").toFile(),vectors);
        assertThat(vectors).hasSize(6);
    }
    @Test void validatesActualCorePayloadFieldNames() throws Exception {
        var mapper=new ObjectMapper();
        assertThat(CommandPolicy.validate("SET_VOLUME",mapper.readTree("{\"volume\":50}"))).isEqualTo(30000);
        assertThatThrownBy(()->CommandPolicy.validate("SET_VOLUME",mapper.readTree("{\"value\":50}"))).isInstanceOf(RuntimeException.class);
        assertThat(CommandPolicy.validate("SEND_MESSAGE",mapper.readTree("{\"title\":\"test\",\"body\":\"hello\",\"ttlSeconds\":3}"))).isEqualTo(30000);
        assertThatThrownBy(()->CommandPolicy.validate("AGENT_UPGRADE",mapper.readTree("{}"))).isInstanceOf(RuntimeException.class);
    }
}
