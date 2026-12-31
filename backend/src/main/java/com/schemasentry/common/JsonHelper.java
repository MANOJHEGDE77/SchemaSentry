package com.schemasentry.common;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class JsonHelper {

    private final ObjectMapper objectMapper;

    public JsonHelper(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public String toJson(Object value) {
        if (value == null) {
            return null;
        }
        return objectMapper.writeValueAsString(value);
    }

    public JsonNode readTree(String json) {
        if (json == null || json.isBlank()) {
            return objectMapper.nullNode();
        }
        return objectMapper.readTree(json);
    }

    public <T> T fromJson(String json, Class<T> type) {
        return objectMapper.readValue(json, type);
    }

    public ObjectMapper mapper() {
        return objectMapper;
    }
}
