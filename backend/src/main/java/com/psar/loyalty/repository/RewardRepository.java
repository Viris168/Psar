package com.psar.loyalty.repository;

import com.psar.loyalty.entity.Reward;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface RewardRepository extends JpaRepository<Reward, Long>, JpaSpecificationExecutor<Reward> {

    Optional<Reward> findByPublicId(UUID publicId);

    /**
     * Takes one from the stock if any is left (null stock = unlimited): 1 = taken, 0 = out of stock. The only way
     * stock goes down; the row lock is held until the redeeming transaction ends. Doesn't clear the persistence
     * context, so a loaded {@link Reward} keeps its old {@code stock}.
     */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE rewards SET stock = stock - 1, updated_at = NOW()
            WHERE id = :id AND (stock IS NULL OR stock > 0)
            """, nativeQuery = true)
    int takeOne(@Param("id") Long id);

    /** Admin: sets the stock (null = unlimited). */
    @Modifying(flushAutomatically = true)
    @Query(value = "UPDATE rewards SET stock = :stock, updated_at = NOW() WHERE id = :id", nativeQuery = true)
    int setStock(@Param("id") Long id, @Param("stock") Integer stock);
}
