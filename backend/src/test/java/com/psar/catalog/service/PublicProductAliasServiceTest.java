package com.psar.catalog.service;

import com.psar.catalog.dto.response.PublicProductAlias;
import com.psar.catalog.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PublicProductAliasServiceTest {
    @Test void boundedExactPhraseCandidatesIncludeContiguousKhmerAndWholeEnglishNames() {
        String query="តើម៉ាស៊ីនកិនគ្រាប់មានធានាទេ Silver Oak SO63";
        var phrases=PublicProductAliasService.phrases(query);
        assertThat(phrases).contains("ម៉ាស៊ីនកិនគ្រាប់","silver oak","so63");
        assertThat(phrases).doesNotContain("ilver");
        assertThat(PublicProductAliasService.phrases("a".repeat(321))).isEmpty();
        var repo=mock(ProductRepository.class);
        var reference=new PublicProductAlias("SO63","Silver Oak","ម៉ាស៊ីនកិនគ្រាប់");
        when(repo.findPublicAliases(phrases,PageRequest.of(0,101))).thenReturn(List.of(reference));
        var service=new PublicProductAliasService(repo);
        assertThat(service.find(query)).containsExactly(reference);
        verify(repo).findPublicAliases(phrases,PageRequest.of(0,101));
        assertThat(service.find("a".repeat(321))).isEmpty();
        verifyNoMoreInteractions(repo);
    }
}
