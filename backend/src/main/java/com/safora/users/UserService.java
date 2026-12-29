package com.safora.users;

import com.safora.auth.CryptoUtils;
import com.safora.auth.RefreshTokenService;
import com.safora.auth.UserMfaRepository;
import com.safora.bookings.Booking;
import com.safora.bookings.BookingEvent;
import com.safora.bookings.BookingEventRepository;
import com.safora.bookings.BookingEventType;
import com.safora.bookings.BookingExpiryService;
import com.safora.bookings.BookingRepository;
import com.safora.bookings.BookingStatus;
import com.safora.common.ApiException;
import com.safora.shops.ShopRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final RefreshTokenService refreshTokenService;
    private final UserMfaRepository userMfaRepository;
    private final BookingRepository bookingRepository;
    private final BookingEventRepository bookingEventRepository;
    private final BookingExpiryService bookingExpiryService;
    private final ShopRepository shopRepository;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;

    public UserService(UserRepository userRepository,
                       RefreshTokenService refreshTokenService,
                       UserMfaRepository userMfaRepository,
                       BookingRepository bookingRepository,
                       BookingEventRepository bookingEventRepository,
                       BookingExpiryService bookingExpiryService,
                       ShopRepository shopRepository,
                       PasswordEncoder passwordEncoder,
                       JdbcTemplate jdbcTemplate) {
        this.userRepository = userRepository;
        this.refreshTokenService = refreshTokenService;
        this.userMfaRepository = userMfaRepository;
        this.bookingRepository = bookingRepository;
        this.bookingEventRepository = bookingEventRepository;
        this.bookingExpiryService = bookingExpiryService;
        this.shopRepository = shopRepository;
        this.passwordEncoder = passwordEncoder;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(readOnly = true)
    public UserProfileResponse getProfile(UUID userId) {
        User user = userRepository.findById(userId)
                .filter(u -> u.getStatus() != UserStatus.DELETED)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentication is required."));
        UUID shopId = resolveShopId(user);
        return new UserProfileResponse(
                user.getId(), user.getName(), user.getPhone(), user.getEmail(),
                user.getRole(), user.getStatus(), user.isMustChangePassword(),
                user.getPrivacyAcceptedAt(), shopId
        );
    }

    private UUID resolveShopId(User user) {
        if (user.getRole() == UserRole.STAFF) {
            List<UUID> ids = jdbcTemplate.queryForList(
                    "SELECT shop_id FROM shop_staff WHERE user_id = ? AND active = true LIMIT 1",
                    UUID.class, user.getId());
            return ids.isEmpty() ? null : ids.getFirst();
        }
        if (user.getRole() == UserRole.OWNER) {
            List<UUID> ids = jdbcTemplate.queryForList(
                    "SELECT id FROM shops WHERE owner_id = ? ORDER BY created_at DESC LIMIT 1",
                    UUID.class, user.getId());
            return ids.isEmpty() ? null : ids.getFirst();
        }
        return null;
    }

    /**
     * Follows the global lock order: users -> (vehicle advisory) -> shops (asc UUID) -> bookings (asc UUID).
     */
    @Transactional
    public void deleteAndAnonymize(UUID userId) {
        // 1. Lock user row first to serialize with createOnlineBooking and prevent deadlocks.
        User user = userRepository.findByIdForUpdate(userId)
                .filter(u -> u.getStatus() != UserStatus.DELETED)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentication is required."));

        Instant now = Instant.now();
        // 2. Lock shops for this customer's active bookings in ascending UUID order.
        List<UUID> activeShopIds = jdbcTemplate.queryForList(
                "SELECT DISTINCT shop_id FROM bookings " +
                        "WHERE customer_id = ? AND status IN ('REQUESTED', 'ACCEPTED', 'WAITING', 'WASHING') " +
                        "ORDER BY shop_id ASC",
                UUID.class, userId);
        for (UUID shopId : activeShopIds) {
            if (shopRepository.findByIdForUpdate(shopId).isPresent()) {
                bookingExpiryService.expireOverdueForShop(shopId, now);
            }
        }

        if (bookingRepository.existsWashingByCustomer(userId)) {
            throw new ApiException(HttpStatus.CONFLICT, "CONFLICT",
                    "Cannot delete account while a booking is currently washing.");
        }

        // 3. Lock and cancel cancellable bookings in ascending UUID order.
        List<Booking> cancellable = bookingRepository.findCancellableByCustomer(userId).stream()
                .sorted(java.util.Comparator.comparing(Booking::getId))
                .toList();
        for (Booking b : cancellable) {
            Booking booking = bookingRepository.findByIdForUpdate(b.getId()).orElse(b);
            if (!booking.getStatus().isBeforeWashing()) {
                continue;
            }
            String from = booking.getStatus().name();
            booking.cancel(userId, "Account deleted.", now);
            bookingRepository.save(booking);
            bookingEventRepository.save(new BookingEvent(
                    booking.getId(), from, BookingStatus.CANCELLED.name(),
                    BookingEventType.STATUS_CHANGE, userId, "Cancelled due to account deletion.", null, now
            ));
        }

        refreshTokenService.revokeAllForUser(userId, now);
        userMfaRepository.deleteByUserId(userId);
        jdbcTemplate.update("DELETE FROM device_tokens WHERE user_id = ?", userId);
        jdbcTemplate.update("DELETE FROM vehicles WHERE customer_id = ?", userId);

        String unusableHash = passwordEncoder.encode(CryptoUtils.generateOpaqueToken());
        user.anonymize(unusableHash, now);
        userRepository.save(user);
    }
}
