package com.psar.ai.service.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Resume a contiguous prefix of the same synthetic run. Never carry failures into the numerator. */
final class BenchmarkCheckpoint {
    static String signature(ObjectMapper mapper,Object settings) throws IOException {
        var parts=new ArrayList<String>();
        parts.add(PolicyText.hash(mapper.writeValueAsBytes(settings)));
        for (var type:List.of(PolicyText.class,PolicyEvidence.class,PolicyAnswers.class,
                PolicyVocabulary.class,PolicyVocabulary.Match.class,HybridRetriever.class,PolicyEmbeddings.class,
                PolicyCache.class,com.psar.ai.config.BenchmarkProviders.class,PolicyBenchmarkIT.class)) {
            try (var in=type.getResourceAsStream(type.getSimpleName().equals("Match")
                    ?"PolicyVocabulary$Match.class":type.getSimpleName()+".class")) {
                parts.add(PolicyText.hash(Objects.requireNonNull(in).readAllBytes()));
            }
        }
        return PolicyCache.digest(parts);
    }

    static List<String> load(ObjectMapper mapper,Path file,String signature,List<PolicyCases.Case> questions)
            throws IOException {
        if (!Files.exists(file)) return List.of();
        var rows=new ArrayList<String>();
        for (var line:Files.readAllLines(file)) {
            var row=mapper.readTree(line);
            if (row.has("failure")) break;
            if (!signature.equals(row.path("signature").asText()) || !row.has("result")
                    || !row.has("ms") || rows.size()>=questions.size()
                    || !questions.get(rows.size()).equals(mapper.treeToValue(row.get("case"),PolicyCases.Case.class)))
                throw new IllegalStateException("Incompatible checkpoint. Start a new benchmark run.");
            rows.add(line);
        }
        return rows;
    }
}
