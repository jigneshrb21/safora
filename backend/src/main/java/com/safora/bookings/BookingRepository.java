package com.safora.bookings;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BookingRepository extends JpaRepository<Booking, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Booking b WHERE b.id = :id")
    Optional<Booking> findByIdForUpdate(@Param("id") UUID id);

    @Query("SELECT b.shopId FROM Booking b WHERE b.id = :id")
    Optional<UUID> findShopIdById(@Param("id") UUID id);

    @Query("SELECT b.id, b.shopId FROM Booking b WHERE b.trackingTokenHash = :trackingTokenHash")
    List<Object[]> findRefByTrackingTokenHash(@Param("trackingTokenHash") String trackingTokenHash);

    Optional<Booking> findByTrackingTokenHash(String trackingTokenHash);

    @Query("SELECT b FROM Booking b WHERE b.shopId = :shopId AND b.status = com.safora.bookings.BookingStatus.REQUESTED " +
            "AND b.requestExpiresAt <= :now")
    List<Booking> findExpiredRequestsForShop(@Param("shopId") UUID shopId, @Param("now") Instant now);

    @Query("SELECT DISTINCT b.shopId FROM Booking b WHERE b.customerId = :customerId " +
            "AND b.status = com.safora.bookings.BookingStatus.REQUESTED AND b.requestExpiresAt <= :now")
    List<UUID> findShopIdsWithExpiredRequestsForCustomer(@Param("customerId") UUID customerId, @Param("now") Instant now);

    @Query("SELECT b FROM Booking b WHERE b.shopId = :shopId " +
            "AND b.status IN ('REQUESTED', 'ACCEPTED', 'WAITING', 'WASHING')")
    List<Booking> findActiveForShop(@Param("shopId") UUID shopId);

    @Query("SELECT b FROM Booking b WHERE b.shopId = :shopId " +
            "AND b.status IN ('REQUESTED', 'ACCEPTED', 'WAITING', 'WASHING', 'DONE') " +
            "ORDER BY b.slotStart ASC, b.acceptedAt ASC")
    List<Booking> findQueueForShop(@Param("shopId") UUID shopId);

    @Query("SELECT b FROM Booking b WHERE b.shopId = :shopId " +
            "AND ((b.slotStart >= :dayStart AND b.slotStart < :dayEnd) " +
            "     OR b.status IN ('REQUESTED', 'ACCEPTED', 'WAITING', 'WASHING')) " +
            "ORDER BY b.slotStart ASC, b.acceptedAt ASC")
    List<Booking> findQueueForShopOnDay(@Param("shopId") UUID shopId,
                                        @Param("dayStart") Instant dayStart,
                                        @Param("dayEnd") Instant dayEnd);

    Page<Booking> findByCustomerIdOrderByCreatedAtDesc(UUID customerId, Pageable pageable);

    Page<Booking> findByCustomerIdAndStatusInOrderByCreatedAtDesc(UUID customerId,
                                                                  Collection<BookingStatus> statuses,
                                                                  Pageable pageable);

    @Query("SELECT COUNT(b) FROM Booking b WHERE b.customerId = :customerId " +
            "AND b.source = com.safora.bookings.BookingSource.ONLINE " +
            "AND b.status IN ('REQUESTED', 'ACCEPTED', 'WAITING', 'WASHING')")
    long countActiveOnlineByCustomer(@Param("customerId") UUID customerId);

    @Query("SELECT COUNT(b) > 0 FROM Booking b WHERE b.vehicleNumber = :vehicleNumber " +
            "AND b.status IN ('REQUESTED', 'ACCEPTED', 'WAITING', 'WASHING') " +
            "AND b.slotStart < :slotEnd AND b.slotEnd > :slotStart")
    boolean existsOverlappingActiveForVehicle(@Param("vehicleNumber") String vehicleNumber,
                                              @Param("slotStart") Instant slotStart,
                                              @Param("slotEnd") Instant slotEnd);

    @Query("SELECT COUNT(b) > 0 FROM Booking b WHERE b.shopId = :shopId " +
            "AND b.guestPhone = :guestPhone " +
            "AND b.source = com.safora.bookings.BookingSource.QR_WALK_IN " +
            "AND b.status = com.safora.bookings.BookingStatus.REQUESTED")
    boolean existsPendingQrByShopAndPhone(@Param("shopId") UUID shopId, @Param("guestPhone") String guestPhone);

    @Query("SELECT COUNT(b) > 0 FROM Booking b WHERE b.customerId = :customerId " +
            "AND b.status = com.safora.bookings.BookingStatus.WASHING")
    boolean existsWashingByCustomer(@Param("customerId") UUID customerId);

    @Query("SELECT b FROM Booking b WHERE b.customerId = :customerId " +
            "AND b.status IN ('REQUESTED', 'ACCEPTED', 'WAITING')")
    List<Booking> findCancellableByCustomer(@Param("customerId") UUID customerId);

    @Query("SELECT b FROM Booking b WHERE b.shopId = :shopId " +
            "AND b.status = com.safora.bookings.BookingStatus.PAID " +
            "AND b.paidAt >= :fromInclusive AND b.paidAt < :toExclusive")
    List<Booking> findPaidForShopInRange(@Param("shopId") UUID shopId,
                                         @Param("fromInclusive") Instant fromInclusive,
                                         @Param("toExclusive") Instant toExclusive);

    @Query("SELECT COUNT(b) FROM Booking b WHERE b.shopId = :shopId " +
            "AND b.status = com.safora.bookings.BookingStatus.WASHING")
    long countWashingByShop(@Param("shopId") UUID shopId);
}
