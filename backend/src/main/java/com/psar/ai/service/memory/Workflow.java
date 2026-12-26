package com.psar.ai.service.memory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.springframework.core.io.ClassPathResource;
import java.io.IOException;
import java.util.List;

/** Only reviewed, packaged resources can be selected. Roll back by deploying the previous Git release. */
public record Workflow(String version, String intent, List<String> steps, List<String> tools,
                       boolean confirmationRequired, String instruction) {
    public Workflow {
        if (!"product-search-v1".equals(version) || !"PRODUCT_SEARCH".equals(intent)
                || !List.of("COLLECT_BUDGET","READY_TO_SEARCH").equals(steps)
                || !tools.isEmpty() || !confirmationRequired || instruction.isBlank() || instruction.length() > 300) {
            throw new IllegalArgumentException("Invalid shopping workflow");
        }
        steps = List.copyOf(steps);
        tools = List.copyOf(tools);
    }

    static Workflow load() {
        try (var stream = new ClassPathResource("ai-knowledge/product-search-v1.yaml").getInputStream()) {
            return new ObjectMapper(new YAMLFactory()).readValue(stream, Workflow.class);
        } catch (IOException invalid) {
            throw new IllegalStateException("Invalid packaged workflow", invalid);
        }
    }
}
