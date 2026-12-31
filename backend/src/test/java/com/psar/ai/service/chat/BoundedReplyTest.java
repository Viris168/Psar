package com.psar.ai.service.chat;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class BoundedReplyTest {
    @Test void firstSentenceBeforeCompletionWithoutLeakingDecimalOrCombiningTail() {
        var visible = new StringBuilder();
        var bounded = new BoundedReply(200,visible::append);
        bounded.accept("Size 1.");
        assertThat(visible.toString()).isEmpty();
        bounded.accept("5 GB. ទ");
        assertThat(visible.toString()).isEqualTo("Size 1.5 GB.");
        bounded.accept("ំនិញ។ ក");
        assertThat(visible.toString()).isEqualTo("Size 1.5 GB. ទំនិញ។");
        assertThatThrownBy(() -> bounded.accept("ា".repeat(400))).isInstanceOf(OutputBudget.Incomplete.class);
        assertThat(visible.toString()).isEqualTo("Size 1.5 GB. ទំនិញ។");
    }

    @Test void guidanceKeepsUserMessageAndOnlyUsesAvailableContext() {
        var prompt = java.util.List.<org.springframework.ai.chat.messages.Message>of(
                new org.springframework.ai.chat.messages.SystemMessage("Reply in Khmer."),
                new org.springframework.ai.chat.messages.UserMessage("តើ SSD មានន័យដូចម្តេច?"));
        var guided = OutputBudget.conciseDefinition(prompt,8192,"km");
        assertThat(guided.getFirst().getText()).contains("Reply in Khmer.","one short sentence","essential qualifications","Do not promise","។");
        assertThat(guided.getLast()).isSameAs(prompt.getLast());
        int used = prompt.stream().mapToInt(m -> TurnBudget.tokens(m.getText())).sum();
        assertThat(OutputBudget.conciseDefinition(prompt,used,"km")).isSameAs(prompt);
        var compare = OutputBudget.conciseComparison(prompt,8192,"km");
        assertThat(compare.getFirst().getText()).contains("Reply in Khmer.","two short sentences","practical difference","one per option","Qualify","។");
        assertThat(compare.getLast()).isSameAs(prompt.getLast());
        assertThat(OutputBudget.conciseComparison(prompt,used,"km")).isSameAs(prompt);
    }

    @Test void englishGuidanceStaysIndependentOfKhmerRules() {
        var prompt = java.util.List.<org.springframework.ai.chat.messages.Message>of(
                new org.springframework.ai.chat.messages.SystemMessage("Reply in English."),
                new org.springframework.ai.chat.messages.UserMessage("Compare pens and pencils."));
        assertThat(OutputBudget.conciseComparison(prompt,8192,"en").getFirst().getText())
                .contains("Compare both options").doesNotContain("Khmer","។");
        assertThat(OutputBudget.conciseDefinition(prompt,8192,"en").getFirst().getText())
                .contains("Define the term").doesNotContain("Khmer","។");
    }

    @Test void khmerOpeningIsReleasedOnlyAtItsBoundaryEvenIfSecondSentenceOverflows() {
        var visible = new StringBuilder();
        var bounded = new BoundedReply(200, visible::append);
        bounded.accept("កាបូបស្ពាយងាយយកឡើងជណ្តើរ");
        assertThat(visible.toString()).isEmpty();
        bounded.accept("។ វ៉ាលី");
        assertThat(visible.toString()).isEqualTo("កាបូបស្ពាយងាយយកឡើងជណ្តើរ។");
        assertThatThrownBy(() -> bounded.accept("កង់".repeat(500))).isInstanceOf(OutputBudget.Incomplete.class);
        assertThat(visible.toString()).isEqualTo("កាបូបស្ពាយងាយយកឡើងជណ្តើរ។");
    }
}
