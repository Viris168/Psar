package com.psar.user.repository;

import com.psar.user.dto.response.DriverSummary;
import com.psar.user.entity.UserProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface UserProfileRepository extends JpaRepository<UserProfile, Long> {

    Optional<UserProfile> findByUserId(Long userId);

    /** One query for a whole page of users (admin list), instead of one per user. */
    List<UserProfile> findAllByUserIdIn(Collection<Long> userIds);

    /** Profile plus its user in one query (ProfileResponse needs email, role, publicId). */
    @Query("select p from UserProfile p join fetch p.user u where u.id = :userId")
    Optional<UserProfile> findByUserIdWithUser(@Param("userId") Long userId);

    /** Drivers: active STAFF whose position is "Driver" (any case). */
    @Query("""
            select u.id from UserProfile p join p.user u
            where u.active = true and u.role = com.psar.user.entity.Role.STAFF and lower(p.position) = 'driver'
            order by u.id""")
    List<Long> findActiveDriverIds();

    /** The same drivers with name and phone, by name. */
    @Query("""
            select new com.psar.user.dto.response.DriverSummary(u.id, u.publicId, p.fullName, p.phone)
            from UserProfile p join p.user u
            where u.active = true and u.role = com.psar.user.entity.Role.STAFF and lower(p.position) = 'driver'
            order by p.fullName, u.id""")
    List<DriverSummary> findActiveDrivers();

    // ---- points balance (only UserPointsService; see its comment) -------------------------------------

    /** Adds {@code delta} (±) unless the balance would go below 0: 1 = changed, 0 = not enough / no profile. */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE user_profiles SET points_balance = points_balance + :delta, updated_at = NOW()
            WHERE user_id = :userId AND points_balance + :delta >= 0
            """, nativeQuery = true)
    int changePoints(@Param("userId") Long userId, @Param("delta") int delta);

    @Query("select p.pointsBalance from UserProfile p where p.user.id = :userId")
    Optional<Integer> findPointsBalance(@Param("userId") Long userId);
}
