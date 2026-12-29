package com.safora.bookings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Append-only booking audit log. No updated_at column.
 */
@Entity
@Table(name = "booking_events")
public class BookingEvent {

    @Id
    private UUID id;

    @Column(name = "booking_id", nullable = false)
    private UUID bookingId;

    @Column(name = "from_status")
    private String fromStatus;

    @Column(name = "to_status", nullable = false)
    private String toStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false)
    private BookingEventType eventType;

    @Column(name = "actor_id")
    private UUID actorId;

    @Column(name = "note")
    private String note;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", columnDefinition = "jsonb")
    private Map<String, Object> metadata;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected BookingEvent() {
    }

    public BookingEvent(UUID bookingId, String fromStatus, String toStatus, BookingEventType eventType,
                        UUID actorId, String note, Map<String, Object> metadata, Instant now) {
        this.id = UUID.randomUUID();
        this.bookingId = bookingId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.eventType = eventType;
        this.actorId = actorId;
        this.note = note;
        this.metadata = metadata;
        this.createdAt = now;
    }

    public UUID getId() { return id; }
    public UUID getBookingId() { return bookingId; }
    public String getFromStatus() { return fromStatus; }
    public String getToStatus() { return toStatus; }
    public BookingEventType getEventType() { return eventType; }
    public UUID getActorId() { return actorId; }
    public String getNote() { return note; }
    public Map<String, Object> getMetadata() { return metadata; }
    public Instant getCreatedAt() { return createdAt; }
}
