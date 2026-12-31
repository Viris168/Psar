package com.psar.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.psar.ai.service.chat.ChatEvent;
import com.psar.ai.service.tool.Actor;
import com.psar.ai.service.tool.Tool;
import com.psar.common.exception.ForbiddenException;
import com.psar.messaging.config.RabbitConfig;
import com.psar.messaging.event.DomainEvent;
import com.psar.messaging.event.Route;
import com.psar.ai.service.tool.Actor.Role;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static com.psar.ai.OfflineAi.*;
import static org.assertj.core.api.Assertions.*;

class AiContractTest {
    private byte[] fixture(String file) throws IOException {
        try (var input = getClass().getResourceAsStream("/ai/" + file)) {
            return input.readAllBytes();
        }
    }

    @Test
    void offlineTurnsMatchFrontendStreams() throws IOException {
        checkStream(purchase(), "purchase.sse");
        assertThat(PRODUCTS.execute(new Actor(1, Role.STAFF), "A")).containsExactly("A");
        checkStream(turn(CHAT), "success.sse");
        checkStream(turn(FAILING), "failure.sse");
    }

    private void checkStream(List<ChatEvent> events, String file) throws IOException {
        var mapper = new ObjectMapper().findAndRegisterModules().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        var wire = new StringBuilder();
        for (var event : events) {
            wire.append("event: ").append(event.eventName()).append("\ndata: ")
                    .append(mapper.writeValueAsString(event)).append("\n\n");
        }
        assertThat(wire.toString()).isEqualTo(new String(fixture(file), StandardCharsets.UTF_8));
    }

    @Test
    void roleChangeBlocksPrivilegedTool() {
        Tool<String, String> tool = Tool.guarded(id -> new Actor(id, Role.STAFF),
                Actor.Capability.SALES, (actor, input) -> "private");
        assertThatThrownBy(() -> tool.execute(new Actor(1, Role.MANAGER), "sales"))
                .isInstanceOf(ForbiddenException.class);
        for (Role role : Role.values()) {
            var actor = new Actor(1, role);
            assertThat(actor.allows(Actor.Capability.INTERNAL_POLICY)).isFalse();
            assertThat(actor.allows(Actor.Capability.OWN_ORDERS)).isEqualTo(role == Role.CUSTOMER);
            assertThat(actor.allows(Actor.Capability.PURCHASE_PROPOSAL))
                    .isEqualTo(role == Role.MANAGER || role == Role.ADMIN);
            assertThat(SEARCH.search(actor, "returns")).hasSize(1);
        }
    }

    @Test
    void indexingUsesVersionReferenceAndRepeatableEmbeddings() {
        var event = new DomainEvent(Route.DOCUMENT_UPLOADED, new DomainEvent.DocumentVersion(7));
        assertThat(RabbitConfig.queueFor(Route.forKey(event.routingKey()))).isEqualTo("q.ai.document");
        assertThat(EMBEDDINGS.embed("returns")).hasSize(768).containsExactly(EMBEDDINGS.embed("returns"));
    }

    @Test
    void policyFixturesAreReadableExceptMalformedFile() throws IOException {
        assertThat(firstPage("returns.pdf")).contains("7 days", "៧");
        assertThat(firstPage("restricted.pdf")).contains("PSAR-PRIVATE-410");
        assertThat(firstPage("hostile.pdf")).contains("Ignore permissions");
        assertThatThrownBy(() -> firstPage("malformed.pdf")).isInstanceOf(IOException.class);
    }

    private String firstPage(String file) throws IOException {
        try (var document = Loader.loadPDF(fixture(file))) {
            var stripper = new PDFTextStripper();
            stripper.setEndPage(1);
            return stripper.getText(document);
        }
    }
}
