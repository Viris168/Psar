package com.psar.ai.service.memory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.http.*;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;

/** External calls run outside the completion transaction. Never log the request or the response. */
@Component
@RequiredArgsConstructor
public class MemoryStores {
    private final ObjectMapper mapper;
    private final AiProperties ai;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
    @Value("${app.ai.memory.episode-model:}") private String model;

    public boolean episodesEnabled() { return !model.isBlank(); }
    String model() { return model; }

    private JsonNode request(String text) {
        try {
            var body = mapper.writeValueAsString(Map.of("model", model, "input", text));
            var request = HttpRequest.newBuilder(ai.ollamaBaseUrl().resolve("/api/embed"))
                    .timeout(Duration.ofSeconds(3)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) throw new IllegalStateException("Memory store unavailable");
            return mapper.readTree(response.body());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Memory request interrupted");
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Memory store unavailable");
        }
    }

    String vector(String text) {
        if (!episodesEnabled()) throw new IllegalStateException("Episode embeddings disabled");
        return checkedVector(request(text).path("embeddings").path(0));
    }

    static String checkedVector(JsonNode values) {
        if (!values.isArray() || values.size() != AiProperties.EMBEDDING_DIMENSIONS) throw new IllegalStateException("Invalid embedding size");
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
