package com.psar.ai.service.memory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.auth.oauth2.GoogleCredentials;
import com.psar.ai.config.AiProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** External calls run outside the completion transaction. Never log the request or the response. */
@Component
@RequiredArgsConstructor
public class MemoryStores {
    private final ObjectMapper mapper;
    private final AiProperties ai;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
    @Value("${app.ai.memory.firestore-project:}") private String project;
    @Value("${app.ai.memory.firestore-emulator:}") private String emulator;
    @Value("${app.ai.memory.episode-model:}") private String model;
    private GoogleCredentials credentials;

    public boolean brandsEnabled() { return !project.isBlank(); }
    public boolean episodesEnabled() { return !model.isBlank(); }
    String model() { return model; }

    private synchronized String token() throws java.io.IOException {
        if (credentials == null) credentials = GoogleCredentials.getApplicationDefault()
                .createScoped(List.of("https://www.googleapis.com/auth/datastore"));
        credentials.refreshIfExpired();
        return credentials.getAccessToken().getTokenValue();
    }

    private JsonNode request(String url, String method, Object body, boolean firestore) {
        try {
            var builder = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(3))
                    .header("Content-Type", "application/json");
            if (firestore) builder.header("Authorization", "Bearer " + (emulator.isBlank() ? token() : "owner"));
            var response = http.send(builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body))).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 404 && method.equals("GET")) return mapper.createObjectNode();
            if (response.statusCode() / 100 != 2) throw new IllegalStateException("Memory store unavailable");
            return mapper.readTree(response.body());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Memory request interrupted");
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Memory store unavailable");
        }
    }

    private String url(long user, UUID id) {
        if (!brandsEnabled()) throw new IllegalStateException("Firestore disabled");
        String root = emulator.isBlank() ? "https://firestore.googleapis.com" : emulator;
        return root + "/v1/projects/" + project + "/databases/(default)/documents/users/" + user + "/memories/" + id;
    }

    public String brand(long user, UUID id, long revision) {
        var fields = request(url(user, id), "GET", null, true).path("fields");
        return fields.path("revision").path("integerValue").asLong() == revision
                ? fields.path("value").path("stringValue").asText("") : "";
    }

    public void sync(long user, UUID id, long revision, String value, String role, long consent, String expires, UUID source) {
        String url = url(user, id);
        var existing = request(url, "GET", null, true);
        if (existing.path("fields").path("revision").path("integerValue").asLong() >= revision) return;
        // A content-free tombstone prevents earlier deliveries from recreating a forgotten preference.
        var fields = mapper.createObjectNode();
        fields.putObject("revision").put("integerValue", Long.toString(revision));
        if (value != null) {
            fields.putObject("key").put("stringValue", "BRAND");
            fields.putObject("role").put("stringValue", role);
            fields.putObject("value").put("stringValue", value);
            fields.putObject("expiresAt").put("timestampValue", expires);
            fields.putObject("source").put("stringValue", source.toString());
            fields.putObject("consentRevision").put("integerValue", Long.toString(consent));
        }
        String condition = existing.has("updateTime") ? "updateTime=" + existing.get("updateTime").asText() : "exists=false";
        request(url + "?currentDocument." + condition, "PATCH", Map.of("fields", fields), true);
    }

    String vector(String text) {
        if (!episodesEnabled()) throw new IllegalStateException("Episode embeddings disabled");
        var response = request(ai.ollamaBaseUrl().resolve("/api/embed").toString(), "POST",
                Map.of("model", model, "input", text), false);
        var values = response.path("embeddings").path(0);
        if (values.size() != AiProperties.EMBEDDING_DIMENSIONS) throw new IllegalStateException("Invalid embedding size");
        float[] vector = new float[values.size()];
        double norm = 0;
        for (int i = 0; i < vector.length; i++) {
            if (!values.get(i).isNumber()) throw new IllegalStateException("Invalid embedding");
            vector[i] = values.get(i).floatValue();
            norm += (double) vector[i] * vector[i];
        }
        if (!Double.isFinite(norm) || norm == 0) throw new IllegalStateException("Invalid embedding");
        return Arrays.toString(vector);
    }
}
