package com.psar.ai.service.memory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.URI;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** Explicit live check only. Uses synthetic examples and the same Ollama adapter as the worker. */
class EpisodeCalibrationIT {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void configuredThresholdSeparatesRelatedAndUnrelatedFixtures() throws Exception {
        String model = System.getenv("AI_EPISODE_MODEL");
        assertThat(model).as("Set AI_EPISODE_MODEL to a running 768-dimensional model").isNotBlank();
        var ai = mock(AiProperties.class);
        when(ai.ollamaBaseUrl()).thenReturn(URI.create(System.getenv().getOrDefault(
                "OLLAMA_BASE_URL","http://localhost:11434")));
        var stores = new MemoryStores(mapper,ai);
        ReflectionTestUtils.setField(stores,"model",model);
        double threshold = Double.parseDouble(System.getenv().getOrDefault("AI_MIN_SIMILARITY","0.75"));
        String general = MemoryPolicyService.episode("portable computer");
        String java = MemoryPolicyService.episode("កុំព្យូទ័រយួរដៃ Java");
        assertThat(general).isEqualTo(MemoryPolicyService.episode("កុំព្យូទ័រចល័ត"));
        assertThat(java).isEqualTo(MemoryPolicyService.episode("notebook computer for Java"));
        var first = mapper.readValue(stores.vector(general),double[].class);
        var second = mapper.readValue(stores.vector(java),double[].class);
        double positive = cosine(first,second);
        double negative = -1;
        for (String sample : List.of("What is my order status?", "អង្ករដំណើប", "Delivery schedule", "តើមានទឹកដូងទេ?")) {
            assertThat(MemoryPolicyService.episode(sample)).isNull();
            var vector = mapper.readValue(stores.vector(sample),double[].class);
            negative = Math.max(negative,Math.max(cosine(first,vector),cosine(second,vector)));
        }
        System.out.printf("Max unrelated %.5f, related %.5f, configured %.5f%n",negative,positive,threshold);
        assertThat(threshold).isPositive().isGreaterThan(negative).isLessThanOrEqualTo(positive);
    }

    private static double cosine(double[] a,double[] b) {
        double dot=0, aa=0, bb=0;
        for (int i=0; i<a.length; i++) {
            dot += a[i]*b[i];
            aa += a[i]*a[i];
            bb += b[i]*b[i];
        }
        return dot / Math.sqrt(aa*bb);
    }
}
