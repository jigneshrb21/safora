package com.safora.bookings;

import com.safora.config.SaforaProperties;
import com.safora.queue.QueueWaitEstimator;
import com.safora.services.VehicleType;
import com.safora.shops.ShopHours;
import com.safora.shops.ShopHoursRepository;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

class StartCodeAndExpiryUnitTest {

    private static SaforaProperties propsWithStartKey(String key) {
        return new SaforaProperties("test", "x", 900, 30, "y", "", true, "",
                "disabled", 300, 5, 15, "", "", "", 600, 300, 5_242_880L, key, "https://safora.example");
    }

    private static String randomKey(int bytes) {
        byte[] buf = new byte[bytes];
        new SecureRandom().nextBytes(buf);
        return Base64.getEncoder().encodeToString(buf);
    }

    @Test
    void startCodeServiceFailsFastWhenKeyMissingOrInvalid() {
        assertThatThrownBy(() -> new StartCodeService(propsWithStartKey("")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("START_CODE_KEY");
        assertThatThrownBy(() -> new StartCodeService(propsWithStartKey("not-base64!!!")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("START_CODE_KEY");
        assertThatThrownBy(() -> new StartCodeService(propsWithStartKey(randomKey(16))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes");
    }

    @Test
    void startCodeEncryptsDecryptsWithRandomIvAndMatchesExactFourDigits() {
        StartCodeService service = new StartCodeService(propsWithStartKey(randomKey(32)));
        String code = service.generateCode();
        assertThat(code).matches("^[0-9]{4}$");

        String enc1 = service.encrypt(code);
        String enc2 = service.encrypt(code);
        assertThat(enc1).isNotEqualTo(enc2).isNotEqualTo(code);
        assertThat(service.decrypt(enc1)).isEqualTo(code);
        assertThat(service.matches(enc1, code)).isTrue();
        assertThat(service.matches(enc1, "0000".equals(code) ? "0001" : "0000")).isFalse();
        assertThat(service.matches(enc1, "abcd")).isFalse();
    }

    @Test
    void onlineExpiryCountsOpenMinutesAcrossClosingAndClosedDaysAndCapsAtSlotStart() {
        UUID shopId = UUID.randomUUID();
        ShopHoursRepository hoursRepo = Mockito.mock(ShopHoursRepository.class);
        BookingRepository bookingRepo = Mockito.mock(BookingRepository.class);
        BookingEventRepository eventRepo = Mockito.mock(BookingEventRepository.class);

        Instant now = Instant.now();
        // Saturday (6): 09:00-20:00, Sunday (7): closed, Monday (1): 09:00-20:00
        when(hoursRepo.findByShopIdOrderByWeekdayAsc(shopId)).thenReturn(List.of(
                new ShopHours(shopId, (short) 1, LocalTime.of(9, 0), LocalTime.of(20, 0), false, now),
                new ShopHours(shopId, (short) 6, LocalTime.of(9, 0), LocalTime.of(20, 0), false, now),
                new ShopHours(shopId, (short) 7, null, null, true, now)
        ));

        BookingExpiryService expiry = new BookingExpiryService(bookingRepo, eventRepo, hoursRepo);

        // Saturday 2026-12-26 19:55 IST -> 5 min Sat + skip Sun + 5 min Mon 2026-12-28 09:05 IST
        Instant satLate = LocalDate.of(2026, 12, 26).atTime(19, 55).atZone(TokenGenerator.IST).toInstant();
        Instant monSlot = LocalDate.of(2026, 12, 28).atTime(12, 0).atZone(TokenGenerator.IST).toInstant();
        Instant expected = LocalDate.of(2026, 12, 28).atTime(9, 5).atZone(TokenGenerator.IST).toInstant();
        assertThat(expiry.computeOnlineExpiry(shopId, satLate, monSlot)).isEqualTo(expected);

        // Capped at slotStart when slot is earlier than 10 open minutes
        Instant earlySlot = LocalDate.of(2026, 12, 28).atTime(9, 2).atZone(TokenGenerator.IST).toInstant();
        assertThat(expiry.computeOnlineExpiry(shopId, satLate, earlySlot)).isEqualTo(earlySlot);
    }

    @Test
    void waitEstimatorHandlesOneTwoThreeBaysOverrunsAndBookedOnlineSlots() {
        CapacityService capacity = new CapacityService();
        QueueWaitEstimator estimator = new QueueWaitEstimator(capacity);
        UUID shopId = UUID.randomUUID();
        UUID svcId = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-29T06:00:00Z");

        // 1 bay: WASHING finishing at +20m, WAITING duration 30m -> earliest free +50m
        Booking washing1 = Booking.staffWalkIn(shopId, "A", null, svcId, VehicleType.HATCHBACK, "KA01AA0001",
                "W-01", LocalDate.of(2026, 12, 29), now.minusSeconds(600), now.plusSeconds(1200), 25000, 30, now.minusSeconds(600));
        washing1.startWashing(false, now.minusSeconds(600));
        Booking waiting1 = Booking.staffWalkIn(shopId, "B", null, svcId, VehicleType.HATCHBACK, "KA01AA0002",
                "W-02", LocalDate.of(2026, 12, 29), now, now.plusSeconds(1800), 25000, 30, now);

        assertThat(estimator.estimate(List.of(washing1, waiting1), 1, now))
                .isEqualTo(new QueueWaitEstimator.WaitRange(50, 60));

        // 2 bays with only 1 washing -> 1 bay free right now
        assertThat(estimator.estimate(List.of(washing1), 2, now))
                .isEqualTo(new QueueWaitEstimator.WaitRange(0, 10));

        // 3 bays all washing finishing at +10m, +20m, +30m -> earliest +10m
        Booking w2 = Booking.staffWalkIn(shopId, "C", null, svcId, VehicleType.SEDAN, "KA01AA0003",
                "W-03", LocalDate.of(2026, 12, 29), now.minusSeconds(600), now.plusSeconds(600), 30000, 20, now);
        w2.startWashing(false, now.minusSeconds(600));
        Booking w3 = Booking.staffWalkIn(shopId, "D", null, svcId, VehicleType.SUV, "KA01AA0004",
                "W-04", LocalDate.of(2026, 12, 29), now.minusSeconds(600), now.plusSeconds(1800), 40000, 40, now);
        w3.startWashing(false, now.minusSeconds(600));
        assertThat(estimator.estimate(List.of(washing1, w2, w3), 3, now))
                .isEqualTo(new QueueWaitEstimator.WaitRange(10, 20));

        // Overrun WASHING past slotEnd still blocks bay (5-15 range)
        Booking overrun = Booking.staffWalkIn(shopId, "E", null, svcId, VehicleType.BIKE, "KA01AA0005",
                "W-05", LocalDate.of(2026, 12, 29), now.minusSeconds(1800), now.minusSeconds(60), 10000, 15, now.minusSeconds(1800));
        overrun.startWashing(false, now.minusSeconds(1800));
        assertThat(estimator.estimate(List.of(overrun), 1, now))
                .isEqualTo(new QueueWaitEstimator.WaitRange(5, 15));
    }

    @Test
    void capacityServiceRespectsOverrunsLateGraceAndPendingQr() {
        CapacityService capacity = new CapacityService();
        UUID shopId = UUID.randomUUID();
        UUID svcId = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-29T06:00:00Z");

        // WASHING past slot_end still occupies bay
        Booking washingOverrun = Booking.staffWalkIn(shopId, "A", null, svcId, VehicleType.BIKE, "KA01AA0001",
                "W-01", LocalDate.of(2026, 12, 29), now.minusSeconds(1800), now.minusSeconds(10), 10000, 15, now.minusSeconds(1800));
        washingOverrun.startWashing(false, now.minusSeconds(1800));
        assertThat(capacity.fitsInCapacity(List.of(washingOverrun), 1, now, now.plusSeconds(900), null, true, now)).isFalse();

        // Late ACCEPTED (slotStart = now - 11 min, slotEnd = now + 19 min)
        Booking lateAccepted = Booking.onlineRequest(shopId, UUID.randomUUID(), svcId, VehicleType.HATCHBACK, "KA01AA0002",
                now.minusSeconds(660), now.plusSeconds(1140), 25000, 30, now.minusSeconds(1000), now.minusSeconds(1200));
        lateAccepted.accept("A-01", LocalDate.of(2026, 12, 29), "enc", now.minusSeconds(660), now.plusSeconds(1140), now.minusSeconds(1100));
        assertThat(capacity.fitsInCapacity(List.of(lateAccepted), 1, now, now.plusSeconds(900), null, false, now)).isFalse();
        assertThat(capacity.fitsInCapacity(List.of(lateAccepted), 1, now, now.plusSeconds(900), null, true, now)).isTrue();

        // Pending QR_WALK_IN does not hold capacity
        Booking pendingQr = Booking.qrWalkInRequest(shopId, "G", "9876500000", svcId, VehicleType.BIKE, "KA01AA0003",
                now, now.plusSeconds(900), 10000, 15, "hash", now.plusSeconds(600), now);
        assertThat(capacity.fitsInCapacity(List.of(pendingQr), 1, now, now.plusSeconds(900), null, false, now)).isTrue();
    }
}
