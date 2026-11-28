package com.psar.loyalty.repository;

import com.psar.loyalty.entity.PointTransaction;
import com.psar.loyalty.entity.PointTransactionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PointTransactionRepository extends JpaRepository<PointTransaction, Long> {

    /** History, newest first. */
    Page<PointTransaction> findAllByUserIdOrderByCreatedAtDescIdDesc(Long userId, Pageable pageable);

    /** What the balance must equal. */
    @Query("select coalesce(sum(t.points), 0) from PointTransaction t where t.userId = :userId")
    long sumPoints(@Param("userId") Long userId);

    Optional<PointTransaction> findByOrderIdAndType(Long orderId, PointTransactionType type);

    boolean existsByOrderIdAndType(Long orderId, PointTransactionType type);

    // ---- lots (Agent A) ----------------------------------------------------------------------------

    /** The user's lots with points left, the ones that expire first first (FIFO spending). */
    @Query("select t from PointTransaction t where t.userId = :userId and t.remaining > 0 "
            + "order by t.expiresAt asc, t.id asc")
    List<PointTransaction> findOpenLots(@Param("userId") Long userId);

    /** The user's lots with points left that expired at or before {@code now}. */
    @Query("select t from PointTransaction t where t.userId = :userId and t.remaining > 0 "
            + "and t.expiresAt <= :now order by t.expiresAt asc, t.id asc")
    List<PointTransaction> findExpiredLots(@Param("userId") Long userId, @Param("now") Instant now);

    /** Everyone who has expired lots with points left (the expiry job's work list). */
    @Query("select distinct t.userId from PointTransaction t where t.remaining > 0 and t.expiresAt <= :now")
    List<Long> findUserIdsWithExpiredLots(@Param("now") Instant now);

    /** The user's lots with points left that expire after {@code from} and at or before {@code to}. */
    @Query("select t from PointTransaction t where t.userId = :userId and t.remaining > 0 "
            + "and t.expiresAt > :from and t.expiresAt <= :to order by t.expiresAt asc, t.id asc")
    List<PointTransaction> findLotsExpiringBetween(@Param("userId") Long userId, @Param("from") Instant from,
                                                   @Param("to") Instant to);
}
