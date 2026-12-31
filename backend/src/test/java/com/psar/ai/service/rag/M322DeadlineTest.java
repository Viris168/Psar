package com.psar.ai.service.rag;

import com.psar.ai.service.rag.Retriever.Citation;
import com.psar.ai.service.rag.Retriever.Passage;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class M322DeadlineTest {
    private final UUID doc=UUID.randomUUID();
    private Passage rule(String text) { return new Passage(new Citation(doc,0,"Terms",1),text); }

    @Test void arrivalAndReturnRequestAtBoundaryDoNotGuaranteeEligibility() {
        var passage=rule("SwiftPear SP45 return requests are due within 9 days from receipt.");
        String query="My SP45 arrived on 2024-02-26. Is a return request on 2024-03-06 on time, and what restrictions remain?";
        assertThat(PolicyDeadline.asksTiming(query)).isTrue();
        assertThat(PolicyDeadline.compare(query,List.of(rule("SP45 return window ends at 9 days from receipt.")),false))
                .hasValueSatisfying(answer->assertThat(answer).doesNotContain("on time under the stated inclusive limit"));
        assertThat(PolicyDeadline.compare(query,List.of(passage),false))
                .hasValueSatisfying(answer->assertThat(answer).contains("9 days equals the stated limit of 9 days [1]","on time under the stated inclusive limit","timing only"));
    }

    @Test void elapsedSinceReceiptAndDifferenceAreSupportedInBothLanguages() {
        var passage=rule("Return requests are due within 11 days from receipt.");
        String en="It has been 14 days since I received SP45. Would a return request now miss the cutoff?";
        assertThat(PolicyDeadline.asksTiming(en)).isTrue();
        assertThat(PolicyDeadline.compare(en,List.of(passage),false))
                .hasValueSatisfying(answer->assertThat(answer).contains("14 days exceeds the stated limit of 11 days [1] by 3 days"));
        assertThat(PolicyDeadline.compare("ទទួល SP45 បាន៨ថ្ងៃហើយ បើសុំបង្វិលថ្ងៃនេះហួសពេលឬនៅ?",List.of(passage),true))
                .hasValueSatisfying(answer->assertThat(answer).contains("8 ថ្ងៃ","11 ថ្ងៃ [1]","ខុសគ្នា 3 ថ្ងៃ"));
    }

    @Test void ambiguousDatesAndReceiptVersusDispatchAreNotCompared() {
        var receipt=rule("Returns within 9 days from receipt.");
        var dispatch=rule("Returns within 9 days of dispatch.");
        String dates="SP45 arrived on 2024-02-26. Return request on 2024-03-06?";
        assertThat(PolicyDeadline.compare(dates,List.of(dispatch),false)).isEmpty();
        assertThat(PolicyDeadline.compare(dates.replace("2024-03-06","2024-02-31"),List.of(receipt),false)).isEmpty();
        assertThat(PolicyDeadline.compare(dates+" Or 2024-03-07?",List.of(receipt),false)).isEmpty();
        assertThat(PolicyDeadline.compare("After 5 days from dispatch, can I return?",List.of(receipt),false)).isEmpty();
        assertThat(PolicyDeadline.compare("It has been 5 days since I received SP45.",List.of(dispatch),false)).isEmpty();
        assertThat(PolicyDeadline.compare("After 3 months from receipt?",List.of(receipt),false)).isEmpty();
    }
}
