package com.safora.bookings;

import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Sweep-line bay capacity check with:
 * - Overrun protection: WASHING and WAITING keep occupying a bay past slot_end.
 * - Grace period: ACCEPTED bookings past slot_start + 10 min no longer block walk-ins.
 * - QR_WALK_IN REQUESTED bookings do not hold capacity until accepted.
 */
@Service
public class CapacityService {

    public static final Duration GRACE_PERIOD = Duration.ofMinutes(10);

    public boolean fitsInCapacity(List<Booking> activeBookings, int bays, Instant newStart, Instant newEnd,
                                  UUID excludeBookingId, boolean ignoreLateAccepted, Instant now) {
        List<long[]> events = new ArrayList<>();
        events.add(new long[]{newStart.toEpochMilli(), 1});
        events.add(new long[]{newEnd.toEpochMilli(), -1});

        for (Booking b : activeBookings) {
            if (excludeBookingId != null && excludeBookingId.equals(b.getId())) {
                continue;
            }
            Interval iv = effectiveInterval(b, ignoreLateAccepted, now);
            if (iv == null) {
                continue;
            }
            if (iv.startMs < newEnd.toEpochMilli() && iv.endMs > newStart.toEpochMilli()) {
                events.add(new long[]{iv.startMs, 1});
                events.add(new long[]{iv.endMs, -1});
            }
        }

        // End (-1) sorts before start (+1) at equal timestamps for half-open [start, end) intervals.
        events.sort(Comparator.comparingLong((long[] e) -> e[0]).thenComparingLong(e -> e[1]));
        int occupied = 0;
        for (long[] e : events) {
            occupied += (int) e[1];
            if (occupied > bays) {
                return false;
            }
        }
        return true;
    }

    private Interval effectiveInterval(Booking b, boolean ignoreLateAccepted, Instant now) {
        return switch (b.getStatus()) {
            case REQUESTED -> b.getSource() == BookingSource.ONLINE
                    ? new Interval(b.getSlotStart().toEpochMilli(), b.getSlotEnd().toEpochMilli())
                    : null;
            case ACCEPTED -> {
                if (ignoreLateAccepted && isPastGracePeriod(b, now)) {
                    yield null;
                }
                yield new Interval(b.getSlotStart().toEpochMilli(), b.getSlotEnd().toEpochMilli());
            }
            case WAITING -> {
                Instant end = b.getSlotEnd();
                Instant overrunEnd = now.plusSeconds(b.getDurationMin() * 60L);
                if (!end.isAfter(now)) {
                    end = overrunEnd;
                }
                yield new Interval(b.getSlotStart().toEpochMilli(), end.toEpochMilli());
            }
            case WASHING -> {
                Instant end = b.getSlotEnd();
                Instant minEnd = now.plusSeconds(60);
                if (!end.isAfter(now)) {
                    end = minEnd;
                }
                yield new Interval(b.getSlotStart().toEpochMilli(), end.toEpochMilli());
            }
            default -> null;
        };
    }

    public boolean isPastGracePeriod(Booking booking, Instant now) {
        Instant graceEnd = booking.getSlotStart().plus(GRACE_PERIOD);
        return !now.isBefore(graceEnd);
    }

    private record Interval(long startMs, long endMs) {
    }
}
