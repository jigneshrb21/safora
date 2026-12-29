package com.safora.bookings;

import com.safora.shops.ShopHours;
import com.safora.shops.ShopHoursRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Sleep-safe lazy expiry for overdue REQUESTED bookings.
 * Does not rely on a background scheduler (Render's free service sleeps).
 */
@Service
public class BookingExpiryService {

    public static final Duration ONLINE_OPEN_EXPIRY = Duration.ofMinutes(10);
    public static final Duration QR_EXPIRY = Duration.ofMinutes(10);

    private final BookingRepository bookingRepository;
    private final BookingEventRepository eventRepository;
    private final ShopHoursRepository shopHoursRepository;

    public BookingExpiryService(BookingRepository bookingRepository,
                                BookingEventRepository eventRepository,
                                ShopHoursRepository shopHoursRepository) {
        this.bookingRepository = bookingRepository;
        this.eventRepository = eventRepository;
        this.shopHoursRepository = shopHoursRepository;
    }

    /**
     * Call while holding the shop row lock (PESSIMISTIC_WRITE).
     */
    @Transactional
    public int expireOverdueForShop(UUID shopId, Instant now) {
        List<Booking> expired = bookingRepository.findExpiredRequestsForShop(shopId, now);
        if (expired.isEmpty()) {
            return 0;
        }
        for (Booking booking : expired) {
            String from = booking.getStatus().name();
            booking.reject(now);
            bookingRepository.save(booking);
            eventRepository.save(new BookingEvent(
                    booking.getId(), from, BookingStatus.REJECTED.name(),
                    BookingEventType.AUTO_REJECTED, null, "Request expired automatically.", null, now
            ));
        }
        bookingRepository.flush();
        return expired.size();
    }

    /**
     * Computes 10 minutes of shop opening time after createdAt in IST, capped at slotStart.
     */
    public Instant computeOnlineExpiry(UUID shopId, Instant createdAt, Instant slotStart) {
        List<ShopHours> hours = shopHoursRepository.findByShopIdOrderByWeekdayAsc(shopId);
        Instant fallback = createdAt.plus(ONLINE_OPEN_EXPIRY);
        if (hours.isEmpty()) {
            return min(fallback, slotStart);
        }

        Map<Integer, ShopHours> byWeekday = hours.stream()
                .collect(Collectors.toMap(h -> (int) h.getWeekday(), h -> h, (a, b) -> a));

        long remainingSeconds = ONLINE_OPEN_EXPIRY.toSeconds();
        ZonedDateTime cursor = createdAt.atZone(TokenGenerator.IST);
        LocalDate startDate = cursor.toLocalDate();

        for (int dayOffset = 0; dayOffset < 14; dayOffset++) {
            LocalDate day = startDate.plusDays(dayOffset);
            ShopHours h = byWeekday.get(day.getDayOfWeek().getValue());
            if (h == null || h.isClosed() || h.getOpensAt() == null || h.getClosesAt() == null) {
                continue;
            }
            ZonedDateTime openDt = day.atTime(h.getOpensAt()).atZone(TokenGenerator.IST);
            ZonedDateTime closeDt = day.atTime(h.getClosesAt()).atZone(TokenGenerator.IST);
            ZonedDateTime effectiveStart = dayOffset == 0 && cursor.isAfter(openDt) ? cursor : openDt;
            if (!effectiveStart.isBefore(closeDt)) {
                continue;
            }
            long availableSeconds = Duration.between(effectiveStart, closeDt).toSeconds();
            if (availableSeconds >= remainingSeconds) {
                return min(effectiveStart.plusSeconds(remainingSeconds).toInstant(), slotStart);
            }
            remainingSeconds -= availableSeconds;
        }
        return min(fallback, slotStart);
    }

    public Instant computeQrExpiry(Instant createdAt) {
        return createdAt.plus(QR_EXPIRY);
    }

    private static Instant min(Instant a, Instant b) {
        return a.isBefore(b) ? a : b;
    }
}
