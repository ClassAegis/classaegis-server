package io.github.classaegis.server.cloud;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import java.util.Set;

/** 默认只允许明确的数值汇总上云；路径、URL、账号、媒体和未知结构均留校。 */
public final class CloudPrivacy {
    private CloudPrivacy() {}
    private static final Set<String> NUMERIC = Set.of("percent", "scannedFiles", "detectedFiles", "cleanedFiles", "freedBytes", "count", "durationMs", "total", "completed");
    public static ObjectNode result(JsonNode value) {
        ObjectNode result = JsonNodeFactory.instance.objectNode();
        if (value != null && value.isObject()) value.properties().forEach(e -> {
            if (NUMERIC.contains(e.getKey()) && e.getValue().isNumber()) result.set(e.getKey(), e.getValue());
        });
        return result;
    }
    public static ObjectNode error(JsonNode value) {
        if (value == null || !value.hasNonNull("code")) return null;
        String code = value.path("code").asText();
        return JsonNodeFactory.instance.objectNode().put("code", code.matches("E_[A-Z0-9_]{1,60}") ? code : "E_FAILED");
    }
}
