package com.safora.shops;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShopRepository extends JpaRepository<Shop, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Shop s WHERE s.id = :id")
    Optional<Shop> findByIdForUpdate(@Param("id") UUID id);

    List<Shop> findByOwnerIdOrderByCreatedAtDesc(UUID ownerId);

    Optional<Shop> findByIdAndStatus(UUID id, ShopStatus status);

    Page<Shop> findByStatusOrderByCreatedAtDesc(ShopStatus status, Pageable pageable);

    List<Shop> findByStatus(ShopStatus status);

    List<Shop> findByStatusAndPinCode(ShopStatus status, String pinCode);

    @Query("SELECT s FROM Shop s WHERE s.status = :status " +
            "AND (:pinCode IS NULL OR s.pinCode = :pinCode) " +
            "AND (:pattern IS NULL " +
            "     OR LOWER(s.name) LIKE :pattern ESCAPE '\\' " +
            "     OR LOWER(s.city) LIKE :pattern ESCAPE '\\' " +
            "     OR LOWER(s.address) LIKE :pattern ESCAPE '\\')")
    List<Shop> searchByStatusAndFilters(@Param("status") ShopStatus status,
                                        @Param("pinCode") String pinCode,
                                        @Param("pattern") String pattern);
}
