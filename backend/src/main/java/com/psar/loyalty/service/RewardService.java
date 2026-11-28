package com.psar.loyalty.service;

import com.psar.common.web.PageResponse;
import com.psar.loyalty.dto.response.RewardProductResponse;
import com.psar.loyalty.dto.response.RewardResponse;
import com.psar.loyalty.entity.Reward;
import com.psar.loyalty.mapper.RewardMapper;
import com.psar.loyalty.repository.RewardRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/** The public rewards catalog: active rewards, cheapest first; out-of-stock ones are shown as such. */
@Service
@RequiredArgsConstructor
public class RewardService {

    private static final Sort SORT = Sort.by(Sort.Order.asc("pointsCost"), Sort.Order.asc("id"));

    private final RewardRepository rewardRepository;
    private final RewardMapper rewardMapper;
    private final RewardProducts rewardProducts;

    /** The sort parameter is ignored (always cheapest first). */
    @Transactional(readOnly = true)
    public PageResponse<RewardResponse> listActive(Pageable pageable) {
        Specification<Reward> active = (root, query, cb) -> cb.isTrue(root.get("active"));
        Page<Reward> page = rewardRepository.findAll(active, PageRequest.of(pageable.getPageNumber(),
                Math.min(pageable.getPageSize(), AdminRewardService.MAX_PAGE_SIZE), SORT));
        Map<Long, RewardProductResponse> products = rewardProducts.describe(
                page.getContent().stream().map(Reward::getProductId).toList());
        return PageResponse.from(page.map(r -> rewardMapper.toPublicResponse(r, products.get(r.getProductId()))));
    }
}
