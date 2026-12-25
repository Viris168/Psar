package com.psar.subscription.repository;

import com.psar.subscription.entity.SubscriptionStatus;
import com.psar.subscription.entity.UserSubscription;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Agents may add query methods; don't change these. */
public interface UserSubscriptionRepository extends JpaRepository<UserSubscription, Long>,
        JpaSpecificationExecutor<UserSubscription> {

    Optional<UserSubscription> findByPublicId(UUID publicId);

    Optional<UserSubscription> findByPublicIdAndUserId(UUID publicId, Long userId);

    Optional<UserSubscription> findByUserIdAndStatus(Long userId, SubscriptionStatus status);

    /** SELECT … FOR UPDATE, fresh. Payment confirmation locks the subscription first, then its payment. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from UserSubscription s where s.id = :id")
    Optional<UserSubscription> lockById(@Param("id") Long id);

    /**
     * Every row of this customer, locked (SELECT … FOR UPDATE, id order): two activations of one customer run
     * one after the other, so both can't stack on the same end date.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from UserSubscription s where s.userId = :userId order by s.id")
    List<UserSubscription> lockAllForUser(@Param("userId") Long userId);

    /** The end of this customer's last ACTIVE period (may be in the past if the expiry job hasn't run yet). */
    @Query("select max(s.endDate) from UserSubscription s where s.userId = :userId and s.status = com.psar.subscription.entity.SubscriptionStatus.ACTIVE")
    Optional<Instant> lastActiveEnd(@Param("userId") Long userId);

    /** The ACTIVE period covering {@code now}, if any (periods never overlap, so at most one). */
    @Query("""
            select s from UserSubscription s
            where s.userId = :userId and s.status = com.psar.subscription.entity.SubscriptionStatus.ACTIVE and s.startDate <= :now and s.endDate > :now""")
    Optional<UserSubscription> findCurrent(@Param("userId") Long userId, @Param("now") Instant now);

    /** Customers with an ACTIVE period covering {@code now}, by user id. */
    @Query(value = """
            select distinct s.userId from UserSubscription s
            where s.status = com.psar.subscription.entity.SubscriptionStatus.ACTIVE and s.startDate <= :now and s.endDate > :now
            order by s.userId""",
            countQuery = """
            select count(distinct s.userId) from UserSubscription s
            where s.status = com.psar.subscription.entity.SubscriptionStatus.ACTIVE and s.startDate <= :now and s.endDate > :now""")
    Page<Long> findMemberIds(@Param("now") Instant now, Pageable pageable);

    @Query("""
            select distinct s.userId from UserSubscription s
            where s.status = com.psar.subscription.entity.SubscriptionStatus.ACTIVE
            and s.startDate <= :now and s.endDate > :now and s.userId in :users""")
    Set<Long> membersIn(@Param("now") Instant now, @Param("users") List<Long> users);

    // ---- Agent A: buying, history, unpaid expiry ---------------------------------------------------

    /**
     * The id of the user's own period, without loading it: a {@link #lockById} that follows then reads the row
     * fresh (an entity already in the persistence context would not be refreshed by the locking query).
     */
    @Query("select s.id from UserSubscription s where s.publicId = :publicId and s.userId = :userId")
    Optional<Long> findIdByPublicIdAndUserId(@Param("publicId") UUID publicId, @Param("userId") Long userId);

    /** One customer's periods (history), in the page's order. */
    Page<UserSubscription> findByUserId(Long userId, Pageable pageable);

    /** Unpaid purchases past their payment deadline, for the unpaid-expiry job (each re-checked under its lock). */
    @Query("""
            select s.id from UserSubscription s
            where s.status = com.psar.subscription.entity.SubscriptionStatus.PENDING and s.expiresAt < :now
            order by s.id""")
    List<Long> findPendingIdsExpiredBefore(@Param("now") Instant now);

    // ---- Agent B: activation, expiry job, admin ---------------------------------------------------

    /**
     * Serializes every activation of one customer (a transaction-scoped PostgreSQL advisory lock, released at
     * commit / rollback). Activation can't use {@link #lockAllForUser}: payment confirmation already holds the
     * row lock of the period being paid, so two activations of one customer would each wait for the other's
     * row (a deadlock). Key (8, hashint8(user id)): any user id fits; two customers sharing a hash only wait for
     * each other, which is harmless.
     */
    @Query(value = "select count(*) from (select pg_advisory_xact_lock(8, hashint8(:userId))) l",
            nativeQuery = true)
    long lockActivationsOf(@Param("userId") Long userId);

    /** For locking: whose period this is, without loading the row into the persistence context. */
    @Query("select s.userId from UserSubscription s where s.publicId = :publicId")
    Optional<Long> findUserIdByPublicId(@Param("publicId") UUID publicId);

    /** Customers with an ACTIVE period that has ended ({@code end_date <= now}): the expiry job's work. */
    @Query("""
            select distinct s.userId from UserSubscription s
            where s.status = com.psar.subscription.entity.SubscriptionStatus.ACTIVE and s.endDate <= :now""")
    List<Long> findUserIdsWithEndedPeriods(@Param("now") Instant now);

    /**
     * Customers whose membership ends in {@code (now, until]} and who haven't been reminded: their last ACTIVE
     * period ends then (no later ACTIVE period) and its {@code reminder_sent_at} is empty.
     */
    @Query("""
            select distinct s.userId from UserSubscription s
            where s.status = com.psar.subscription.entity.SubscriptionStatus.ACTIVE
              and s.reminderSentAt is null and s.endDate > :now and s.endDate <= :until
              and not exists (select t.id from UserSubscription t
                              where t.userId = s.userId
                                and t.status = com.psar.subscription.entity.SubscriptionStatus.ACTIVE
                                and t.endDate > s.endDate)""")
    List<Long> findUserIdsDueReminder(@Param("now") Instant now, @Param("until") Instant until);
}
