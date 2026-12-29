package com.safora.media;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShopDocumentRepository extends JpaRepository<ShopDocument, UUID> {
    List<ShopDocument> findByShopIdOrderByCreatedAtAsc(UUID shopId);
    Optional<ShopDocument> findByIdAndShopId(UUID id, UUID shopId);
    List<ShopDocument> findByShopIdAndKind(UUID shopId, DocumentKind kind);
    long countByShopId(UUID shopId);
    long countByShopIdAndKind(UUID shopId, DocumentKind kind);
    boolean existsByShopIdAndKind(UUID shopId, DocumentKind kind);
    boolean existsByImagekitFileId(String imagekitFileId);
}
