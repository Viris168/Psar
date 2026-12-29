package com.psar.ai.service.memory;

import org.junit.jupiter.api.Test;
import java.util.List;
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
}
