package com.psar.delivery.service;

import com.psar.common.exception.BusinessRuleException;
import com.psar.common.exception.NotFoundException;
import com.psar.common.web.PageResponse;
import com.psar.delivery.dto.response.DeliveryCompanyResponse;
import com.psar.delivery.entity.DeliveryCompany;
import com.psar.delivery.repository.DeliveryCompanyRepository;
import com.psar.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeliveryCompanyServiceTest extends IntegrationTest {

    @Autowired
    private DeliveryCompanyService deliveryCompanyService;

    @Autowired
    private DeliveryCompanyRepository deliveryCompanyRepository;

    @Test
    void requireActiveId_activeCompany_returnsInternalId() {
        DeliveryCompany company = save("J&T Express", true);

        assertThat(deliveryCompanyService.requireActiveId(company.getPublicId())).isEqualTo(company.getId());
    }

    @Test
    void requireActiveId_inactiveCompany_throws() {
        DeliveryCompany company = save("Old Courier", false);

        assertThatThrownBy(() -> deliveryCompanyService.requireActiveId(company.getPublicId()))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void requireActiveId_missingOrNullId_throws() {
        assertThatThrownBy(() -> deliveryCompanyService.requireActiveId(UUID.randomUUID()))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> deliveryCompanyService.requireActiveId(null))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void deleteDeliveryCompany_softDeletes() {
        DeliveryCompany company = save("Soon Gone", true);

        deliveryCompanyService.delete(company.getPublicId());

        DeliveryCompany reloaded = deliveryCompanyRepository.findById(company.getId()).orElseThrow();
        assertThat(reloaded.isActive()).isFalse();
        assertThatThrownBy(() -> deliveryCompanyService.requireActiveId(company.getPublicId()))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void delete_missingCompany_throwsNotFound() {
        assertThatThrownBy(() -> deliveryCompanyService.delete(UUID.randomUUID()))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void listActive_hugePageSize_capsAt100AndExcludesInactive() {
        DeliveryCompany inactive = save("Inactive Listing", false);

        PageResponse<DeliveryCompanyResponse> page = deliveryCompanyService.listActive(
                PageRequest.of(0, 1000, Sort.by(Sort.Direction.DESC, "createdAt")));

        assertThat(page.size()).isEqualTo(100);
        assertThat(page.content()).allMatch(DeliveryCompanyResponse::active)
                .extracting(DeliveryCompanyResponse::publicId).doesNotContain(inactive.getPublicId());
    }

    private DeliveryCompany save(String name, boolean active) {
        DeliveryCompany company = new DeliveryCompany();
        company.setName(name);
        company.setActive(active);
        return deliveryCompanyRepository.save(company);
    }
}
