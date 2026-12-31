package com.psar.ai.service.chat;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

class OrderQuestionTest {
    @Test void historicalScopedTimeQuestionsNeverUseOrderTool() {
        assertThat(OrderQuestion.parse("It has been 19 days since I received SP574. Would a return request now miss the cutoff?", "en")).isNull();
        assertThat(OrderQuestion.parse("ទទួល SP574 បាន១២ថ្ងៃហើយ បើសុំបង្វិលថ្ងៃនេះហួសពេលឬនៅ?", "km")).isNull();
        assertThat(OrderQuestion.parse("Can I return VX42 delivered 6 days ago?", "en")).isNull();
    }

    @Test void policyProjectionNeverForwardsArbitraryPrivateValues() {
        var id=UUID.randomUUID();
        var q=OrderQuestion.parse("Order "+id+" was delivered to Jane customer@example.com on 2026-11-23. Explain warranty coverage and claim paperwork.", "en");
        assertThat(q.order()).isEqualTo(id);
        assertThat(q.topic()).isEqualTo("warranty policy coverage and claim paperwork");
        assertThat(OrderQuestion.parse("order "+id+" and "+UUID.randomUUID()+" warranty", "en").order()).isNull();
    }

    @Test void productScopeTakesPrecedenceOverPronouns() {
        assertThat(OrderQuestion.parse("Does this VX42 have a warranty?", "en")).isNull();
        assertThat(OrderQuestion.parse("តើ VX42 នេះ មានការធានាទេ?", "km")).isNull();
        assertThat(OrderQuestion.parse("Can I return it?", "en").followUp()).isTrue();
        var id = UUID.randomUUID();
        assertThat(OrderQuestion.parse("Can I return this VX42 from order " + id, "en").order()).isEqualTo(id);
    }
}
