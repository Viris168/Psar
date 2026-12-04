package com.psar.catalog.repository;

import com.psar.catalog.entity.Favorite;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface FavoriteRepository extends JpaRepository<Favorite, Long> {

    /** Saved products, most recently saved first. */
    @Query("select f.productId from Favorite f where f.userId = :userId order by f.createdAt desc, f.id desc")
    List<Long> findProductIds(@Param("userId") Long userId);

    long countByUserId(Long userId);

    /** Saves the product unless it already is; saving twice (or two racing requests) is not an error. */
    @Modifying
    @Query(value = "INSERT INTO favorites (user_id, product_id, created_at) VALUES (:userId, :productId, NOW()) "
            + "ON CONFLICT (user_id, product_id) DO NOTHING", nativeQuery = true)
    void addIfMissing(@Param("userId") Long userId, @Param("productId") Long productId);

    @Modifying
    @Query("delete from Favorite f where f.userId = :userId and f.productId = :productId")
    void remove(@Param("userId") Long userId, @Param("productId") Long productId);
}
