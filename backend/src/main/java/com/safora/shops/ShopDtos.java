package com.safora.shops;

import com.safora.media.MediaDtos;
import com.safora.media.PhotoKind;
import com.safora.media.ShopPhoto;
import com.safora.queue.QueueWaitEstimator;
import com.safora.services.ServiceDtos;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ShopDtos {

    private ShopDtos() {
    }

    public record ShopHourInput(
            @Min(1) @Max(7) short weekday,
            String opensAt,
            String closesAt,
            boolean closed
    ) {
    }

    public record ShopHourResponse(short weekday, String opensAt, String closesAt, boolean closed) {
        public static ShopHourResponse from(ShopHours h) {
            return new ShopHourResponse(
                    h.getWeekday(),
                    h.getOpensAt() == null ? null : h.getOpensAt().toString(),
                    h.getClosesAt() == null ? null : h.getClosesAt().toString(),
                    h.isClosed()
            );
        }
    }

    public record CreateShopRequest(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Pattern(regexp = "^[0-9]{10}$", message = "Must be a 10-digit number.") String phone,
            @NotBlank @Size(max = 300) String address,
            @NotBlank @Size(max = 100) String city,
            @NotBlank @Pattern(regexp = "^[0-9]{6}$", message = "Must be a 6-digit PIN code.") String pinCode,
            @DecimalMin("-90.0") @DecimalMax("90.0") double latitude,
            @DecimalMin("-180.0") @DecimalMax("180.0") double longitude,
            @Min(1) int bays,
            @NotNull ShopType shopType,
            @Size(max = 15) String gstin,
            @Valid List<ShopHourInput> hours
    ) {
    }

    public record UpdateShopRequest(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Pattern(regexp = "^[0-9]{10}$", message = "Must be a 10-digit number.") String phone,
            @NotBlank @Size(max = 300) String address,
            @NotBlank @Size(max = 100) String city,
            @NotBlank @Pattern(regexp = "^[0-9]{6}$", message = "Must be a 6-digit PIN code.") String pinCode,
            @DecimalMin("-90.0") @DecimalMax("90.0") double latitude,
            @DecimalMin("-180.0") @DecimalMax("180.0") double longitude,
            @Min(1) int bays,
            @NotNull ShopType shopType,
            ShopOpenState openState,
            @Size(max = 15) String gstin,
            @Valid List<ShopHourInput> hours
    ) {
    }

    public record ShopSummaryResponse(
            UUID id,
            String name,
            String city,
            String pinCode,
            double latitude,
            double longitude,
            Double distanceKm,
            ShopType shopType,
            ShopOpenState openState,
            boolean onlineBookingEnabled,
            Integer startingPricePaise,
            QueueWaitEstimator.WaitRange waitRangeMin,
            String frontPhotoUrl
    ) {
    }

    public record OwnerShopSummaryResponse(
            UUID id,
            String name,
            String phone,
            String address,
            String city,
            String pinCode,
            double latitude,
            double longitude,
            int bays,
            ShopType shopType,
            ShopStatus status,
            ShopOpenState openState,
            String gstin,
            boolean onlineBookingEnabled,
            String latestRejectionReason,
            String latestStatusReason,
            List<ShopHourResponse> hours
    ) {
    }

    public record ManagePhotoResponse(
            UUID id,
            PhotoKind kind,
            String url,
            String mimeType,
            Integer sizeBytes,
            int sortOrder,
            Instant createdAt
    ) {
        public static ManagePhotoResponse from(ShopPhoto photo) {
            return new ManagePhotoResponse(
                    photo.getId(), photo.getKind(), photo.getUrl(),
                    photo.getMimeType(), photo.getSizeBytes(), photo.getSortOrder(),
                    photo.getCreatedAt()
            );
        }
    }

    public record ShopManageResponse(
            UUID id,
            String name,
            String phone,
            String address,
            String city,
            String pinCode,
            double latitude,
            double longitude,
            int bays,
            ShopType shopType,
            ShopStatus status,
            ShopOpenState openState,
            boolean onlineBookingEnabled,
            String gstin,
            String latestRejectionReason,
            String latestStatusReason,
            List<ShopHourResponse> hours,
            List<ManagePhotoResponse> photos,
            List<ServiceDtos.ServiceResponse> services
    ) {
    }

    public record UpdateOpenStateRequest(@NotNull ShopOpenState openState) {
    }

    public record ShopOpenStateResponse(UUID id, ShopOpenState openState) {
    }

    public record OwnerShopListResponse(List<OwnerShopSummaryResponse> items) {
    }

    public record ShopDetailResponse(
            UUID id,
            String name,
            String phone,
            String address,
            String city,
            String pinCode,
            double latitude,
            double longitude,
            int bays,
            ShopType shopType,
            ShopStatus status,
            ShopOpenState openState,
            boolean onlineBookingEnabled,
            String gstin,
            List<ShopHourResponse> hours,
            List<MediaDtos.PhotoResponse> photos,
            List<ServiceDtos.ServiceResponse> services,
            QueueWaitEstimator.WaitRange waitRangeMin
    ) {
    }

    public record PagedShopsResponse(
            List<ShopSummaryResponse> items,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {
    }

    public record ShopStatusResponse(UUID id, ShopStatus status) {
    }

    public record StaffMemberResponse(
            UUID userId,
            String name,
            String phone,
            String email,
            boolean active,
            boolean mustChangePassword,
            Instant createdAt
    ) {
    }

    public record StaffListResponse(List<StaffMemberResponse> items) {
    }

    public record CreateStaffRequest(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Pattern(regexp = "^[0-9]{10}$", message = "Must be a 10-digit number.") String phone,
            String email,
            @NotBlank @Size(min = 8, max = 128) String temporaryPassword
    ) {
    }

    public record UpdateStaffRequest(
            Boolean active,
            @Size(min = 8, max = 128) String temporaryPassword
    ) {
    }
}
