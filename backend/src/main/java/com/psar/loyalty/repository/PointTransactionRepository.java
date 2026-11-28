package com.psar.loyalty.repository;

import com.psar.loyalty.entity.PointTransaction;
import com.psar.loyalty.entity.PointTransactionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PointTransactionRepository extends JpaRepository<PointTransaction, Long> {

    /** History, newest first. */
    Page<PointTransaction> findAllByUserIdOrderByCreatedAtDescIdDesc(Long userId, Pageable pageable);

    /** What the balance must equal. */
    @Query("select coalesce(sum(t.points), 0) from PointTransaction t where t.userId = :userId")
    long sumPoints(@Param("userId") Long userId);

    Optional<PointTransaction> findByOrderIdAndType(Long orderId, PointTransactionType type);
}
