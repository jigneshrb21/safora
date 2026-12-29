package com.safora.queue;

import com.safora.bookings.Booking;
import com.safora.bookings.BookingSource;
import com.safora.bookings.BookingStatus;
import com.safora.bookings.CapacityService;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Estimates wait time as a 10-minute range using bay next-free times from active washes,
 * waiting vehicles (in arrival/acceptance order), and upcoming booked slots.
 */
@Service
public class QueueWaitEstimator {

    private final CapacityService capacityService;

    public QueueWaitEstimator(CapacityService capacityService) {
        this.capacityService = capacityService;
    }

    public WaitRange estimate(List<Booking> activeBookings, int bays, Instant now) {
        if (bays <= 0) {
            return new WaitRange(0, 10);
        }
        long[] bayFreeMs = new long[bays];
        long nowMs = now.toEpochMilli();
        Arrays.fill(bayFreeMs, nowMs);

        // 1. Mark bays occupied by active WASHING bookings (overruns stay busy at least 1 more minute).
        List<Booking> washing = activeBookings.stream()
                .filter(b -> b.getStatus() == BookingStatus.WASHING)
                .sorted(Comparator.comparing(b -> b.getStartedAt() == null ? b.getSlotStart() : b.getStartedAt()))
                .toList();
        for (Booking b : washing) {
            int idx = earliestBayIndex(bayFreeMs);
            Instant end = b.getSlotEnd().isAfter(now) ? b.getSlotEnd() : now.plusSeconds(60);
            bayFreeMs[idx] = Math.max(bayFreeMs[idx], end.toEpochMilli());
        }

        // 2. Account for WAITING vehicles in order of arrival/acceptance.
        List<Booking> waiting = activeBookings.stream()
                .filter(b -> b.getStatus() == BookingStatus.WAITING)
                .sorted(Comparator.comparing(b -> b.getAcceptedAt() == null ? b.getCreatedAt() : b.getAcceptedAt()))
                .toList();
        List<Booking> bookedOnline = activeBookings.stream()
                .filter(b -> b.getSource() == BookingSource.ONLINE
                        && (b.getStatus() == BookingStatus.ACCEPTED || b.getStatus() == BookingStatus.REQUESTED)
                        && !capacityService.isPastGracePeriod(b, now))
                .sorted(Comparator.comparing(Booking::getSlotStart))
                .toList();

        for (Booking w : waiting) {
            int idx = earliestBayIndex(bayFreeMs);
            long startMs = bayFreeMs[idx];
            long durationMs = w.getDurationMin() * 60_000L;
            // Avoid delaying an upcoming booked online slot that starts within this wash window.
            for (Booking booked : bookedOnline) {
                if (booked.getSlotStart().toEpochMilli() >= startMs
                        && booked.getSlotStart().toEpochMilli() < startMs + durationMs
                        && allOtherBaysBusyAt(bayFreeMs, idx, booked.getSlotStart().toEpochMilli())) {
                    startMs = Math.max(startMs, booked.getSlotEnd().toEpochMilli());
                }
            }
            bayFreeMs[idx] = startMs + durationMs;
        }

        int earliestIdx = earliestBayIndex(bayFreeMs);
        long waitMin = Math.max(0, Duration.ofMillis(bayFreeMs[earliestIdx] - nowMs).toMinutes());
        int roundedMin = (int) (Math.floor(waitMin / 10.0) * 10);
        if (waitMin > 0 && roundedMin == 0) {
            return new WaitRange(5, 15);
        }
        return new WaitRange(roundedMin, roundedMin + 10);
    }

    private static int earliestBayIndex(long[] bayFreeMs) {
        int idx = 0;
        for (int i = 1; i < bayFreeMs.length; i++) {
            if (bayFreeMs[i] < bayFreeMs[idx]) {
                idx = i;
            }
        }
        return idx;
    }

    private static boolean allOtherBaysBusyAt(long[] bayFreeMs, int excludeIdx, long timeMs) {
        for (int i = 0; i < bayFreeMs.length; i++) {
            if (i != excludeIdx && bayFreeMs[i] <= timeMs) {
                return false;
            }
        }
        return true;
    }

    public record WaitRange(int min, int max) {
    }
}
