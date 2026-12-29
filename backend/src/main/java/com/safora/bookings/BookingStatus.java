package com.safora.bookings;

public enum BookingStatus {
    REQUESTED,
    ACCEPTED,
    WAITING,
    WASHING,
    DONE,
    PAID,
    REJECTED,
    CANCELLED,
    NO_SHOW;

    public boolean isActiveCapacityHolding() {
        return this == REQUESTED || this == ACCEPTED || this == WAITING || this == WASHING;
    }

    public boolean isBeforeWashing() {
        return this == REQUESTED || this == ACCEPTED || this == WAITING;
    }
}
