package com.psar.ai.dto.response;

import com.psar.ai.service.action.Proposals;
import com.psar.ai.service.rag.Retriever;
import java.util.List;
import java.util.UUID;

public record ChatMessage(UUID id, UUID clientMessageId, long position, String role,
                          String language, String status, String text,
                          List<Retriever.Citation> citations, Proposals.Summary proposal) {}
