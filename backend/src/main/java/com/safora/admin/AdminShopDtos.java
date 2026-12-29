package com.safora.admin;

import com.safora.media.MediaDtos;
import com.safora.services.ServiceDtos;
import com.safora.shops.ShopDtos;
import com.safora.shops.ShopOpenState;
import com.safora.shops.ShopStatus;
import com.safora.shops.ShopType;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AdminShopDtos {

    private AdminShopDtos() {
    }

    public record DecisionRequest(@NotNull ApprovalDecision decision, String reason) {
    }

    public record ApprovalResponse(
            UUID id,
            UUID adminId,
            ApprovalDecision decision,
            String reason,
            Instant createdAt
    ) {
        public static ApprovalResponse from(Approval a) {
            return new ApprovalResponse(a.getId(), a.getAdminId(), a.getDecision(), a.getReason(), a.getCreatedAt());
        }
    }

    public record AdminShopSummaryResponse(
            UUID id,
            String name,
            String phone,
            String city,
            String pinCode,
            ShopType shopType,
            ShopStatus status,
            ShopOpenState openState,
            boolean onlineBookingEnabled,
            Instant createdAt
    ) {
    }

    public record PagedAdminShopsResponse(
            List<AdminShopSummaryResponse> items,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {
    }

    public record OwnerContact(UUID id, String name, String phone, String email) {
    }

    public record AdminShopDetailResponse(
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
            OwnerContact owner,
            boolean onlineBookingEnabled,
            Instant feeValidTo,
            List<ShopDtos.ShopHourResponse> hours,
            List<MediaDtos.PhotoResponse> photos,
            List<MediaDtos.DocumentMetadataResponse> documents,
            List<ServiceDtos.ServiceResponse> services,
            List<ApprovalResponse> approvals
    ) {
    }

    public record DecisionResponse(UUID shopId, ShopStatus status, ApprovalResponse approval) {
    }
}
