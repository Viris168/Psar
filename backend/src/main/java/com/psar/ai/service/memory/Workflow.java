package com.psar.ai.service.memory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.springframework.core.io.ClassPathResource;
import java.io.IOException;
import java.util.List;

/** Only reviewed, packaged resources can be selected. Roll back by deploying the previous Git release. */
public record Workflow(String version, String intent, List<String> steps, List<String> tools,
                       boolean confirmationRequired, String instruction) {
    private static final List<String> RELEASES = List.of("product-search-v1","product-search-v2");

    public Workflow {
        if (!RELEASES.contains(version) || !"PRODUCT_SEARCH".equals(intent)
                || !List.of("COLLECT_BUDGET","READY_TO_SEARCH").equals(steps)
                || !tools.isEmpty() || !confirmationRequired || instruction.isBlank() || instruction.length() > 300) {
            throw new IllegalArgumentException("Invalid shopping workflow");
        }
        steps = List.copyOf(steps);
        tools = List.copyOf(tools);
    }

    static Workflow load() {
        return load("product-search-v2");
    }

    static Workflow load(String version) {
        if (!RELEASES.contains(version)) throw new IllegalArgumentException("Unapproved workflow");
        try (var stream = new ClassPathResource("ai-knowledge/" + version + ".yaml").getInputStream()) {
            var workflow = new ObjectMapper(new YAMLFactory())
                    .enable(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                    .enable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readValue(stream, Workflow.class);
            if (!version.equals(workflow.version())) throw new IllegalStateException("Workflow version mismatch");
            return workflow;
        } catch (IOException invalid) {
            throw new IllegalStateException("Invalid packaged workflow", invalid);
        }
    }
}
