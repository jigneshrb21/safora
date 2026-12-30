package com.safora.bookings;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.safora.queue.QueueWaitEstimator;
import com.safora.services.VehicleType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class BookingDtos {

    private BookingDtos() {
    }

    public record CreateOnlineBookingRequest(
            @NotNull UUID shopId,
            @NotNull UUID serviceId,
            @NotNull VehicleType vehicleType,
            @NotBlank @Size(max = 20) String vehicleNumber,
            @NotNull Instant slotStart
    ) {
    }

    public record CreateQrWalkInRequest(
            @NotNull UUID serviceId,
            @NotNull VehicleType vehicleType,
            @NotBlank @Size(max = 20) String vehicleNumber,
            @Size(max = 120) String guestName,
            @NotBlank @Pattern(regexp = "^[0-9]{10}$", message = "Must be a 10-digit number.") String guestPhone
    ) {
    }

    public record CreateStaffWalkInRequest(
            @NotNull UUID serviceId,
            @NotNull VehicleType vehicleType,
            @NotBlank @Size(max = 20) String vehicleNumber,
            @Size(max = 120) String guestName,
            @Pattern(regexp = "^$|^[0-9]{10}$", message = "Must be a 10-digit number.") String guestPhone
    ) {
    }

    public record CancelBookingRequest(String reason) {
    }

    public record RejectBookingRequest(String reason) {
    }

    public record CorrectVehicleRequest(
            @NotNull VehicleType vehicleType,
            @NotNull Boolean customerConfirmed,
            String note
    ) {
    }

    public record StartBookingRequest(
            String startCode,
            Boolean bypassStartCode,
            String reason
    ) {
    }

    public record PaidBookingRequest(@NotNull PaidMode paidMode) {
    }

    public record NoShowRequest(String note) {
    }

    public record SlotItem(Instant start, Instant end, boolean available) {
    }

    public record SlotsResponse(
            UUID shopId,
            UUID serviceId,
            VehicleType vehicleType,
            LocalDate date,
            int durationMin,
            int pricePaise,
            List<SlotItem> slots
    ) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record BookingEventResponse(
            UUID id,
            String fromStatus,
            String toStatus,
            BookingEventType eventType,
            UUID actorId,
            String note,
            Map<String, Object> metadata,
            Instant createdAt
    ) {
        public static BookingEventResponse from(BookingEvent e) {
            return new BookingEventResponse(
                    e.getId(), e.getFromStatus(), e.getToStatus(), e.getEventType(),
                    e.getActorId(), e.getNote(), e.getMetadata(), e.getCreatedAt()
            );
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record BookingResponse(
            UUID id,
            UUID shopId,
            String shopName,
            String shopPhone,
            UUID customerId,
            String guestName,
            String guestPhone,
            UUID serviceId,
            String serviceName,
            BookingSource source,
            BookingStatus status,
            String token,
            VehicleType vehicleType,
            String vehicleNumber,
            int pricePaise,
            int durationMin,
            Instant slotStart,
            Instant slotEnd,
            Instant requestExpiresAt,
            Instant acceptedAt,
            Instant arrivedAt,
            Instant startedAt,
            Instant finishedAt,
            Instant paidAt,
            PaidMode paidMode,
            UUID cancelledById,
            String cancelReason,
            boolean startCodeBypassed,
            Integer position,
            QueueWaitEstimator.WaitRange waitRangeMin,
            String startCode,
            Instant createdAt,
            List<BookingEventResponse> events
    ) {
    }

    public record PagedBookingsResponse(
            List<BookingResponse> items,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {
    }

    public record QrWalkInCreatedResponse(
            UUID id,
            BookingStatus status,
            String trackingToken,
            String trackingUrl,
            int pricePaise,
            int durationMin,
            Instant requestExpiresAt
    ) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PublicTrackingResponse(
            BookingStatus status,
            String token,
            String startCode,
            VehicleType vehicleType,
            String vehicleNumber,
            int pricePaise,
            int durationMin,
            Integer position,
            QueueWaitEstimator.WaitRange waitRangeMin,
            String shopName,
            String shopPhone,
            Instant requestExpiresAt
    ) {
    }

    public record StatusOnlyResponse(BookingStatus status) {
    }

    public record QueueResponse(
            UUID shopId,
            int bays,
            com.safora.shops.ShopOpenState openState,
            boolean onlineBookingEnabled,
            List<BookingResponse> requests,
            List<BookingResponse> accepted,
            List<BookingResponse> waiting,
            List<BookingResponse> washing,
            List<BookingResponse> done
    ) {
    }

    public record EarningsResponse(
            UUID shopId,
            LocalDate from,
            LocalDate to,
            int totalBookings,
            long totalPaise,
            Map<PaidMode, Long> byPaymentMode
    ) {
    }

    public record ShopQrResponse(UUID shopId, String walkInUrl) {
    }
}
