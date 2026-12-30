package com.safora.bookings;

import com.safora.auth.CryptoUtils;
import com.safora.common.ApiException;
import com.safora.config.AuthUserPrincipal;
import com.safora.config.SaforaProperties;
import com.safora.fees.ShopFeeRepository;
import com.safora.queue.QueueWaitEstimator;
import com.safora.services.ServiceEntity;
import com.safora.services.ServicePrice;
import com.safora.services.ServicePriceRepository;
import com.safora.services.ServiceRepository;
import com.safora.services.VehicleType;
import com.safora.shops.Shop;
import com.safora.shops.ShopHours;
import com.safora.shops.ShopHoursRepository;
import com.safora.shops.ShopOpenState;
import com.safora.shops.ShopRepository;
import com.safora.shops.ShopStaffRepository;
import com.safora.shops.ShopStatus;
import com.safora.users.User;
import com.safora.users.UserRepository;
import com.safora.users.UserRole;
import com.safora.users.UserStatus;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

@Service
public class BookingService {

    public static final int MAX_BOOKING_DAYS_AHEAD = 3;
    public static final int SLOT_STEP_MINUTES = 15;
    public static final int MAX_ACTIVE_ONLINE_PER_CUSTOMER = 3;
    public static final int MAX_START_CODE_ATTEMPTS = 5;

    private static final List<BookingStatus> ACTIVE_STATUSES = List.of(
            BookingStatus.REQUESTED, BookingStatus.ACCEPTED, BookingStatus.WAITING, BookingStatus.WASHING);
    private static final List<BookingStatus> HISTORY_STATUSES = List.of(
            BookingStatus.DONE, BookingStatus.PAID, BookingStatus.REJECTED, BookingStatus.CANCELLED, BookingStatus.NO_SHOW);

    private final BookingRepository bookingRepository;
    private final BookingEventRepository eventRepository;
    private final ShopRepository shopRepository;
    private final ShopHoursRepository shopHoursRepository;
    private final ShopStaffRepository shopStaffRepository;
    private final ShopFeeRepository shopFeeRepository;
    private final ServiceRepository serviceRepository;
    private final ServicePriceRepository servicePriceRepository;
    private final BookingExpiryService expiryService;
    private final CapacityService capacityService;
    private final QueueWaitEstimator waitEstimator;
    private final TokenGenerator tokenGenerator;
    private final StartCodeService startCodeService;
    private final UserRepository userRepository;
    private final JdbcTemplate jdbcTemplate;
    private final SaforaProperties properties;

    public BookingService(BookingRepository bookingRepository,
                          BookingEventRepository eventRepository,
                          ShopRepository shopRepository,
                          ShopHoursRepository shopHoursRepository,
                          ShopStaffRepository shopStaffRepository,
                          ShopFeeRepository shopFeeRepository,
                          ServiceRepository serviceRepository,
                          ServicePriceRepository servicePriceRepository,
                          BookingExpiryService expiryService,
                          CapacityService capacityService,
                          QueueWaitEstimator waitEstimator,
                          TokenGenerator tokenGenerator,
                          StartCodeService startCodeService,
                          UserRepository userRepository,
                          JdbcTemplate jdbcTemplate,
                          SaforaProperties properties) {
        this.bookingRepository = bookingRepository;
        this.eventRepository = eventRepository;
        this.shopRepository = shopRepository;
        this.shopHoursRepository = shopHoursRepository;
        this.shopStaffRepository = shopStaffRepository;
        this.shopFeeRepository = shopFeeRepository;
        this.serviceRepository = serviceRepository;
        this.servicePriceRepository = servicePriceRepository;
        this.expiryService = expiryService;
        this.capacityService = capacityService;
        this.waitEstimator = waitEstimator;
        this.tokenGenerator = tokenGenerator;
        this.startCodeService = startCodeService;
        this.userRepository = userRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.properties = properties;
    }

    @Transactional
    public BookingDtos.SlotsResponse getSlots(UUID shopId, UUID serviceId, VehicleType vehicleType, LocalDate date) {
        Instant now = Instant.now();
        LocalDate todayIst = now.atZone(TokenGenerator.IST).toLocalDate();
        LocalDate targetDate = date == null ? todayIst : date;
        if (targetDate.isBefore(todayIst) || targetDate.isAfter(todayIst.plusDays(MAX_BOOKING_DAYS_AHEAD))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "Date must be between today and " + MAX_BOOKING_DAYS_AHEAD + " days ahead.",
                    Map.of("date", "Out of allowed booking window."));
        }

        Shop shop = lockApprovedShop(shopId);
        expiryService.expireOverdueForShop(shopId, now);

        ServicePrice price = resolveActiveServicePrice(shopId, serviceId, vehicleType);
        ShopHours hours = findHoursForDate(shopId, targetDate);
        if (hours == null || hours.isClosed() || hours.getOpensAt() == null || hours.getClosesAt() == null) {
            return new BookingDtos.SlotsResponse(shopId, serviceId, vehicleType, targetDate,
                    price.getDurationMin(), price.getPricePaise(), List.of());
        }

        List<Booking> active = bookingRepository.findActiveForShop(shopId);
        List<BookingDtos.SlotItem> slots = new ArrayList<>();
        ZonedDateTime openDt = targetDate.atTime(hours.getOpensAt()).atZone(TokenGenerator.IST);
        ZonedDateTime closeDt = targetDate.atTime(hours.getClosesAt()).atZone(TokenGenerator.IST);
        long durationSec = price.getDurationMin() * 60L;

