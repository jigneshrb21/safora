package com.safora.shops;

import com.safora.admin.Approval;
import com.safora.admin.ApprovalDecision;
import com.safora.admin.ApprovalRepository;
import com.safora.audit.AuditAction;
import com.safora.audit.AuditLogService;
import com.safora.bookings.Booking;
import com.safora.bookings.BookingExpiryService;
import com.safora.bookings.BookingRepository;
import com.safora.common.ApiException;
import com.safora.fees.ShopFeeRepository;
import com.safora.media.DocumentKind;
import com.safora.media.MediaDtos;
import com.safora.media.PhotoKind;
import com.safora.media.ShopDocumentRepository;
import com.safora.media.ShopPhoto;
import com.safora.media.ShopPhotoRepository;
import com.safora.queue.QueueWaitEstimator;
import com.safora.services.CatalogService;
import com.safora.services.ServiceDtos;
import com.safora.services.ServiceEntity;
import com.safora.services.ServicePrice;
import com.safora.services.ServicePriceRepository;
import com.safora.services.ServiceRepository;
import com.safora.services.VehicleType;
import com.safora.users.UserRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class ShopService {

    private static final Logger log = LoggerFactory.getLogger(ShopService.class);

    private final ShopRepository shopRepository;
    private final ShopHoursRepository shopHoursRepository;
    private final ShopStaffRepository shopStaffRepository;
    private final ShopPhotoRepository shopPhotoRepository;
    private final ShopDocumentRepository shopDocumentRepository;
    private final ServiceRepository serviceRepository;
    private final ServicePriceRepository servicePriceRepository;
    private final ApprovalRepository approvalRepository;
    private final ShopFeeRepository shopFeeRepository;
    private final BookingRepository bookingRepository;
    private final BookingExpiryService bookingExpiryService;
    private final QueueWaitEstimator queueWaitEstimator;
    private final CatalogService catalogService;
    private final AuditLogService auditLogService;
    private final JdbcTemplate jdbcTemplate;

    public ShopService(ShopRepository shopRepository,
                       ShopHoursRepository shopHoursRepository,
                       ShopStaffRepository shopStaffRepository,
                       ShopPhotoRepository shopPhotoRepository,
                       ShopDocumentRepository shopDocumentRepository,
                       ServiceRepository serviceRepository,
                       ServicePriceRepository servicePriceRepository,
                       ApprovalRepository approvalRepository,
                       ShopFeeRepository shopFeeRepository,
                       BookingRepository bookingRepository,
                       BookingExpiryService bookingExpiryService,
                       QueueWaitEstimator queueWaitEstimator,
                       CatalogService catalogService,
                       AuditLogService auditLogService,
                       JdbcTemplate jdbcTemplate) {
        this.shopRepository = shopRepository;
        this.shopHoursRepository = shopHoursRepository;
        this.shopStaffRepository = shopStaffRepository;
        this.shopPhotoRepository = shopPhotoRepository;
        this.shopDocumentRepository = shopDocumentRepository;
        this.serviceRepository = serviceRepository;
        this.servicePriceRepository = servicePriceRepository;
        this.approvalRepository = approvalRepository;
        this.shopFeeRepository = shopFeeRepository;
        this.bookingRepository = bookingRepository;
        this.bookingExpiryService = bookingExpiryService;
        this.queueWaitEstimator = queueWaitEstimator;
        this.catalogService = catalogService;
        this.auditLogService = auditLogService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public ShopDtos.OwnerShopSummaryResponse createShop(UUID ownerId, ShopDtos.CreateShopRequest request) {
        Instant now = Instant.now();
        String gstin = normalizeGstin(request.gstin());
        Shop shop = new Shop(
                ownerId, request.name().trim(), request.phone().trim(), request.address().trim(),
                request.city().trim(), request.pinCode().trim(), request.latitude(), request.longitude(),
                request.bays(), request.shopType(), gstin, now
        );
        shopRepository.save(shop);
        List<ShopHours> hours = saveHours(shop.getId(), request.hours(), now);
        return toOwnerSummary(shop, hours, false, null, null);
    }

    @Transactional
    public ShopDtos.OwnerShopSummaryResponse updateShop(UUID ownerId, UUID shopId,
                                                        ShopDtos.UpdateShopRequest request, String ipAddress) {
        Shop shop = shopRepository.findByIdForUpdate(shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found."));
        if (!shop.getOwnerId().equals(ownerId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not own this shop.");
        }

        if (request.bays() < shop.getBays()) {
            assertBayReductionSafe(shopId, request.bays());
        }

        String newName = request.name().trim();
        String newAddress = request.address().trim();
        String newPinCode = request.pinCode().trim();
        double newLat = request.latitude();
        double newLng = request.longitude();
        ShopType newType = request.shopType();

        List<String> materialChanges = new ArrayList<>();
        if (shop.getStatus() == ShopStatus.APPROVED) {
            if (!shop.getName().equals(newName)) materialChanges.add("name");
            if (!shop.getAddress().equals(newAddress)) materialChanges.add("address");
            if (!shop.getPinCode().equals(newPinCode)) materialChanges.add("pinCode");
            if (Double.compare(shop.getLatitude(), newLat) != 0 || Double.compare(shop.getLongitude(), newLng) != 0) {
                materialChanges.add("location");
            }
            if (shop.getShopType() != newType) materialChanges.add("shopType");
        }

        Instant now = Instant.now();
        shop.updateDetails(
                newName, request.phone().trim(), newAddress, request.city().trim(), newPinCode,
                newLat, newLng, request.bays(), newType, request.openState(), normalizeGstin(request.gstin()), now
        );

        if (!materialChanges.isEmpty()) {
            shop.updateStatus(ShopStatus.PENDING, now);
            auditLogService.record(ownerId, AuditAction.SHOP_REAPPROVAL_REQUIRED, null, shopId,
                    Map.of("changedFields", materialChanges), ipAddress);
        }

        shopRepository.save(shop);

        List<ShopHours> hours = request.hours() != null
                ? replaceHours(shopId, request.hours(), now)
                : shopHoursRepository.findByShopIdOrderByWeekdayAsc(shopId);

        boolean feeActive = shopFeeRepository.hasActiveFee(shopId, now);
        String rejection = latestRejectionReason(shopId, shop.getStatus());
        String statusReason = latestStatusReason(shopId, shop.getStatus());
        return toOwnerSummary(shop, hours, feeActive, rejection, statusReason);
    }

    @Transactional
    public ShopDtos.ShopOpenStateResponse updateOpenState(UUID actorId, UserRole role, UUID shopId,
                                                          ShopOpenState newState) {
        Shop shop = shopRepository.findByIdForUpdate(shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found."));
        boolean authorized;
        if (role == UserRole.OWNER) {
            authorized = shop.getOwnerId().equals(actorId);
        } else if (role == UserRole.STAFF) {
            authorized = shopStaffRepository.findByShopIdAndUserId(shopId, actorId)
                    .map(ShopStaff::isActive)
                    .orElse(false);
        } else {
            authorized = false;
        }
        if (!authorized) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not have access to this shop.");
        }

        ShopOpenState previous = shop.getOpenState();
        if (previous != newState) {
            shop.updateOpenState(newState, Instant.now());
            shopRepository.save(shop);
            log.info("Shop openState changed: shopId={}, actorId={}, actorRole={}, from={}, to={}",
                    shopId, actorId, role, previous, newState);
        }
        return new ShopDtos.ShopOpenStateResponse(shop.getId(), shop.getOpenState());
    }

    @Transactional(readOnly = true)
    public ShopDtos.ShopManageResponse getOwnerShopManage(UUID ownerId, UUID shopId) {
        Shop shop = shopRepository.findById(shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found."));
        if (!shop.getOwnerId().equals(ownerId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not own this shop.");
        }
        Instant now = Instant.now();
        boolean onlineEnabled = shopFeeRepository.hasActiveFee(shopId, now);
        List<ShopDtos.ShopHourResponse> hours = shopHoursRepository.findByShopIdOrderByWeekdayAsc(shopId).stream()
                .map(ShopDtos.ShopHourResponse::from).toList();
        List<ShopDtos.ManagePhotoResponse> photos = shopPhotoRepository
                .findByShopIdOrderBySortOrderAscCreatedAtAsc(shopId).stream()
                .map(ShopDtos.ManagePhotoResponse::from).toList();
        List<ServiceDtos.ServiceResponse> services = catalogService.listAllServicesForShop(shopId);
        String rejectionReason = latestRejectionReason(shopId, shop.getStatus());
        String statusReason = latestStatusReason(shopId, shop.getStatus());

        return new ShopDtos.ShopManageResponse(
                shop.getId(), shop.getName(), shop.getPhone(), shop.getAddress(), shop.getCity(),
                shop.getPinCode(), shop.getLatitude(), shop.getLongitude(), shop.getBays(),
                shop.getShopType(), shop.getStatus(), shop.getOpenState(), onlineEnabled,
                shop.getGstin(), rejectionReason, statusReason, hours, photos, services
        );
    }

    @Transactional
    public ShopDtos.ShopStatusResponse resubmitShop(UUID ownerId, UUID shopId) {
        Shop shop = shopRepository.findByIdForUpdate(shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found."));
        if (!shop.getOwnerId().equals(ownerId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not own this shop.");
        }
        if (shop.getStatus() != ShopStatus.REJECTED && shop.getStatus() != ShopStatus.PENDING) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION",
                    "Only REJECTED or PENDING shops can be submitted for review.");
        }

        assertSubmissionComplete(shop);
        shop.updateStatus(ShopStatus.PENDING, Instant.now());
        shopRepository.save(shop);
        return new ShopDtos.ShopStatusResponse(shop.getId(), shop.getStatus());
    }

    @Transactional(readOnly = true)
    public ShopDtos.OwnerShopListResponse listMyShops(UUID userId, boolean isOwner) {
        Instant now = Instant.now();
        List<Shop> shops;
        if (isOwner) {
            shops = shopRepository.findByOwnerIdOrderByCreatedAtDesc(userId);
        } else {
            shops = shopStaffRepository.findByUserIdAndActiveTrue(userId)
                    .flatMap(m -> shopRepository.findById(m.getShopId()))
                    .map(List::of)
                    .orElse(List.of());
        }
        if (shops.isEmpty()) {
            return new ShopDtos.OwnerShopListResponse(List.of());
        }
        Set<UUID> activeFees = shopFeeRepository.findShopIdsWithActiveFee(
                shops.stream().map(Shop::getId).toList(), now);
        List<ShopDtos.OwnerShopSummaryResponse> items = shops.stream()
                .map(s -> toOwnerSummary(
                        s,
                        shopHoursRepository.findByShopIdOrderByWeekdayAsc(s.getId()),
                        activeFees.contains(s.getId()),
                        latestRejectionReason(s.getId(), s.getStatus()),
                        latestStatusReason(s.getId(), s.getStatus())
                ))
                .toList();
        return new ShopDtos.OwnerShopListResponse(items);
    }

    @Transactional
    public ShopDtos.PagedShopsResponse listApprovedShops(Double lat, Double lng, String pinCode,
                                                         String q, VehicleType vehicle, String sort, int page, int size) {
        String normalizedPin = (pinCode == null || pinCode.isBlank()) ? null : pinCode.trim();
        if (normalizedPin != null && !normalizedPin.matches("^[0-9]{6}$")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "PIN code must be 6 digits.",
                    Map.of("pinCode", "Must be a 6-digit PIN code."));
        }
        String normalizedQuery = (q == null || q.isBlank()) ? null : q.trim();
        if (normalizedQuery != null && normalizedQuery.length() > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Search query is too long.",
                    Map.of("q", "Must be 100 characters or fewer."));
        }
        String pattern = normalizedQuery == null
                ? null
                : "%" + escapeLikePattern(normalizedQuery.toLowerCase(Locale.ROOT)) + "%";

        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        Instant now = Instant.now();

        List<Shop> shops = (normalizedPin == null && pattern == null)
                ? shopRepository.findByStatus(ShopStatus.APPROVED)
                : shopRepository.searchByStatusAndFilters(ShopStatus.APPROVED, normalizedPin, pattern);

        if (shops.isEmpty()) {
            return new ShopDtos.PagedShopsResponse(List.of(), safePage, safeSize, 0, 0);
        }

        List<UUID> shopIds = shops.stream().map(Shop::getId).toList();
        expireShopsWithOverdueRequests(shopIds, now);
        Set<UUID> activeFeeIds = shopFeeRepository.findShopIdsWithActiveFee(shopIds, now);
        Map<UUID, String> frontPhotoByShop = shopPhotoRepository.findByShopIdInAndKind(shopIds, PhotoKind.FRONT)
                .stream()
                .collect(Collectors.toMap(ShopPhoto::getShopId, ShopPhoto::getUrl, (a, b) -> a));

        Map<UUID, Integer> startingPriceByShop = computeStartingPrices(shopIds, vehicle);

        List<ShopDtos.ShopSummaryResponse> all = shops.stream()
                .filter(s -> vehicle == null || startingPriceByShop.containsKey(s.getId()))
                .map(s -> {
                    Double dist = (lat != null && lng != null)
                            ? roundTwoDecimals(haversineKm(lat, lng, s.getLatitude(), s.getLongitude()))
                            : null;
                    List<Booking> active = bookingRepository.findActiveForShop(s.getId());
                    QueueWaitEstimator.WaitRange waitRange = queueWaitEstimator.estimate(active, s.getBays(), now);
                    return new ShopDtos.ShopSummaryResponse(
                            s.getId(), s.getName(), s.getCity(), s.getPinCode(),
                            s.getLatitude(), s.getLongitude(), dist, s.getShopType(),
                            s.getOpenState(), activeFeeIds.contains(s.getId()),
                            startingPriceByShop.get(s.getId()),
                            waitRange,
                            frontPhotoByShop.get(s.getId())
                    );
                })
                .collect(Collectors.toCollection(ArrayList::new));

        String sortMode = sort == null ? "nearest" : sort.trim().toLowerCase(Locale.ROOT);
        if ("cheapest".equals(sortMode)) {
            all.sort(Comparator.comparing(ShopDtos.ShopSummaryResponse::startingPricePaise,
                    Comparator.nullsLast(Comparator.naturalOrder())));
        } else if ("shortest_wait".equals(sortMode)) {
            all.sort(Comparator.comparingInt(s -> s.waitRangeMin() == null ? Integer.MAX_VALUE : s.waitRangeMin().min()));
        } else if (lat != null && lng != null) {
            all.sort(Comparator.comparing(ShopDtos.ShopSummaryResponse::distanceKm,
                    Comparator.nullsLast(Comparator.naturalOrder())));
        } else {
            all.sort(Comparator.comparing(ShopDtos.ShopSummaryResponse::name, String.CASE_INSENSITIVE_ORDER));
        }

        int total = all.size();
        int fromIndex = Math.min(safePage * safeSize, total);
        int toIndex = Math.min(fromIndex + safeSize, total);
        int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / safeSize);

        return new ShopDtos.PagedShopsResponse(all.subList(fromIndex, toIndex), safePage, safeSize, total, totalPages);
    }

    @Transactional
    public ShopDtos.ShopDetailResponse getApprovedShopDetail(UUID shopId) {
        Instant now = Instant.now();
        Shop shop = shopRepository.findByIdAndStatus(shopId, ShopStatus.APPROVED)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found."));
        expireShopsWithOverdueRequests(List.of(shopId), now);
        boolean onlineEnabled = shopFeeRepository.hasActiveFee(shopId, now);
        List<ShopDtos.ShopHourResponse> hours = shopHoursRepository.findByShopIdOrderByWeekdayAsc(shopId).stream()
                .map(ShopDtos.ShopHourResponse::from).toList();
        List<MediaDtos.PhotoResponse> photos = shopPhotoRepository.findByShopIdOrderBySortOrderAscCreatedAtAsc(shopId)
                .stream().map(MediaDtos.PhotoResponse::from).toList();
        List<ServiceDtos.ServiceResponse> services = catalogService.listActiveServicesForShop(shopId);
        List<Booking> active = bookingRepository.findActiveForShop(shopId);
        QueueWaitEstimator.WaitRange waitRange = queueWaitEstimator.estimate(active, shop.getBays(), now);

        return new ShopDtos.ShopDetailResponse(
                shop.getId(), shop.getName(), shop.getPhone(), shop.getAddress(), shop.getCity(),
                shop.getPinCode(), shop.getLatitude(), shop.getLongitude(), shop.getBays(),
                shop.getShopType(), shop.getStatus(), shop.getOpenState(), onlineEnabled,
                shop.getGstin(), hours, photos, services, waitRange
        );
    }

    private void expireShopsWithOverdueRequests(List<UUID> shopIds, Instant now) {
        List<UUID> sorted = new ArrayList<>(shopIds);
        sorted.sort(UUID::compareTo);
        for (UUID shopId : sorted) {
            if (!bookingRepository.findExpiredRequestsForShop(shopId, now).isEmpty()) {
                if (shopRepository.findByIdForUpdate(shopId).isPresent()) {
                    bookingExpiryService.expireOverdueForShop(shopId, now);
                }
            }
        }
    }

    public void assertSubmissionComplete(Shop shop) {
        if (!shopPhotoRepository.existsByShopIdAndKind(shop.getId(), PhotoKind.FRONT)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MISSING_REQUIRED_DOCS",
                    "A FRONT shop photo is required before review/approval.");
        }
        if (!shopDocumentRepository.existsByShopIdAndKind(shop.getId(), DocumentKind.ADDRESS_PROOF)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MISSING_REQUIRED_DOCS",
                    "An ADDRESS_PROOF document is required before review/approval.");
        }
        if (!catalogService.hasMandatoryRates(shop.getId(), shop.getShopType())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MISSING_REQUIRED_DOCS",
                    "Mandatory service rates for shop type " + shop.getShopType() + " are incomplete.");
        }
    }

    private void assertBayReductionSafe(UUID shopId, int newBays) {
        List<long[]> intervals = jdbcTemplate.query(
                "SELECT extract(epoch from slot_start)::bigint, extract(epoch from slot_end)::bigint " +
                        "FROM bookings " +
                        "WHERE shop_id = ? " +
                        "AND slot_end > now() " +
                        "AND (status IN ('ACCEPTED', 'WAITING', 'WASHING') " +
                        "     OR (status = 'REQUESTED' AND source = 'ONLINE'))",
                (rs, rowNum) -> new long[]{rs.getLong(1), rs.getLong(2)},
                shopId
        );
        if (intervals.isEmpty()) {
            return;
        }
        List<long[]> events = new ArrayList<>(intervals.size() * 2);
        for (long[] iv : intervals) {
            events.add(new long[]{iv[0], 1});
            events.add(new long[]{iv[1], -1});
        }
        // End (-1) sorts before start (+1) at the same instant for half-open [start, end) intervals.
        events.sort(Comparator.comparingLong((long[] e) -> e[0]).thenComparingLong(e -> e[1]));
        int active = 0;
        for (long[] e : events) {
            active += (int) e[1];
            if (active > newBays) {
                throw new ApiException(HttpStatus.CONFLICT, "BAY_REDUCTION_CONFLICT",
                        "Lowering bays to " + newBays + " would leave current or future bookings without a bay.");
            }
        }
    }

    private Map<UUID, Integer> computeStartingPrices(List<UUID> shopIds, VehicleType vehicle) {
        Map<UUID, Integer> minPrices = new HashMap<>();
        for (UUID shopId : shopIds) {
            List<ServiceEntity> active = serviceRepository.findByShopIdAndActiveTrueOrderByCreatedAtAsc(shopId);
            if (active.isEmpty()) {
                continue;
            }
            List<UUID> serviceIds = active.stream().map(ServiceEntity::getId).toList();
            List<ServicePrice> prices = servicePriceRepository.findByServiceIdIn(serviceIds);
            prices.stream()
                    .filter(p -> vehicle == null || p.getVehicleType() == vehicle)
                    .mapToInt(ServicePrice::getPricePaise)
                    .min()
                    .ifPresent(min -> minPrices.put(shopId, min));
        }
        return minPrices;
    }

    private List<ShopHours> replaceHours(UUID shopId, List<ShopDtos.ShopHourInput> inputs, Instant now) {
        shopHoursRepository.deleteByShopId(shopId);
        shopHoursRepository.flush();
        return saveHours(shopId, inputs, now);
    }

    private List<ShopHours> saveHours(UUID shopId, List<ShopDtos.ShopHourInput> inputs, Instant now) {
        if (inputs == null || inputs.isEmpty()) {
            return List.of();
        }
        Set<Short> seen = new HashSet<>();
        List<ShopHours> entities = new ArrayList<>();
        for (ShopDtos.ShopHourInput h : inputs) {
            if (!seen.add(h.weekday())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                        "Duplicate weekday in shop hours: " + h.weekday());
            }
            if (h.closed()) {
                entities.add(new ShopHours(shopId, h.weekday(), null, null, true, now));
            } else {
                LocalTime opens = parseTime(h.opensAt(), "opensAt");
                LocalTime closes = parseTime(h.closesAt(), "closesAt");
                if (!closes.isAfter(opens)) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                            "closesAt must be after opensAt for weekday " + h.weekday() + ".");
                }
                entities.add(new ShopHours(shopId, h.weekday(), opens, closes, false, now));
            }
        }
        return shopHoursRepository.saveAll(entities);
    }

    private LocalTime parseTime(String value, String field) {
        try {
            return LocalTime.parse(value.trim());
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "Invalid time format for " + field + " (expected HH:mm).");
        }
    }

    private String latestRejectionReason(UUID shopId, ShopStatus status) {
        if (status != ShopStatus.REJECTED) {
            return null;
        }
        return approvalRepository.findFirstByShopIdOrderByCreatedAtDesc(shopId)
                .filter(a -> a.getDecision() == ApprovalDecision.REJECTED)
                .map(Approval::getReason)
                .orElse(null);
    }

    private String latestStatusReason(UUID shopId, ShopStatus status) {
        if (status != ShopStatus.REJECTED && status != ShopStatus.SUSPENDED) {
            return null;
        }
        ApprovalDecision expected = status == ShopStatus.REJECTED
                ? ApprovalDecision.REJECTED
                : ApprovalDecision.SUSPENDED;
        return approvalRepository.findFirstByShopIdOrderByCreatedAtDesc(shopId)
                .filter(a -> a.getDecision() == expected)
                .map(Approval::getReason)
                .orElse(null);
    }

    private ShopDtos.OwnerShopSummaryResponse toOwnerSummary(Shop s, List<ShopHours> hours,
                                                              boolean onlineEnabled, String rejectionReason,
                                                              String statusReason) {
        return new ShopDtos.OwnerShopSummaryResponse(
                s.getId(), s.getName(), s.getPhone(), s.getAddress(), s.getCity(), s.getPinCode(),
                s.getLatitude(), s.getLongitude(), s.getBays(), s.getShopType(), s.getStatus(),
                s.getOpenState(), s.getGstin(), onlineEnabled, rejectionReason, statusReason,
                hours.stream().map(ShopDtos.ShopHourResponse::from).toList()
        );
    }

    private static String escapeLikePattern(String value) {
        return value
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    private static String normalizeGstin(String gstin) {
        if (gstin == null || gstin.isBlank()) {
            return null;
        }
        return gstin.trim().toUpperCase(Locale.ROOT);
    }

    private static double haversineKm(double lat1, double lng1, double lat2, double lng2) {
        final double earthRadiusKm = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return earthRadiusKm * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private static double roundTwoDecimals(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
