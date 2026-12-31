package com.psar.ai.service.memory;

import org.junit.jupiter.api.Test;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.tool.Actor;
import org.springframework.ai.chat.messages.Message;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

class PromptPrefixTest {
    @Test void sharedInstructionsAndHistory_precedeChangingData() {
        var en = ChatMemory.prepare("choose", "en", 2048);
        var km = ChatMemory.prepare("ជ្រើសរើស", "km", 2048);
        assertThat(en.system().replace("Reply in English.", "Reply in Khmer.")).isEqualTo(km.system());
        assertThat(km.system().strip()).endsWith("Reply in Khmer.");
        var history = List.of(new ChatMemory.Pair("laptop", "Which brand?"));
        var first = ContextBuilder.build(en, "workflow", "brand=A", history);
        var next = ContextBuilder.build(ChatMemory.prepare("next", "en", 2048), "workflow", "brand=B", history);
        assertThat(first.subList(0, 3)).usingRecursiveComparison().isEqualTo(next.subList(0, 3));
        assertThat(next.get(3).getText()).contains("brand=B").doesNotContain("brand=A");
        assertThat(next.getLast().getText()).isEqualTo("next");
    }

    @Test void twelveTurnShoppingConversation_preservesStablePrefixUntilHistoryRollsOver() {
        // Fixture answers represent completed *non-tool* exchanges. There is no
        // provider call or fabricated provider cache usage in this offline probe.
        String[][] exchanges = {
                {"I need a laptop for Java development.", "What is your budget in USD?"},
                {"800 USD", "Consider 16 GB of RAM and an SSD within your budget."},
                {"Compare 8 GB and 16 GB memory.", "16 GB gives larger IDEs and builds more room."},
                {"Can I use Docker too?", "Yes; prioritize enough memory for your containers."},
                {"Should I get a bigger SSD?", "Consider project files and container images."},
                {"Would a lighter laptop help?", "Weight matters if you carry it every day."},
                {"I also want a good keyboard.", "Try the key travel and layout if possible."},
                {"How about screen size?", "A bigger screen is useful when coding."},
                {"Which features would you prioritize?", "Memory, storage, keyboard and display."},
                {"What does a good battery mean?", "Check independent runtime measurements."},
                {"Can you compare those priorities again?", "Choose the trade-offs that suit your work."},
                {"Give me a brief buying checklist.", "Check memory, storage, display, input and battery."}
        };
        var memory = new MemoryManager(null, null, null, null, "product-search-v2");
        var history = new ArrayList<ChatMemory.Pair>();
        var chat = UUID.randomUUID();
        List<Message> prior = List.of();
        for (int i = 0; i < exchanges.length; i++) {
            var input = ChatMemory.prepare(exchanges[i][0], "en", 8192);
            var turn = new Turn(new Actor(1, Actor.Role.CUSTOMER), chat, UUID.randomUUID(), UUID.randomUUID(), 1, input);
            var prompt = ContextBuilder.build(input, memory.instructions(turn), "Changing optional state " + i, history);
            assertThat(prompt.getFirst().getText()).contains("For laptop searches ask for a missing budget once");
            assertThat(prompt.getLast().getText()).isEqualTo(exchanges[i][0]);
            assertThat(prompt.get(prompt.size() - 2).getText()).contains("Changing optional state " + i);
            if (i > 0) {
                // The default six-turn history grows for turns 1–7, then evicts
                // the oldest pair. Do not retain stale turns merely to get hits.
                int expectedPrefix = i <= 6 ? 1 + 2 * (i - 1) : 1;
                assertThat(sharedMessages(prior, prompt)).isEqualTo(expectedPrefix);
            }
            prior = prompt;
            history.addFirst(new ChatMemory.Pair(exchanges[i][0], exchanges[i][1]));
            if (history.size() > 6) history.removeLast();
        }
    }

    private static int sharedMessages(List<Message> first, List<Message> second) {
        int i = 0;
        while (i < Math.min(first.size(), second.size())
                && first.get(i).getMessageType() == second.get(i).getMessageType()
                && first.get(i).getText().equals(second.get(i).getText())) i++;
        return i;
    }
}
