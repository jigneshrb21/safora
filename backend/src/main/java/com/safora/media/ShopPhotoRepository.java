package com.safora.media;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShopPhotoRepository extends JpaRepository<ShopPhoto, UUID> {
    List<ShopPhoto> findByShopIdOrderBySortOrderAscCreatedAtAsc(UUID shopId);
    List<ShopPhoto> findByShopIdInAndKind(Collection<UUID> shopIds, PhotoKind kind);
    Optional<ShopPhoto> findByIdAndShopId(UUID id, UUID shopId);
    Optional<ShopPhoto> findByShopIdAndKind(UUID shopId, PhotoKind kind);
    long countByShopId(UUID shopId);
    boolean existsByShopIdAndKind(UUID shopId, PhotoKind kind);
    boolean existsByImagekitFileId(String imagekitFileId);
}
