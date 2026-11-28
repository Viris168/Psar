package com.psar.loyalty.repository;

import com.psar.loyalty.entity.PointRule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface PointRuleRepository extends JpaRepository<PointRule, Long> {

    /** Highest minimum first: the first one the order amount is strictly greater than wins. */
    List<PointRule> findAllByActiveTrueOrderByMinAmountDesc();

    boolean existsByMinAmount(BigDecimal minAmount);

    /** NUMERIC equality, so 50 and 50.00 are the same rule. */
    Optional<PointRule> findByMinAmount(BigDecimal minAmount);

    boolean existsByMinAmountAndIdNot(BigDecimal minAmount, Long id);
}
