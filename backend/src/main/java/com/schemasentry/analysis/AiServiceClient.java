package com.schemasentry.analysis;

import com.schemasentry.common.AppProperties;
import com.schemasentry.common.JsonHelper;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

@Service
public class AiServiceClient {

    private final AppProperties properties;
    private final JsonHelper jsonHelper;
    private final RestClient validateClient;
    private final RestClient analyzeClient;

    public AiServiceClient(AppProperties properties, JsonHelper jsonHelper) {
        this.properties = properties;
        this.jsonHelper = jsonHelper;
        this.validateClient = buildClient(properties.ai().validateTimeoutMs());
        this.analyzeClient = buildClient(properties.ai().analyzeTimeoutMs());
    }

    public static class AiCallException extends RuntimeException {
        private final boolean transientError;
        private final String errorCode;

        public AiCallException(boolean transientError, String errorCode, String message) {
            super(message);
            this.transientError = transientError;
            this.errorCode = errorCode;
        }

        public boolean isTransientError() { return transientError; }
        public String getErrorCode() { return errorCode; }
    }

    public JsonNode validateSql(Map<String, Object> payload, String correlationId) {
        return postJson(validateClient, "/internal/v1/validate-sql", payload, correlationId);
    }

    public JsonNode formatSql(Map<String, Object> payload, String correlationId) {
        return postJson(validateClient, "/internal/v1/format-sql", payload, correlationId);
    }

    public JsonNode analyze(Map<String, Object> payload, String correlationId) {
        return postJson(analyzeClient, "/internal/v1/analyze", payload, correlationId);
    }

    public boolean isHealthy() {
        try {
            String raw = validateClient.get()
                    .uri("/health")
                    .retrieve()
                    .body(String.class);
            JsonNode node = jsonHelper.readTree(raw);
            return "ok".equals(node.path("status").asString(""));
        } catch (Exception e) {
            return false;
        }
    }

    public JsonNode healthInfo() {
        try {
            String raw = validateClient.get().uri("/health").retrieve().body(String.class);
            return jsonHelper.readTree(raw);
        } catch (Exception e) {
            return jsonHelper.readTree("{\"status\":\"unavailable\"}");
        }
    }

    private JsonNode postJson(RestClient client, String uri, Map<String, Object> payload, String correlationId) {
        String token = properties.ai().serviceToken();
        if (token == null || token.isBlank()) {
            throw new AiCallException(false, "AI_TOKEN_MISSING", "INTERNAL_SERVICE_TOKEN is not configured.");
        }
        try {
            String body = client.post()
                    .uri(uri)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Service-Token", token)
                    .header("X-Correlation-ID", correlationId)
                    .body(jsonHelper.toJson(payload))
                    .retrieve()
                    .body(String.class);
            return jsonHelper.readTree(body);
        } catch (RestClientResponseException ex) {
            int code = ex.getStatusCode().value();
            boolean retryable = code == 502 || code == 503 || code == 504 || code == 429;
            throw new AiCallException(retryable, "AI_HTTP_" + code,
                    "AI service returned HTTP " + code + ".");
        } catch (ResourceAccessException ex) {
            throw new AiCallException(true, "AI_UNREACHABLE",
                    "AI service is unreachable or timed out.");
        } catch (Exception ex) {
            throw new AiCallException(false, "AI_CLIENT_ERROR",
                    "Failed to process AI service response.");
        }
    }

    private RestClient buildClient(int readTimeoutMs) {
        HttpClient jdkClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.ai().connectTimeoutMs()))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(jdkClient);
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return RestClient.builder()
                .baseUrl(properties.ai().baseUrl())
                .requestFactory(factory)
                .build();
    }
}
