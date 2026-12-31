package com.psar.ai.service.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.net.http.*;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;

/** Separate from personal episode embeddings. Never route PDF text to the chat provider. */
@Component
@ConditionalOnProperty(name="app.ai.rag.enabled",havingValue="true")
@RequiredArgsConstructor
class PolicyEmbeddings implements Retriever.Embeddings {
    private final AiProperties ai;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();

    @org.springframework.beans.factory.annotation.Value("${app.ai.rag.warmup:false}")
    private boolean warmup;

    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    void warm() {
        if (!warmup) return;
        Thread.startVirtualThread(()->{
            try { vector(embed("Public store policy")); }
            catch (RuntimeException unavailable) {
                System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING,"Policy embedding warmup unavailable");
            }
        });
    }

    @Override public float[] embed(String text) {
        try {
            var json = mapper.writeValueAsString(Map.of("model",ai.embeddingModel(),"input",text,"truncate",false));
            Duration timeout = ai.timeout().compareTo(Duration.ofSeconds(15)) < 0 ? ai.timeout() : Duration.ofSeconds(15);
            var request = HttpRequest.newBuilder(ai.ollamaBaseUrl().resolve("/api/embed"))
                    .timeout(timeout).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json)).build();
            var response = http.send(request,HttpResponse.BodyHandlers.ofString());
            if (response.statusCode()!=200) throw new IllegalStateException("Embedding unavailable");
            var data = mapper.readTree(response.body());
            if (!ai.embeddingModel().equals(data.path("model").asText()) || data.path("embeddings").size()!=1)
                throw new IllegalStateException("Wrong embedding model or count");
            var values = data.path("embeddings").get(0);
            if (!values.isArray() || values.size()!=768) throw new IllegalStateException("Invalid embedding");
            float[] vector = new float[768];
            for (int i=0;i<vector.length;i++) {
                if (!values.get(i).isNumber()) throw new IllegalStateException("Invalid embedding");
                vector[i]=values.get(i).floatValue();
            }
            return vector;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted");
        } catch (java.io.IOException e) { throw new IllegalStateException("Embedding unavailable"); }
    }

    static String vector(float[] values) {
        double norm=0;
        for (float x: values) norm+=(double)x*x;
        if (values.length!=768 || !Double.isFinite(norm) || norm==0)
            throw new IllegalStateException("Invalid embedding");
        return Arrays.toString(values);
    }
}