        for (ZonedDateTime cursor = openDt; !cursor.plusSeconds(durationSec).isAfter(closeDt);
             cursor = cursor.plusMinutes(SLOT_STEP_MINUTES)) {
            Instant start = cursor.toInstant();
            if (!start.isAfter(now)) {
                // Never offer past time slots today.
                continue;
            }
            Instant end = start.plusSeconds(durationSec);
            boolean available = capacityService.fitsInCapacity(active, shop.getBays(), start, end, null, false, now);
            slots.add(new BookingDtos.SlotItem(start, end, available));
        }
        return new BookingDtos.SlotsResponse(shopId, serviceId, vehicleType, targetDate,
                price.getDurationMin(), price.getPricePaise(), slots);
    }

    /**
     * Global lock order across all booking/user flows to prevent deadlocks:
     *   1. users row (findByIdForUpdate)
     *   2. vehicle advisory lock (pg_advisory_xact_lock on normalized vehicle number)
     *   3. shops rows (findByIdForUpdate, ascending UUID order)
     *   4. bookings rows (findByIdForUpdate, ascending UUID order)
     */
    @Transactional
    public BookingDtos.BookingResponse createOnlineBooking(UUID customerId, BookingDtos.CreateOnlineBookingRequest req) {
        // 1. Lock customer user row first (serializes 3-booking limit and races with DELETE /users/me).
        User customer = userRepository.findByIdForUpdate(customerId)
                .filter(u -> u.getStatus() == UserStatus.ACTIVE)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED",
                        "Authentication is required."));

        // 2. Serialize concurrent bookings for the same vehicle number across ALL customers and shops.
        String vehicleNumber = normalizeVehicleNumber(req.vehicleNumber());
        jdbcTemplate.query(
                "SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
                rs -> null,
                "safora:vehicle:" + vehicleNumber
        );

        Instant now = Instant.now();

        // 3. Lock target shop plus any other shops where this customer has expired REQUESTED rows in ascending UUID order.
        Set<UUID> shopsToLock = new TreeSet<>();
        shopsToLock.add(req.shopId());
        shopsToLock.addAll(bookingRepository.findShopIdsWithExpiredRequestsForCustomer(customer.getId(), now));
        Shop shop = null;
        for (UUID id : shopsToLock) {
            Shop locked = shopRepository.findByIdForUpdate(id).orElse(null);
            if (locked != null) {
                expiryService.expireOverdueForShop(id, now);
                if (id.equals(req.shopId())) {
                    shop = locked;
                }
            }
        }
        if (shop == null || shop.getStatus() != ShopStatus.APPROVED) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found.");
        }
        if (shop.getOpenState() == ShopOpenState.CLOSED) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SHOP_CLOSED", "Shop is currently closed for new bookings.");
        }
        if (shop.getOpenState() == ShopOpenState.BUSY) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ONLINE_BOOKING_PAUSED",
                    "Online booking is paused while the shop is busy.");
        }
        if (!shopFeeRepository.hasActiveFee(shop.getId(), now)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ONLINE_BOOKING_PAUSED",
                    "Online booking is currently unavailable for this shop.");
        }

        validateOnlineSlotGrid(req.slotStart(), now);
        ServicePrice price = resolveActiveServicePrice(shop.getId(), req.serviceId(), req.vehicleType());
        Instant slotStart = req.slotStart();
        Instant slotEnd = slotStart.plusSeconds(price.getDurationMin() * 60L);
        assertWithinShopHours(shop.getId(), slotStart, slotEnd);

        if (bookingRepository.countActiveOnlineByCustomer(customer.getId()) >= MAX_ACTIVE_ONLINE_PER_CUSTOMER) {
            throw new ApiException(HttpStatus.CONFLICT, "BOOKING_LIMIT_EXCEEDED",
                    "You can have at most " + MAX_ACTIVE_ONLINE_PER_CUSTOMER + " active online bookings.");
        }
        if (bookingRepository.existsOverlappingActiveForVehicle(vehicleNumber, slotStart, slotEnd)) {
            throw new ApiException(HttpStatus.CONFLICT, "VEHICLE_TIME_CONFLICT",
                    "This vehicle already has an overlapping active booking.");
        }

        List<Booking> active = bookingRepository.findActiveForShop(shop.getId());
        if (!capacityService.fitsInCapacity(active, shop.getBays(), slotStart, slotEnd, null, false, now)) {
            throw new ApiException(HttpStatus.CONFLICT, "SLOT_FULL", "Selected slot is no longer available.");
        }

        Instant expiresAt = expiryService.computeOnlineExpiry(shop.getId(), now, slotStart);
        Booking booking = Booking.onlineRequest(
                shop.getId(), customer.getId(), req.serviceId(), req.vehicleType(), vehicleNumber,
                slotStart, slotEnd, price.getPricePaise(), price.getDurationMin(), expiresAt, now
        );
        bookingRepository.save(booking);
        eventRepository.save(new BookingEvent(
                booking.getId(), null, BookingStatus.REQUESTED.name(),
                BookingEventType.CREATED, customer.getId(), "Online booking requested.", null, now
        ));
        return toResponse(booking, shop, resolveServiceName(booking.getServiceId()), true, null, null, null);
    }

    @Transactional
    public BookingDtos.PagedBookingsResponse listMyBookings(UUID customerId, String scope, int page, int size) {
        Instant now = Instant.now();
        expireCustomerShops(customerId, now);

        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        String normalizedScope = scope == null ? "all" : scope.trim().toLowerCase(Locale.ROOT);
        PageRequest pageable = PageRequest.of(safePage, safeSize);

        Page<Booking> result = switch (normalizedScope) {
            case "active" -> bookingRepository.findByCustomerIdAndStatusInOrderByCreatedAtDesc(
                    customerId, ACTIVE_STATUSES, pageable);
            case "history" -> bookingRepository.findByCustomerIdAndStatusInOrderByCreatedAtDesc(
                    customerId, HISTORY_STATUSES, pageable);
            default -> bookingRepository.findByCustomerIdOrderByCreatedAtDesc(customerId, pageable);
        };

        List<Booking> content = result.getContent();
        if (content.isEmpty()) {
            return new BookingDtos.PagedBookingsResponse(
                    List.of(), result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
        }

        // Batch-fetch shop and service names once (zero N+1 queries).
        Set<UUID> shopIds = new TreeSet<>();
        Set<UUID> serviceIds = new TreeSet<>();
        for (Booking b : content) {
            shopIds.add(b.getShopId());
            serviceIds.add(b.getServiceId());
        }
        Map<UUID, Shop> shopsById = new LinkedHashMap<>();
        for (Shop s : shopRepository.findAllById(shopIds)) {
            shopsById.put(s.getId(), s);
        }
        Map<UUID, String> serviceNamesById = loadServiceNames(serviceIds);

        List<BookingDtos.BookingResponse> items = new ArrayList<>(content.size());
        for (Booking b : content) {
            Shop shop = shopsById.get(b.getShopId());
            QueueMetrics metrics = computeMetricsIfActive(b, shop, now);
            items.add(toResponse(b, shop, serviceNamesById.get(b.getServiceId()), true,
                    metrics.position(), metrics.waitRange(), null));
        }
        return new BookingDtos.PagedBookingsResponse(
                items, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
    }

    @Transactional
    public BookingDtos.BookingResponse getBookingDetail(AuthUserPrincipal principal, UUID bookingId) {
        UUID shopId = bookingRepository.findShopIdById(bookingId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Booking not found."));
        Shop shop = lockShop(shopId);
        Instant now = Instant.now();
        expiryService.expireOverdueForShop(shop.getId(), now);

        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Booking not found."));
        boolean isCustomerOwner = verifyViewAccess(principal, shop, booking);

        QueueMetrics metrics = computeMetricsIfActive(booking, shop, now);
        List<BookingDtos.BookingEventResponse> events = eventRepository.findByBookingIdOrderByCreatedAtAsc(bookingId)
                .stream().map(BookingDtos.BookingEventResponse::from).toList();
        return toResponse(booking, shop, resolveServiceName(booking.getServiceId()), isCustomerOwner,
                metrics.position(), metrics.waitRange(), events);
    }

    @Transactional
    public BookingDtos.BookingResponse cancelBooking(AuthUserPrincipal principal, UUID bookingId,
                                                     BookingDtos.CancelBookingRequest req) {
        UUID shopId = bookingRepository.findShopIdById(bookingId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Booking not found."));
        Shop shop = lockShop(shopId);
        Instant now = Instant.now();
        expiryService.expireOverdueForShop(shop.getId(), now);

        Booking booking = lockBooking(bookingId);
        boolean isCustomer = verifyViewAccess(principal, shop, booking);

        String reason = req == null ? null : trimOrNull(req.reason());
        if (!isCustomer && reason == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "A cancellation reason is required for shop staff and owners.",
                    Map.of("reason", "Required."));
        }
        if (!booking.getStatus().isBeforeWashing()) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION",
                    "Booking cannot be cancelled from status " + booking.getStatus() + ".");
        }

        String from = booking.getStatus().name();
        booking.cancel(principal.userId(), reason, now);
        bookingRepository.save(booking);
        eventRepository.save(new BookingEvent(
                booking.getId(), from, BookingStatus.CANCELLED.name(),
                BookingEventType.STATUS_CHANGE, principal.userId(), reason, null, now
        ));
        return toResponse(booking, shop, resolveServiceName(booking.getServiceId()), isCustomer, null, null, null);
    }

    @Transactional
    public BookingDtos.QrWalkInCreatedResponse createQrWalkIn(UUID shopId, BookingDtos.CreateQrWalkInRequest req) {
        Instant now = Instant.now();
        Shop shop = lockApprovedShop(shopId);
        expiryService.expireOverdueForShop(shopId, now);

        if (shop.getOpenState() == ShopOpenState.CLOSED) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SHOP_CLOSED",
                    "Shop is currently closed for new walk-in requests.");
        }

        String guestPhone = req.guestPhone().trim();
        if (bookingRepository.existsPendingQrByShopAndPhone(shopId, guestPhone)) {
            throw new ApiException(HttpStatus.CONFLICT, "PENDING_REQUEST_EXISTS",
                    "You already have a pending walk-in request at this shop.");
        }

        ServicePrice price = resolveActiveServicePrice(shopId, req.serviceId(), req.vehicleType());
        String vehicleNumber = normalizeVehicleNumber(req.vehicleNumber());
        String rawTrackingToken = CryptoUtils.generateOpaqueToken();
        String trackingHash = CryptoUtils.sha256Hex(rawTrackingToken);
        Instant slotEnd = now.plusSeconds(price.getDurationMin() * 60L);
        Instant expiresAt = expiryService.computeQrExpiry(now);

        Booking booking = Booking.qrWalkInRequest(
                shopId, trimOrNull(req.guestName()), guestPhone, req.serviceId(), req.vehicleType(),
                vehicleNumber, now, slotEnd, price.getPricePaise(), price.getDurationMin(),
                trackingHash, expiresAt, now
        );
        try {
            bookingRepository.saveAndFlush(booking);
        } catch (DataIntegrityViolationException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "PENDING_REQUEST_EXISTS",
                    "You already have a pending walk-in request at this shop.");
        }
        eventRepository.save(new BookingEvent(
                booking.getId(), null, BookingStatus.REQUESTED.name(),
                BookingEventType.CREATED, null, "QR walk-in requested.", null, now
        ));
        String trackingUrl = properties.publicWebBaseUrl() + "/track/" + rawTrackingToken;
        return new BookingDtos.QrWalkInCreatedResponse(
                booking.getId(), booking.getStatus(), rawTrackingToken, trackingUrl,
                booking.getPricePaise(), booking.getDurationMin(), booking.getRequestExpiresAt()
        );
    }

    @Transactional
    public BookingDtos.PublicTrackingResponse trackByToken(String trackingToken) {
        String hash = CryptoUtils.sha256Hex(trackingToken);
        List<Object[]> refs = bookingRepository.findRefByTrackingTokenHash(hash);
        if (refs.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Booking not found.");
        }
        UUID bookingId = (UUID) refs.getFirst()[0];
        UUID shopId = (UUID) refs.getFirst()[1];
        Shop shop = lockShop(shopId);
        Instant now = Instant.now();
        expiryService.expireOverdueForShop(shop.getId(), now);

        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Booking not found."));
        QueueMetrics metrics = computeMetricsIfActive(booking, shop, now);
        String startCode = visibleStartCode(booking, true);

        return new BookingDtos.PublicTrackingResponse(
                booking.getStatus(), booking.getToken(), startCode, booking.getVehicleType(),
                booking.getVehicleNumber(), booking.getPricePaise(), booking.getDurationMin(),
                metrics.position(), metrics.waitRange(), shop.getName(), shop.getPhone(),
                booking.getRequestExpiresAt()
        );
    }

    @Transactional
    public BookingDtos.StatusOnlyResponse cancelByToken(String trackingToken) {
        String hash = CryptoUtils.sha256Hex(trackingToken);
        List<Object[]> refs = bookingRepository.findRefByTrackingTokenHash(hash);
        if (refs.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Booking not found.");
        }
        UUID bookingId = (UUID) refs.getFirst()[0];
        UUID shopId = (UUID) refs.getFirst()[1];
        Shop shop = lockShop(shopId);
        Instant now = Instant.now();
        expiryService.expireOverdueForShop(shop.getId(), now);

        Booking booking = lockBooking(bookingId);
        if (!booking.getStatus().isBeforeWashing()) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION",
                    "Booking cannot be cancelled from status " + booking.getStatus() + ".");
        }
        String from = booking.getStatus().name();
        booking.cancel(null, "Cancelled via tracking link.", now);
        bookingRepository.save(booking);
        eventRepository.save(new BookingEvent(
                booking.getId(), from, BookingStatus.CANCELLED.name(),
                BookingEventType.STATUS_CHANGE, null, "Cancelled via tracking link.", null, now
        ));
        return new BookingDtos.StatusOnlyResponse(BookingStatus.CANCELLED);
    }

    @Transactional
    public BookingDtos.BookingResponse createStaffWalkIn(AuthUserPrincipal principal, UUID shopId,
                                                         BookingDtos.CreateStaffWalkInRequest req) {
        Instant now = Instant.now();
        Shop shop = lockShop(shopId);
        verifyShopOperatorAccess(principal, shop);
        if (shop.getStatus() != ShopStatus.APPROVED) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Shop cannot accept new walk-ins while status is " + shop.getStatus() + ".");
        }
        expiryService.expireOverdueForShop(shopId, now);

        if (shop.getOpenState() == ShopOpenState.CLOSED) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SHOP_CLOSED",
                    "Shop is currently closed for new walk-ins.");
        }

        ServicePrice price = resolveActiveServicePrice(shopId, req.serviceId(), req.vehicleType());
        Instant slotEnd = now.plusSeconds(price.getDurationMin() * 60L);
        List<Booking> active = bookingRepository.findActiveForShop(shopId);
        // Late ACCEPTED bookings past the 10-min grace period no longer block walk-ins.
        if (!capacityService.fitsInCapacity(active, shop.getBays(), now, slotEnd, null, true, now)) {
            throw new ApiException(HttpStatus.CONFLICT, "SLOT_FULL", "No capacity available for a walk-in right now.");
        }

        TokenGenerator.GeneratedToken tok = tokenGenerator.nextToken(shopId, BookingSource.STAFF_WALK_IN, now);
        Booking booking = Booking.staffWalkIn(
                shopId, trimOrNull(req.guestName()), trimOrNull(req.guestPhone()), req.serviceId(),
                req.vehicleType(), normalizeVehicleNumber(req.vehicleNumber()),
                tok.token(), tok.dateIst(), now, slotEnd, price.getPricePaise(), price.getDurationMin(), now
        );
        bookingRepository.save(booking);
        eventRepository.save(new BookingEvent(
                booking.getId(), null, BookingStatus.WAITING.name(),
                BookingEventType.CREATED, principal.userId(), "Staff walk-in added.", null, now
        ));
        return toResponse(booking, shop, resolveServiceName(booking.getServiceId()), false, null, null, null);
    }

    @Transactional
    public BookingDtos.QueueResponse getQueue(AuthUserPrincipal principal, UUID shopId, LocalDate date) {
        Instant now = Instant.now();
        Shop shop = lockShop(shopId);
        verifyShopOperatorAccess(principal, shop);
        expiryService.expireOverdueForShop(shopId, now);

        LocalDate targetDate = date == null ? now.atZone(TokenGenerator.IST).toLocalDate() : date;
        Instant dayStart = targetDate.atStartOfDay(TokenGenerator.IST).toInstant();
        Instant dayEnd = targetDate.plusDays(1).atStartOfDay(TokenGenerator.IST).toInstant();
        List<Booking> rows = bookingRepository.findQueueForShopOnDay(shopId, dayStart, dayEnd);
        boolean onlineEnabled = shopFeeRepository.hasActiveFee(shopId, now);

        List<BookingDtos.BookingResponse> requests = new ArrayList<>();
        List<BookingDtos.BookingResponse> accepted = new ArrayList<>();
        List<BookingDtos.BookingResponse> waiting = new ArrayList<>();
        List<BookingDtos.BookingResponse> washing = new ArrayList<>();
        List<BookingDtos.BookingResponse> done = new ArrayList<>();

        Set<UUID> serviceIds = new TreeSet<>();
        for (Booking b : rows) {
            serviceIds.add(b.getServiceId());
        }
        Map<UUID, String> serviceNamesById = loadServiceNames(serviceIds);

        for (Booking b : rows) {
            // Queue response must NEVER include startCode.
            BookingDtos.BookingResponse dto = toResponse(b, shop, serviceNamesById.get(b.getServiceId()),
                    false, null, null, null);
            switch (b.getStatus()) {
                case REQUESTED -> requests.add(dto);
                case ACCEPTED -> accepted.add(dto);
                case WAITING -> waiting.add(dto);
                case WASHING -> washing.add(dto);
                case DONE -> done.add(dto);
                default -> { }
            }
        }
        return new BookingDtos.QueueResponse(shopId, shop.getBays(), shop.getOpenState(), onlineEnabled,
                requests, accepted, waiting, washing, done);
    }

    @Transactional
    public BookingDtos.BookingResponse acceptBooking(AuthUserPrincipal principal, UUID bookingId) {
        UUID shopId = bookingRepository.findShopIdById(bookingId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Booking not found."));
        Shop shop = lockShop(shopId);
        Instant now = Instant.now();
        verifyShopOperatorAccess(principal, shop);
        if (shop.getStatus() != ShopStatus.APPROVED) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Pending bookings cannot be accepted while shop status is " + shop.getStatus() + ".");
        }

        // Expire overdue requests under shop lock BEFORE loading/accepting (accept vs. expire race-safe).
        expiryService.expireOverdueForShop(shop.getId(), now);

        Booking booking = lockBooking(bookingId);
        if (booking.getStatus() != BookingStatus.REQUESTED) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION",
                    "Booking cannot be accepted from status " + booking.getStatus() + ".");
        }
        if (booking.getRequestExpiresAt() != null && !booking.getRequestExpiresAt().isAfter(now)) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION",
                    "Booking request has expired.");
        }

        Instant slotStart = booking.getSlotStart();
        Instant slotEnd = booking.getSlotEnd();
        if (booking.getSource() == BookingSource.QR_WALK_IN) {
            slotStart = now;
            slotEnd = now.plusSeconds(booking.getDurationMin() * 60L);
            List<Booking> active = bookingRepository.findActiveForShop(shop.getId());
            if (!capacityService.fitsInCapacity(active, shop.getBays(), slotStart, slotEnd, booking.getId(), true, now)) {
                throw new ApiException(HttpStatus.CONFLICT, "SLOT_FULL",
                        "No capacity available to accept this walk-in right now.");
            }
        }

        TokenGenerator.GeneratedToken tok = tokenGenerator.nextToken(shop.getId(), booking.getSource(), now);
        String encryptedCode = startCodeService.encrypt(startCodeService.generateCode());
        booking.accept(tok.token(), tok.dateIst(), encryptedCode, slotStart, slotEnd, now);
        bookingRepository.save(booking);
        eventRepository.save(new BookingEvent(
                booking.getId(), BookingStatus.REQUESTED.name(), BookingStatus.ACCEPTED.name(),
                BookingEventType.STATUS_CHANGE, principal.userId(), "Booking accepted.", null, now
        ));
        return toResponse(booking, shop, resolveServiceName(booking.getServiceId()), false, null, null, null);
    }

    @Transactional
    public BookingDtos.BookingResponse rejectBooking(AuthUserPrincipal principal, UUID bookingId,
                                                     BookingDtos.RejectBookingRequest req) {
        UUID shopId = bookingRepository.findShopIdById(bookingId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Booking not found."));
        Shop shop = lockShop(shopId);
        Instant now = Instant.now();
        verifyShopOperatorAccess(principal, shop);
        expiryService.expireOverdueForShop(shop.getId(), now);

        Booking booking = lockBooking(bookingId);
        if (booking.getStatus() != BookingStatus.REQUESTED) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION",
                    "Booking cannot be rejected from status " + booking.getStatus() + ".");
        }
        String reason = req == null ? null : trimOrNull(req.reason());
        booking.reject(now);
        bookingRepository.save(booking);
        eventRepository.save(new BookingEvent(
                booking.getId(), BookingStatus.REQUESTED.name(), BookingStatus.REJECTED.name(),
                BookingEventType.STATUS_CHANGE, principal.userId(), reason, null, now
        ));
        return toResponse(booking, shop, resolveServiceName(booking.getServiceId()), false, null, null, null);
    }

    @Transactional
    public BookingDtos.BookingResponse markArrived(AuthUserPrincipal principal, UUID bookingId) {
        UUID shopId = bookingRepository.findShopIdById(bookingId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Booking not found."));
        Shop shop = lockShop(shopId);
        Instant now = Instant.now();
        verifyShopOperatorAccess(principal, shop);
        expiryService.expireOverdueForShop(shop.getId(), now);

        Booking booking = lockBooking(bookingId);
        if (booking.getStatus() != BookingStatus.ACCEPTED) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION",
                    "Only ACCEPTED bookings can be marked arrived.");
        }
        assertNotBeforeOnlineBookingDateIst(booking, now);
        booking.markArrived(now);
        bookingRepository.save(booking);
        eventRepository.save(new BookingEvent(
                booking.getId(), BookingStatus.ACCEPTED.name(), BookingStatus.WAITING.name(),
                BookingEventType.STATUS_CHANGE, principal.userId(), "Customer arrived.", null, now
        ));
        return toResponse(booking, shop, resolveServiceName(booking.getServiceId()), false, null, null, null);
    }

    @Transactional
    public BookingDtos.BookingResponse correctVehicle(AuthUserPrincipal principal, UUID bookingId,
                                                      BookingDtos.CorrectVehicleRequest req) {
        if (!Boolean.TRUE.equals(req.customerConfirmed())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "customerConfirmed must be true.",
                    Map.of("customerConfirmed", "Customer agreement is required."));
        }
        UUID shopId = bookingRepository.findShopIdById(bookingId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Booking not found."));
        Shop shop = lockShop(shopId);
        Instant now = Instant.now();
        verifyShopOperatorAccess(principal, shop);
        expiryService.expireOverdueForShop(shop.getId(), now);

        Booking booking = lockBooking(bookingId);
        if (!booking.getStatus().isBeforeWashing()) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION",
                    "Vehicle type can only be corrected before washing.");
        }

        ServicePrice newPrice = resolveActiveServicePrice(shop.getId(), booking.getServiceId(), req.vehicleType());
        boolean skipCapacity = booking.getSource() == BookingSource.QR_WALK_IN
                && booking.getStatus() == BookingStatus.REQUESTED;
        if (!skipCapacity && newPrice.getDurationMin() > booking.getDurationMin()) {
            Instant newEnd = booking.getSlotStart().plusSeconds(newPrice.getDurationMin() * 60L);
            List<Booking> active = bookingRepository.findActiveForShop(shop.getId());
            boolean ignoreLateAccepted = booking.getSource() != BookingSource.ONLINE;
            if (!capacityService.fitsInCapacity(active, shop.getBays(), booking.getSlotStart(), newEnd,
                    booking.getId(), ignoreLateAccepted, now)) {
                throw new ApiException(HttpStatus.CONFLICT, "SLOT_FULL",
                        "Longer wash duration collides with another booked slot.");
            }
        }

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("oldVehicleType", booking.getVehicleType().name());
        metadata.put("newVehicleType", req.vehicleType().name());
        metadata.put("oldPricePaise", booking.getPricePaise());
        metadata.put("newPricePaise", newPrice.getPricePaise());
        metadata.put("oldDurationMin", booking.getDurationMin());
        metadata.put("newDurationMin", newPrice.getDurationMin());

        booking.correctVehicle(req.vehicleType(), newPrice.getPricePaise(), newPrice.getDurationMin(), now);
        bookingRepository.save(booking);
        eventRepository.save(new BookingEvent(
                booking.getId(), booking.getStatus().name(), booking.getStatus().name(),
                BookingEventType.VEHICLE_CORRECTED, principal.userId(), trimOrNull(req.note()), metadata, now
        ));
        return toResponse(booking, shop, resolveServiceName(booking.getServiceId()), false, null, null, null);
    }

    @Transactional(noRollbackFor = ApiException.class)
    public BookingDtos.BookingResponse startWashing(AuthUserPrincipal principal, UUID bookingId,
                                                    BookingDtos.StartBookingRequest req) {
        UUID shopId = bookingRepository.findShopIdById(bookingId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Booking not found."));
        Shop shop = lockShop(shopId);
        Instant now = Instant.now();
        verifyShopOperatorAccess(principal, shop);
        expiryService.expireOverdueForShop(shop.getId(), now);

        Booking booking = lockBooking(bookingId);
        if (booking.getStatus() != BookingStatus.WAITING && booking.getStatus() != BookingStatus.ACCEPTED) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION",
                    "Booking cannot be started from status " + booking.getStatus() + ".");
        }
        assertNotBeforeOnlineBookingDateIst(booking, now);
        if (bookingRepository.countWashingByShop(shop.getId()) >= shop.getBays()) {
            throw new ApiException(HttpStatus.CONFLICT, "NO_FREE_BAY", "All bays are currently busy.");
        }

        boolean bypassed = false;
        String reason = req == null ? null : trimOrNull(req.reason());
        if (booking.getSource() != BookingSource.STAFF_WALK_IN) {
            if (req != null && Boolean.TRUE.equals(req.bypassStartCode())) {
                bypassed = true;
            } else {
                if (booking.getStartCodeAttempts() >= MAX_START_CODE_ATTEMPTS) {
                    throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "START_CODE_LOCKED",
                            "Too many invalid start code attempts.");
                }
                String candidate = req == null ? null : req.startCode();
                if (!startCodeService.matches(booking.getStartCodeEncrypted(), candidate)) {
                    booking.incrementStartCodeAttempts(now);
                    bookingRepository.saveAndFlush(booking);
                    if (booking.getStartCodeAttempts() >= MAX_START_CODE_ATTEMPTS) {
                        throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "START_CODE_LOCKED",
                                "Too many invalid start code attempts.");
                    }
                    throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_START_CODE",
                            "The start code is incorrect.");
                }
            }
        }

        if (booking.getStatus() == BookingStatus.ACCEPTED) {
            // Record arrival and start together in one transaction.
            eventRepository.save(new BookingEvent(
                    booking.getId(), BookingStatus.ACCEPTED.name(), BookingStatus.WAITING.name(),
                    BookingEventType.STATUS_CHANGE, principal.userId(), "Arrived on start.", null, now
            ));
        }

        booking.startWashing(bypassed, now);
        bookingRepository.save(booking);
        eventRepository.save(new BookingEvent(
                booking.getId(), BookingStatus.WAITING.name(), BookingStatus.WASHING.name(),
                bypassed ? BookingEventType.START_CODE_BYPASSED : BookingEventType.STATUS_CHANGE,
                principal.userId(),
                bypassed ? (reason == null ? "Start code bypassed." : reason) : "Washing started.",
                null, now
        ));
        return toResponse(booking, shop, resolveServiceName(booking.getServiceId()), false, null, null, null);
    }

    @Transactional
    public BookingDtos.BookingResponse markDone(AuthUserPrincipal principal, UUID bookingId) {
        UUID shopId = bookingRepository.findShopIdById(bookingId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Booking not found."));
        Shop shop = lockShop(shopId);
        Instant now = Instant.now();
        verifyShopOperatorAccess(principal, shop);

        Booking booking = lockBooking(bookingId);
        if (booking.getStatus() != BookingStatus.WASHING) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION",
                    "Only WASHING bookings can be marked done.");
        }
        booking.markDone(now);
        bookingRepository.save(booking);
        eventRepository.save(new BookingEvent(
                booking.getId(), BookingStatus.WASHING.name(), BookingStatus.DONE.name(),
                BookingEventType.STATUS_CHANGE, principal.userId(), "Wash completed.", null, now
        ));
        return toResponse(booking, shop, resolveServiceName(booking.getServiceId()), false, null, null, null);
    }

    @Transactional
    public BookingDtos.BookingResponse markPaid(AuthUserPrincipal principal, UUID bookingId,
                                                BookingDtos.PaidBookingRequest req) {
        UUID shopId = bookingRepository.findShopIdById(bookingId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Booking not found."));
        Shop shop = lockShop(shopId);
        Instant now = Instant.now();
        verifyShopOperatorAccess(principal, shop);

        Booking booking = lockBooking(bookingId);
        if (booking.getStatus() != BookingStatus.DONE) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION",
                    "Only DONE bookings can be marked paid.");
        }
        booking.markPaid(req.paidMode(), now);
        bookingRepository.save(booking);
        eventRepository.save(new BookingEvent(
                booking.getId(), BookingStatus.DONE.name(), BookingStatus.PAID.name(),
                BookingEventType.STATUS_CHANGE, principal.userId(), "Paid via " + req.paidMode() + ".",
                Map.of("paidMode", req.paidMode().name()), now
        ));
        return toResponse(booking, shop, resolveServiceName(booking.getServiceId()), false, null, null, null);
    }

    @Transactional
    public BookingDtos.BookingResponse markNoShow(AuthUserPrincipal principal, UUID bookingId,
                                                  BookingDtos.NoShowRequest req) {
        UUID shopId = bookingRepository.findShopIdById(bookingId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Booking not found."));
        Shop shop = lockShop(shopId);
        Instant now = Instant.now();
        verifyShopOperatorAccess(principal, shop);

        Booking booking = lockBooking(bookingId);
        if (booking.getStatus() != BookingStatus.ACCEPTED) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION",
                    "NO_SHOW is allowed only from ACCEPTED.");
        }
        if (!capacityService.isPastGracePeriod(booking, now)) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION",
                    "Cannot mark NO_SHOW before the 10-minute grace period ends.");
        }
        String note = req == null ? null : trimOrNull(req.note());
        booking.markNoShow(now);
        bookingRepository.save(booking);
        eventRepository.save(new BookingEvent(
                booking.getId(), BookingStatus.ACCEPTED.name(), BookingStatus.NO_SHOW.name(),
                BookingEventType.STATUS_CHANGE, principal.userId(), note == null ? "Marked no-show." : note, null, now
        ));
        return toResponse(booking, shop, resolveServiceName(booking.getServiceId()), false, null, null, null);
    }

    @Transactional(readOnly = true)
    public BookingDtos.EarningsResponse getEarnings(AuthUserPrincipal principal, UUID shopId,
                                                    LocalDate from, LocalDate to) {
        Shop shop = shopRepository.findById(shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found."));
        if (!shop.getOwnerId().equals(principal.userId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not own this shop.");
        }
        LocalDate todayIst = Instant.now().atZone(TokenGenerator.IST).toLocalDate();
        LocalDate fromDate = from == null ? todayIst : from;
        LocalDate toDate = to == null ? todayIst : to;
        if (toDate.isBefore(fromDate)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "to date cannot be before from date.");
        }

        Instant fromUtc = fromDate.atStartOfDay(TokenGenerator.IST).toInstant();
        Instant toUtc = toDate.plusDays(1).atStartOfDay(TokenGenerator.IST).toInstant();
        List<Booking> paid = bookingRepository.findPaidForShopInRange(shopId, fromUtc, toUtc);

        Map<PaidMode, Long> byMode = new EnumMap<>(PaidMode.class);
        for (PaidMode m : PaidMode.values()) {
            byMode.put(m, 0L);
        }
        long total = 0L;
        for (Booking b : paid) {
            total += b.getPricePaise();
            if (b.getPaidMode() != null) {
                byMode.merge(b.getPaidMode(), (long) b.getPricePaise(), Long::sum);
            }
        }
        return new BookingDtos.EarningsResponse(shopId, fromDate, toDate, paid.size(), total, byMode);
    }

    @Transactional(readOnly = true)
    public BookingDtos.ShopQrResponse getCounterQr(AuthUserPrincipal principal, UUID shopId) {
        Shop shop = shopRepository.findById(shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found."));
        verifyShopOperatorAccess(principal, shop);
        return new BookingDtos.ShopQrResponse(shopId, properties.publicWebBaseUrl() + "/walk-in/" + shopId);
    }

    private void expireCustomerShops(UUID customerId, Instant now) {
        List<UUID> shopIds = new ArrayList<>(bookingRepository.findShopIdsWithExpiredRequestsForCustomer(customerId, now));
        shopIds.sort(UUID::compareTo);
        for (UUID shopId : shopIds) {
            if (shopRepository.findByIdForUpdate(shopId).isPresent()) {
                expiryService.expireOverdueForShop(shopId, now);
            }
        }
    }

    private QueueMetrics computeMetricsIfActive(Booking booking, Shop shop, Instant now) {
        if (!booking.getStatus().isActiveCapacityHolding() || shop == null) {
            return new QueueMetrics(null, null);
        }
        List<Booking> active = bookingRepository.findActiveForShop(shop.getId());
        QueueWaitEstimator.WaitRange wait = waitEstimator.estimate(active, shop.getBays(), now);
        Integer position = null;
        if (booking.getStatus() == BookingStatus.WAITING) {
            List<Booking> waiting = active.stream()
                    .filter(b -> b.getStatus() == BookingStatus.WAITING)
                    .sorted(Comparator.comparing(b -> b.getAcceptedAt() == null ? b.getCreatedAt() : b.getAcceptedAt()))
                    .toList();
            for (int i = 0; i < waiting.size(); i++) {
                if (waiting.get(i).getId().equals(booking.getId())) {
                    position = i + 1;
                    break;
                }
            }
        }
        return new QueueMetrics(position, wait);
    }

    private Map<UUID, String> loadServiceNames(Set<UUID> serviceIds) {
        if (serviceIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> names = new LinkedHashMap<>();
        for (ServiceEntity s : serviceRepository.findAllById(serviceIds)) {
            names.put(s.getId(), s.getName());
        }
        return names;
    }

    private String resolveServiceName(UUID serviceId) {
        return serviceRepository.findById(serviceId).map(ServiceEntity::getName).orElse(null);
    }

    private Shop lockApprovedShop(UUID shopId) {
        Shop shop = shopRepository.findByIdForUpdate(shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found."));
        if (shop.getStatus() != ShopStatus.APPROVED) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found.");
        }
        return shop;
    }

    private Shop lockShop(UUID shopId) {
        return shopRepository.findByIdForUpdate(shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found."));
    }

    private Booking lockBooking(UUID bookingId) {
        return bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Booking not found."));
    }

    private void verifyShopOperatorAccess(AuthUserPrincipal principal, Shop shop) {
        if (principal.role() == UserRole.OWNER) {
            if (!shop.getOwnerId().equals(principal.userId())) {
                throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not own this shop.");
            }
            return;
        }
        if (principal.role() == UserRole.STAFF) {
            boolean assigned = shopStaffRepository.findByShopIdAndUserId(shop.getId(), principal.userId())
                    .map(m -> m.isActive())
                    .orElse(false);
            if (!assigned) {
                throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You are not assigned to this shop.");
            }
            return;
        }
        throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Access is denied.");
    }

    /**
     * Returns true if the caller is the owning CUSTOMER, false if authorized shop OWNER/STAFF.
     */
    private boolean verifyViewAccess(AuthUserPrincipal principal, Shop shop, Booking booking) {
        if (principal.role() == UserRole.CUSTOMER) {
            if (booking.getCustomerId() == null || !booking.getCustomerId().equals(principal.userId())) {
                throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not have access to this booking.");
            }
            return true;
        }
        verifyShopOperatorAccess(principal, shop);
        return false;
    }

    private ServicePrice resolveActiveServicePrice(UUID shopId, UUID serviceId, VehicleType vehicleType) {
        ServiceEntity service = serviceRepository.findByIdAndShopId(serviceId, shopId)
                .filter(ServiceEntity::isActive)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Service not found."));
        return servicePriceRepository.findByServiceId(service.getId()).stream()
                .filter(p -> p.getVehicleType() == vehicleType)
                .findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_VEHICLE_SERVICE",
                        "Selected service is not available for vehicle type " + vehicleType + "."));
    }

    private ShopHours findHoursForDate(UUID shopId, LocalDate dateIst) {
        short weekday = (short) dateIst.getDayOfWeek().getValue();
        return shopHoursRepository.findByShopIdOrderByWeekdayAsc(shopId).stream()
                .filter(h -> h.getWeekday() == weekday)
                .findFirst()
                .orElse(null);
    }

    private void validateOnlineSlotGrid(Instant slotStart, Instant now) {
        if (!slotStart.isAfter(now)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "slotStart must be in the future.");
        }
        if (slotStart.getNano() != 0 || slotStart.getEpochSecond() % (SLOT_STEP_MINUTES * 60L) != 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "slotStart must fall on a 15-minute boundary.");
        }
        LocalDate todayIst = now.atZone(TokenGenerator.IST).toLocalDate();
        LocalDate slotDateIst = slotStart.atZone(TokenGenerator.IST).toLocalDate();
        if (slotDateIst.isAfter(todayIst.plusDays(MAX_BOOKING_DAYS_AHEAD))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "Bookings are allowed up to " + MAX_BOOKING_DAYS_AHEAD + " days ahead.");
        }
    }

    private void assertWithinShopHours(UUID shopId, Instant slotStart, Instant slotEnd) {
        ZonedDateTime startIst = slotStart.atZone(TokenGenerator.IST);
        ZonedDateTime endIst = slotEnd.atZone(TokenGenerator.IST);
        if (!startIst.toLocalDate().equals(endIst.toLocalDate())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Slot must finish within shop hours.");
        }
        ShopHours h = findHoursForDate(shopId, startIst.toLocalDate());
        if (h == null || h.isClosed() || h.getOpensAt() == null || h.getClosesAt() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Shop is closed on the selected day.");
        }
        LocalTime open = h.getOpensAt();
        LocalTime close = h.getClosesAt();
        if (startIst.toLocalTime().isBefore(open) || endIst.toLocalTime().isAfter(close)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "Selected slot is outside shop opening hours.");
        }
    }

    private String visibleStartCode(Booking booking, boolean includeStartCode) {
        if (!includeStartCode || booking.getStartCodeEncrypted() == null) {
            return null;
        }
        if (booking.getStatus() != BookingStatus.ACCEPTED && booking.getStatus() != BookingStatus.WAITING) {
            return null;
        }
        return startCodeService.decrypt(booking.getStartCodeEncrypted());
    }

    private BookingDtos.BookingResponse toResponse(Booking b, Shop shop, String serviceName,
                                                   boolean includeStartCode, Integer position,
                                                   QueueWaitEstimator.WaitRange waitRange,
                                                   List<BookingDtos.BookingEventResponse> events) {
        return new BookingDtos.BookingResponse(
                b.getId(), b.getShopId(),
                shop == null ? null : shop.getName(),
                shop == null ? null : shop.getPhone(),
                b.getCustomerId(), b.getGuestName(), b.getGuestPhone(),
                b.getServiceId(), serviceName, b.getSource(), b.getStatus(), b.getToken(), b.getVehicleType(),
                b.getVehicleNumber(), b.getPricePaise(), b.getDurationMin(), b.getSlotStart(), b.getSlotEnd(),
                b.getRequestExpiresAt(), b.getAcceptedAt(), b.getArrivedAt(), b.getStartedAt(),
                b.getFinishedAt(), b.getPaidAt(), b.getPaidMode(), b.getCancelledById(), b.getCancelReason(),
                b.isStartCodeBypassed(), position, waitRange, visibleStartCode(b, includeStartCode),
                b.getCreatedAt(), events
        );
    }

    private static void assertNotBeforeOnlineBookingDateIst(Booking booking, Instant now) {
        if (booking.getSource() == BookingSource.ONLINE) {
            LocalDate todayIst = now.atZone(TokenGenerator.IST).toLocalDate();
            LocalDate bookingDateIst = booking.getSlotStart().atZone(TokenGenerator.IST).toLocalDate();
            if (todayIst.isBefore(bookingDateIst)) {
                throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION",
                        "Cannot arrive or start an online booking before its booking date (" + bookingDateIst + " IST).");
            }
        }
    }

    private static String normalizeVehicleNumber(String raw) {
        String normalized = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Vehicle number is required.");
        }
        return normalized;
    }

    private static String trimOrNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private record QueueMetrics(Integer position, QueueWaitEstimator.WaitRange waitRange) {
    }
}
