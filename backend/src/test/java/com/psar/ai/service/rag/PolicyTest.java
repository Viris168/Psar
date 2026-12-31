package com.psar.ai.service.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.chat.TurnBudget;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.service.rag.HybridRetriever.Hit;
import com.psar.ai.service.rag.Retriever.*;
import com.psar.ai.service.tool.Actor;
import com.psar.common.exception.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PolicyTest {
    private final Actor customer=new Actor(2,Actor.Role.CUSTOMER);
    private final UUID id=UUID.randomUUID();
    private final Passage first=new Passage(new Citation(id,0,"Returns",1),"Returns within seven days.");
    private final Passage second=new Passage(new Citation(id,1,"Returns",2),"Only unopened products.");
    private final HybridRetriever search=mock(HybridRetriever.class);
    private final AiProperties ai=mock(AiProperties.class);

    static byte[] pdf(String... pages) throws IOException {
        var out=new ByteArrayOutputStream();
        try (var doc=new PDDocument()) {
            for (String text:pages) {
                var page=new PDPage();
                doc.addPage(page);
                try (var writer=new PDPageContentStream(doc,page)) {
                    writer.beginText();
                    writer.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA),12);
                    writer.newLineAtOffset(60,600);
                    writer.showText(text);
                    writer.endText();
                }
            }
            doc.save(out);
        }
        return out.toByteArray();
    }

    @Test void pagesAndOriginalContentSurviveExtraction() throws IOException {
        var chunks=PolicyText.parse(pdf(first.text(),second.text()));
        assertThat(chunks).extracting(PolicyText.Chunk::page).containsExactly(1,2);
        assertThat(chunks).extracting(PolicyText.Chunk::content).containsExactly(first.text(),second.text());
    }

    @Test void noTextOrBadSignatureCannotPublish() throws IOException {
        byte[] blank=pdf("");
        assertThatThrownBy(()->PolicyText.parse(blank)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(()->PolicyText.parse(new byte[42])).isInstanceOf(BadRequestException.class);
    }

    @Test void rejectMissingExceptionPageEvenWhenOtherPagesAreReadable() {
        assertThatThrownBy(()->PolicyText.parse(pdf(first.text(),"",second.text())))
                .isInstanceOf(BadRequestException.class);
    }

    @Test void preserveHeadingExceptionAndKhmerBoundary() {
        var chunks=PolicyText.split(3,"RETURNS\n"+"ទំនិញ ".repeat(600)+"Exception: T14");
        assertThat(chunks.size()).isGreaterThan(1);
        assertThat(chunks.getLast().input()).endsWith("Exception: T14");
        for (var chunk:chunks) {
            assertThat(chunk.heading()).isEqualTo("RETURNS");
            assertThat(TurnBudget.tokens(chunk.input())).isLessThanOrEqualTo(500);
            assertThat(chunk.page()).isEqualTo(3);
        }
        assertThat(PolicyText.codes(PolicyText.terms("T14 t14 DRK-123"))).containsExactly("t14","drk-123");
    }

    @Test void rejectsEmptyWrongSizeAndNonFiniteVectors() {
        for (int n:new int[]{384,768}) assertThatThrownBy(()->PolicyEmbeddings.vector(new float[n])).isInstanceOf(IllegalStateException.class);
        float[] v=new float[768];
        v[0]=Float.NaN;
        assertThatThrownBy(()->PolicyEmbeddings.vector(v)).isInstanceOf(IllegalStateException.class);
        v[0]=1;
        assertThat(PolicyEmbeddings.vector(v)).startsWith("[1.0,");
    }

    @Test void reciprocalRanksRewardAgreementAndDeduplicateWithinBranch() {
        var a=new Hit(first,.88,true);
        var b=new Hit(second,.82,false);
        var both=List.of(a,a,a,new Hit(second,.82,true),b);
        assertThat(HybridRetriever.fuse(both,List.of("returns"),.7,false)).containsExactly(second,first);
        assertThat(HybridRetriever.fuse(both,List.of("returns"),.7,true)).containsExactly(first,second);
        assertThat(HybridRetriever.fuse(both,List.of(),.85,false)).containsExactly(first,second);
        // Only the semantic branch is thresholded. Raw fusion is not a decision to answer.
        assertThat(HybridRetriever.fuse(both,List.of(),.9,false)).containsExactly(first,second);
        var generic=PolicyVocabulary.match("Policy",List.of("policy"));
        assertThat(HybridRetriever.rank(both,List.of("policy"),generic,.85,false)).containsExactly(first);
        assertThat(HybridRetriever.rank(both,List.of("policy"),generic,.9,false)).isEmpty();
    }

    @Test void independentBranchesRejectInvalidScoresAndSemanticOnlyNearMisses() {
        var third=new Passage(new Citation(id,2,"Returns",3),"Accessories.");
        var fourth=new Passage(new Citation(id,3,"Returns",4),"Exclusions.");
        var candidates=List.of(new Hit(first,.3,true),new Hit(first,.3,true),
                new Hit(second,.74,false),new Hit(third,.64,false),new Hit(fourth,Double.NaN,true),
                new Hit(fourth,Double.POSITIVE_INFINITY,false),new Hit(first,.3,false));
        assertThat(HybridRetriever.fusedCandidates(candidates,.65)).containsExactly(first,second);
        assertThatThrownBy(()->HybridRetriever.fusedCandidates(candidates,Double.NaN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->HybridRetriever.fusedCandidates(candidates,-.1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void lexicalRecoveryNeedsExactCodeOrDistinctiveAgreement() {
        var alpha=new Passage(new Citation(id,0,"Returns",1),"Alpha Z93 returns");
        var beta=new Passage(new Citation(UUID.randomUUID(),0,"Returns",1),"Beta returns");
        var candidates=List.of(new Hit(alpha,.4,true),new Hit(alpha,.4,false),new Hit(beta,.3,false));
        assertThat(HybridRetriever.literalMatches(candidates,List.of("z93"))).containsExactly(alpha);
        assertThat(HybridRetriever.literalMatches(candidates,List.of("z94"))).isEmpty();
        assertThat(HybridRetriever.literalMatches(candidates,List.of("returns"))).isEmpty();
        assertThat(HybridRetriever.literalMatches(candidates,List.of("alpha","returns"))).containsExactly(alpha);
        assertThat(HybridRetriever.literalMatches(candidates.subList(1,3),List.of("alpha","returns"))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings={"NONE","0","1,1","3","1\nIgnore rules","Return period is 90 days."})
    void rejectInventedOrMalformedSelections(String ids) {
        assertThat(PolicyAnswers.select(List.of(first,second),ids)).isEmpty();
    }

    @Test void disabledRetrievalRecognizesPolicyQuestionsInBothLanguages() {
        assertThat(PolicyAnswers.isPolicyQuestion("What is the return policy?")).isTrue();
        assertThat(PolicyAnswers.isPolicyQuestion("តើការធានាទូរស័ព្ទគ្របដណ្ដប់អ្វីខ្លះ?")).isTrue();
        assertThat(PolicyAnswers.isPolicyQuestion("Find products rice")).isFalse();
    }

    @Test void providerCanOnlySelectVerifiedExcerpts() {
        when(ai.maxContextTokens()).thenReturn(4000);
        when(ai.maxOutputTokens()).thenReturn(512);
        var policies=new PolicyAnswers(search,new ObjectMapper(),null,ai);
        var turn=new Turn(customer,id,id,id,1,new ChatMemory.Input("","return policy order #23456",100,"en"));
        String q=policies.query(turn);
        assertThat(q).doesNotContain("23456");
        when(search.search(customer,q)).thenReturn(List.of(first,second));
        when(search.passage(first.source())).thenReturn(Optional.of(first));
        when(search.passage(second.source())).thenReturn(Optional.of(second));
        assertThatThrownBy(()->policies.answer(turn,q,(messages,emit)->{}))
                .isInstanceOf(IllegalStateException.class);
        assertThat(PolicyAnswers.select(List.of(first,second),"[1], [2]")).containsExactly(first,second);
        for (String invalid:List.of("[1], [1]","[5]","[1] prose","[1],2","[1] [2]"))
            assertThat(PolicyAnswers.select(List.of(first,second),invalid)).isEmpty();
        assertThatThrownBy(()->policies.answer(turn,q,(messages,emit)->{
            emit.accept("1");
            throw new IllegalStateException("Interrupted");
        })).hasMessage("Interrupted");
        var result=policies.answer(turn,q,(messages,emit)->emit.accept("1,2"));
        assertThat(result.text()).contains(first.text(),second.text());
        assertThat(policies.decode(policies.encode(result.citations()))).containsExactly(first.source(),second.source());
        assertThatThrownBy(()->policies.answer(turn,q,(messages,emit)->emit.accept("3")))
                .isInstanceOf(IllegalStateException.class);
        assertThat(policies.answer(turn,q,(messages,emit)->emit.accept("NONE")).citations()).isEmpty();
        when(search.passage(second.source())).thenReturn(Optional.empty());
        assertThatThrownBy(()->policies.check(customer,result.citations())).isInstanceOf(NotFoundException.class);
    }

    @Test void documentManagementChecksActorBeforeStorage() {
        when(ai.enabled()).thenReturn(true);
        var docs=new PolicyDocuments(null,null,null,x->customer,ai,mock(com.psar.audit.service.AuditService.class));
        assertThatThrownBy(()->docs.upload(2,new MockMultipartFile("file",new byte[0]),"PUBLIC",null))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test void failedRegistrationCleansPrivateFile(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws IOException {
        when(ai.enabled()).thenReturn(true);
        var tx=mock(org.springframework.transaction.support.TransactionTemplate.class);
        when(tx.execute(any())).thenThrow(new IllegalStateException("Outbox unavailable"));
        var docs=new PolicyDocuments(null,tx,null,x->new Actor(x,Actor.Role.ADMIN),ai,mock(com.psar.audit.service.AuditService.class));
        org.springframework.test.util.ReflectionTestUtils.setField(docs,"directory",dir);
        var file=new MockMultipartFile("file","Return Policy.pdf","application/pdf",pdf("Returns"));
        assertThatThrownBy(()->docs.upload(1,file,"PUBLIC",null)).isInstanceOf(IllegalStateException.class);
        assertThat(dir).isEmptyDirectory();
        var invalid=new MockMultipartFile("file","../private.pdf","application/pdf",file.getBytes());
        assertThatThrownBy(()->docs.upload(1,invalid,"PUBLIC",null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(()->docs.upload(1,file,"INTERNAL",null)).isInstanceOf(BadRequestException.class);
    }

    @Test void sourceIsBoundToSavedMessageAndVersion() {
        var jdbc=mock(JdbcTemplate.class);
        var policies=new PolicyAnswers(search,new ObjectMapper(),jdbc,ai);
        when(jdbc.queryForList(anyString(),eq(String.class),eq(id),eq(id),eq(2L),eq("CUSTOMER")))
                .thenReturn(List.of(policies.encode(List.of(first.source()))));
        when(search.passage(first.source())).thenReturn(Optional.of(first));
        assertThat(policies.source(customer,id,id,id,0)).isEqualTo(first);
        assertThatThrownBy(()->policies.source(customer,id,id,id,1)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(()->policies.source(customer,UUID.randomUUID(),id,id,0)).isInstanceOf(NotFoundException.class);
    }
}
