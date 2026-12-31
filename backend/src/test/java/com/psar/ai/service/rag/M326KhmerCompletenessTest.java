package com.psar.ai.service.rag;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class M326KhmerCompletenessTest {
    @Test void exchangeListPreservesBothItemsAndExclusion() {
        var lines = KhmerPolicySummary.lines("Alto CT99 exchange\n- Required items: charger and cloth\n- Exceptions: wet sensor", 4);
        assertThat(lines).singleElement().asString().contains("ត្រូវភ្ជាប់ឆ្នាំងសាក និងក្រណាត់",
                "ឧបករណ៍ចាប់សញ្ញាសើមមិនអាចប្ដូរវិញបានទេ [4]");
    }

    @Test void separateClausesPreserveActionAndCitation() {
        assertThat(KhmerPolicySummary.lines("For an AB22 exchange, submit the lens cap.", 2))
                .containsExactly("ដើម្បីប្ដូរទំនិញ ត្រូវភ្ជាប់គម្របកែវថតមកជាមួយ [2]។");
        assertThat(KhmerPolicySummary.lines("A missing serial label invalidates an AB22 exchange.", 1))
                .containsExactly("ទំនិញដែលបាត់ស្លាកលេខស៊េរីមិនអាចប្ដូរវិញបានទេ [1]។");
    }

    @Test void claimLabelPreservesProofAndInsufficientAlternative() {
        assertThat(KhmerPolicySummary.lines("KN37 warranty claim: present the original sales invoice. A photocopy is insufficient.", 3))
                .singleElement().asString().contains("វិក្កយបត្រលក់ច្បាប់ដើម","ច្បាប់ថតចម្លងតែមួយមុខមិនគ្រប់គ្រាន់ទេ [3]");
    }

    @ParameterizedTest
    @ValueSource(strings={
            "AB22 exchange: bring the charger. A wet sensor disqualifies the return.",
            "AB22 exchange: bring the charger. A wet sensor does not disqualify the exchange.",
            "AB22 return: include the dock unless the box is sealed.",
            "AB22 exchange • Required items: cloth and unknown part • Exclusions: scratched glass",
            "AB22 exchange • Required items: cloth • Exclusions: scratched glass • Additional conditions apply",
            "AB22 exchange: bring the charger. Exceptions: broken clip.",
            "AB22 warranty claims: present the original invoice. A photocopy is sufficient.",
            "AB22 return: include the charger. XY77 return: include the dock.",
            "AB22 return: include the charger or dock.",
            "AB22 exchange: bring the charger. Bring the battery."
    })
    void unsafeOrIncompleteTranslationFallsBackToSource(String text) {
        assertThat(KhmerPolicySummary.lines(text,1)).isEmpty();
    }
}
