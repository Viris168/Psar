package com.psar.ai.service.rag;

import com.psar.ai.service.rag.Retriever.Citation;
import com.psar.ai.service.rag.Retriever.Passage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class M324KhmerSummaryTest {
    private static String summary(String source) {
        return String.join("\n", KhmerPolicySummary.lines(source, 3));
    }

    @Test void replacementExceptionUsesSourcedPartAndReceiptAnchor() {
        String result = summary("Sky Pen XP82 returns are accepted within 9 days from receipt, except items with a replaced screen.");
        assertThat(result).contains("9 ថ្ងៃ គិតចាប់ពីថ្ងៃទទួលទំនិញ", "មិនអាចបង្វិល", "ប្ដូរអេក្រង់", "[3]").doesNotContain("ថ្ម");
        assertThat(summary("XR512 returns are allowed within 24 days from receipt, except units with a replaced battery."))
                .contains("24 ថ្ងៃ", "ប្ដូរថ្ម", "[3]");
    }

    @Test void eachPageKeepsItsOwnCitationAndEnglishHeadingIsUnchanged() {
        var id = UUID.randomUUID();
        var pages = List.of(
                new Passage(new Citation(id,0,"Source",1),"XR512 return requests must be submitted within 11 days from receipt."),
                new Passage(new Citation(id,1,"Source",2),"For a XR512 return, include the power adapter. A painted casing disqualifies the return."));
        assertThat(PolicyEvidence.heading(true,pages)).contains("11 ថ្ងៃ គិតចាប់ពីថ្ងៃទទួលទំនិញ [1]",
                "អាដាប់ទ័រផ្គត់ផ្គង់ថាមពល", "ស្រោមដែលបានលាបពណ៌មិនអាចបង្វិលវិញបានទេ [2]");
        assertThat(PolicyEvidence.heading(false,pages)).isEqualTo("Policy excerpts");
    }

    @Test void exchangeAndCoverageKeepBothNounsAndTheirPolarity() {
        assertThat(summary("DeltaLamp XS4 exchanges require the original filter and tank."))
                .contains("តម្រងដើម", "ធុងទឹក", "[3]");
        assertThat(summary("DeltaLamp XS4 warranty covers the switch and the base."))
                .contains("គ្របដណ្ដប់លើកុងតាក់ និងជើងទម្រ [3]").doesNotContain("មិន");
        assertThat(summary("The DeltaLamp XS4 warranty excludes shades and modified plugs."))
                .contains("មិនគ្របដណ្ដប់លើគម្របអំពូល និងឌុយភ្លើងដែលបានកែប្រែទេ [3]");
    }

    @Test void refundKeepsMethodBusinessDaysAndApprovalEvent() {
        assertThat(summary("IceBox AB24 refunds are issued as store credit within six business days of approval."))
                .contains("ឥណទានសម្រាប់ទិញទំនិញក្នុងហាង", "6 ថ្ងៃធ្វើការ", "បន្ទាប់ពីការអនុម័ត [3]");
        assertThat(summary("AB24 refunds are sent to the original debit card within 4 business days after approval."))
                .contains("កាតឥណពន្ធដើម", "4 ថ្ងៃធ្វើការ").doesNotContain("ក្នុងហាង");
    }

    @Test void durationServiceAndProofUseSourceSpecificDetails() {
        assertThat(summary("Mint Velo PX7 warranty coverage lasts 31 months from purchase."))
                .contains("31 ខែ គិតចាប់ពីថ្ងៃទិញ [3]");
        assertThat(summary("Mint Velo PX7 warranty repairs are handled at the east service desk on Tuesdays."))
                .contains("ខាងកើត", "ថ្ងៃអង្គារ [3]");
        assertThat(summary("To file a Mint Velo PX7 warranty claim, present the original sales invoice. A card slip alone is insufficient."))
                .contains("វិក្កយបត្រលក់ច្បាប់ដើម", "បង្កាន់ដៃបង់ប្រាក់តាមកាតតែមួយមុខមិនគ្រប់គ្រាន់ទេ [3]");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "No PX7 warranty covers the switch.",
            "PX7 warranty does not cover the switch.",
            "PX7 warranty covers the switch and the mystery widget.",
            "PX7 warranty covers the switch only if registered.",
            "PX7 warranty covers the switch. This clause is no longer in effect.",
            "PX7 warranty coverage lasts 8 months from dispatch.",
            "PX7 refunds are issued as store credit within several business days of approval.",
            "For a PX7 return, include the charger. A damaged carton disqualifies the return.",
            "For a PX7 return, include the charger. A painted casing does not disqualify the return.",
            "PX7 returns are allowed within 14 days from receipt, except items with a replaced charging port.",
            "PX7 returns are allowed within 14 days from receipt, except items with a replaced battery unless approved.",
            "To file a PX7 warranty claim, present the original invoice. A card slip alone is sufficient."
    })
    void unsupportedOrQualifiedClaimsProduceNoTranslation(String source) {
        assertThat(KhmerPolicySummary.lines(source,1)).isEmpty();
    }

    @Test void invalidCitationCannotBeEmitted() {
        String source = "PX7 warranty covers the switch.";
        assertThat(KhmerPolicySummary.lines(source,0)).isEmpty();
        assertThat(KhmerPolicySummary.lines(source,6)).isEmpty();
    }
}
