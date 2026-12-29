package com.psar.ai.service.rag;

import com.psar.ai.service.tool.Actor;
import java.util.List;
import java.util.UUID;

public interface Retriever {
    record Citation(UUID documentId, int chunkIndex, String title, int page) {
        public Citation {
            if (chunkIndex < 0 || page < 1) throw new IllegalArgumentException("Invalid source location");
        }
    }
    record Passage(Citation source, String text) {}

    /** Filter current READY public versions and embedding model before ranking. */
    List<Passage> search(Actor actor, String query);

    interface Embeddings {
        float[] embed(String text);
    }
}
