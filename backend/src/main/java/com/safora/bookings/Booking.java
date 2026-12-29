package com.safora.bookings;

import com.safora.services.VehicleType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "bookings")
public class Booking {

    @Id
    private UUID id;

    @Column(name = "shop_id", nullable = false)
    private UUID shopId;

    @Column(name = "customer_id")
    private UUID customerId;

    @Column(name = "guest_name")
    private String guestName;

    @Column(name = "guest_phone")
    private String guestPhone;

    @Column(name = "service_id", nullable = false)
    private UUID serviceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "vehicle_type", nullable = false)
    private VehicleType vehicleType;

    @Column(name = "vehicle_number", nullable = false)
    private String vehicleNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false)
    private BookingSource source;

    @Column(name = "token")
    private String token;

    @Column(name = "token_date_ist")
    private LocalDate tokenDateIst;

    @Column(name = "slot_start", nullable = false)
    private Instant slotStart;

    @Column(name = "slot_end", nullable = false)
    private Instant slotEnd;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private BookingStatus status;

    @Column(name = "price_paise", nullable = false)
    private int pricePaise;

    @Column(name = "duration_min", nullable = false)
    private int durationMin;

    @Column(name = "start_code_encrypted")
    private String startCodeEncrypted;

    @Column(name = "start_code_attempts", nullable = false)
    private int startCodeAttempts;

    @Column(name = "start_code_bypassed", nullable = false)
    private boolean startCodeBypassed;

    @Column(name = "tracking_token_hash")
    private String trackingTokenHash;

    @Column(name = "request_expires_at")
    private Instant requestExpiresAt;

    @Column(name = "accepted_at")
    private Instant acceptedAt;

    @Column(name = "arrived_at")
    private Instant arrivedAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "paid_mode")
    private PaidMode paidMode;

    @Column(name = "cancelled_by_id")
    private UUID cancelledById;

    @Column(name = "cancel_reason")
    private String cancelReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Booking() {
    }

    public static Booking onlineRequest(UUID shopId, UUID customerId, UUID serviceId, VehicleType vehicleType,
                                        String vehicleNumber, Instant slotStart, Instant slotEnd,
                                        int pricePaise, int durationMin, Instant requestExpiresAt, Instant now) {
        Booking b = base(shopId, customerId, null, null, serviceId, vehicleType, vehicleNumber,
                BookingSource.ONLINE, slotStart, slotEnd, BookingStatus.REQUESTED, pricePaise, durationMin, now);
        b.requestExpiresAt = requestExpiresAt;
        return b;
    }

    public static Booking qrWalkInRequest(UUID shopId, String guestName, String guestPhone, UUID serviceId,
                                          VehicleType vehicleType, String vehicleNumber, Instant slotStart,
                                          Instant slotEnd, int pricePaise, int durationMin,
                                          String trackingTokenHash, Instant requestExpiresAt, Instant now) {
        Booking b = base(shopId, null, guestName, guestPhone, serviceId, vehicleType, vehicleNumber,
                BookingSource.QR_WALK_IN, slotStart, slotEnd, BookingStatus.REQUESTED, pricePaise, durationMin, now);
        b.trackingTokenHash = trackingTokenHash;
        b.requestExpiresAt = requestExpiresAt;
        return b;
    }

    public static Booking staffWalkIn(UUID shopId, String guestName, String guestPhone, UUID serviceId,
                                      VehicleType vehicleType, String vehicleNumber, String token,
                                      LocalDate tokenDateIst, Instant slotStart, Instant slotEnd,
                                      int pricePaise, int durationMin, Instant now) {
        Booking b = base(shopId, null, guestName, guestPhone, serviceId, vehicleType, vehicleNumber,
                BookingSource.STAFF_WALK_IN, slotStart, slotEnd, BookingStatus.WAITING, pricePaise, durationMin, now);
        b.token = token;
        b.tokenDateIst = tokenDateIst;
        b.acceptedAt = now;
        b.arrivedAt = now;
        return b;
    }

    private static Booking base(UUID shopId, UUID customerId, String guestName, String guestPhone,
                                UUID serviceId, VehicleType vehicleType, String vehicleNumber,
                                BookingSource source, Instant slotStart, Instant slotEnd,
                                BookingStatus status, int pricePaise, int durationMin, Instant now) {
        Booking b = new Booking();
        b.id = UUID.randomUUID();
        b.shopId = shopId;
        b.customerId = customerId;
        b.guestName = guestName;
        b.guestPhone = guestPhone;
        b.serviceId = serviceId;
        b.vehicleType = vehicleType;
        b.vehicleNumber = vehicleNumber;
        b.source = source;
        b.slotStart = slotStart;
        b.slotEnd = slotEnd;
        b.status = status;
        b.pricePaise = pricePaise;
        b.durationMin = durationMin;
        b.startCodeAttempts = 0;
        b.startCodeBypassed = false;
        b.createdAt = now;
        b.updatedAt = now;
        return b;
    }

    public void accept(String token, LocalDate tokenDateIst, String startCodeEncrypted,
                       Instant slotStart, Instant slotEnd, Instant now) {
        this.status = BookingStatus.ACCEPTED;
        this.token = token;
        this.tokenDateIst = tokenDateIst;
        this.startCodeEncrypted = startCodeEncrypted;
        this.slotStart = slotStart;
        this.slotEnd = slotEnd;
        this.acceptedAt = now;
        this.requestExpiresAt = null;
        this.updatedAt = now;
    }

    public void reject(Instant now) {
        this.status = BookingStatus.REJECTED;
        this.startCodeEncrypted = null;
        this.requestExpiresAt = null;
        this.updatedAt = now;
    }

    public void markArrived(Instant now) {
        this.status = BookingStatus.WAITING;
        this.arrivedAt = now;
        this.updatedAt = now;
    }

    public void startWashing(boolean bypassed, Instant now) {
        if (this.arrivedAt == null) {
            this.arrivedAt = now;
        }
        this.status = BookingStatus.WASHING;
        this.startedAt = now;
        this.startCodeBypassed = bypassed;
        this.startCodeEncrypted = null;
        this.updatedAt = now;
    }

    public void incrementStartCodeAttempts(Instant now) {
        this.startCodeAttempts += 1;
        this.updatedAt = now;
    }

    public void markDone(Instant now) {
        this.status = BookingStatus.DONE;
        this.finishedAt = now;
        this.startCodeEncrypted = null;
        this.updatedAt = now;
    }

    public void markPaid(PaidMode mode, Instant now) {
        this.status = BookingStatus.PAID;
        this.paidMode = mode;
        this.paidAt = now;
        this.startCodeEncrypted = null;
        this.updatedAt = now;
    }

    public void cancel(UUID cancelledById, String reason, Instant now) {
        this.status = BookingStatus.CANCELLED;
        this.cancelledById = cancelledById;
        this.cancelReason = reason;
        this.startCodeEncrypted = null;
        this.requestExpiresAt = null;
        this.updatedAt = now;
    }

    public void markNoShow(Instant now) {
        this.status = BookingStatus.NO_SHOW;
        this.startCodeEncrypted = null;
        this.updatedAt = now;
    }

    public void correctVehicle(VehicleType newType, int newPricePaise, int newDurationMin, Instant now) {
        this.vehicleType = newType;
        this.pricePaise = newPricePaise;
        this.durationMin = newDurationMin;
        this.slotEnd = this.slotStart.plusSeconds(newDurationMin * 60L);
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getShopId() { return shopId; }
    public UUID getCustomerId() { return customerId; }
    public String getGuestName() { return guestName; }
    public String getGuestPhone() { return guestPhone; }
    public UUID getServiceId() { return serviceId; }
    public VehicleType getVehicleType() { return vehicleType; }
    public String getVehicleNumber() { return vehicleNumber; }
    public BookingSource getSource() { return source; }
    public String getToken() { return token; }
    public LocalDate getTokenDateIst() { return tokenDateIst; }
    public Instant getSlotStart() { return slotStart; }
    public Instant getSlotEnd() { return slotEnd; }
    public BookingStatus getStatus() { return status; }
    public int getPricePaise() { return pricePaise; }
    public int getDurationMin() { return durationMin; }
    public String getStartCodeEncrypted() { return startCodeEncrypted; }
    public int getStartCodeAttempts() { return startCodeAttempts; }
    public boolean isStartCodeBypassed() { return startCodeBypassed; }
    public String getTrackingTokenHash() { return trackingTokenHash; }
    public Instant getRequestExpiresAt() { return requestExpiresAt; }
    public Instant getAcceptedAt() { return acceptedAt; }
    public Instant getArrivedAt() { return arrivedAt; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public Instant getPaidAt() { return paidAt; }
    public PaidMode getPaidMode() { return paidMode; }
    public UUID getCancelledById() { return cancelledById; }
    public String getCancelReason() { return cancelReason; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
