package io.github.classaegis.server.common;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

@Component
public class Json {
    public final ObjectMapper mapper;
    public Json(ObjectMapper mapper) { this.mapper = mapper; }
    public String write(Object value) { try { return mapper.writeValueAsString(value); } catch (JacksonException e) { throw new IllegalArgumentException("invalid JSON", e); } }
    public JsonNode read(String value) { try { return mapper.readTree(value); } catch (JacksonException e) { throw new IllegalArgumentException("invalid JSON", e); } }
}
