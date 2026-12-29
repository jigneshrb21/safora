package com.safora.bookings;

import com.safora.common.ApiException;
import com.safora.config.AuthUserPrincipal;
import com.safora.config.ClientIpResolver;
import com.safora.config.InMemoryRateLimiter;
import com.safora.services.VehicleType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class BookingController {

    private final BookingService bookingService;
    private final InMemoryRateLimiter rateLimiter;
    private final ClientIpResolver clientIpResolver;

    public BookingController(BookingService bookingService,
                             InMemoryRateLimiter rateLimiter,
                             ClientIpResolver clientIpResolver) {
        this.bookingService = bookingService;
        this.rateLimiter = rateLimiter;
        this.clientIpResolver = clientIpResolver;
    }

    @GetMapping("/shops/{id}/slots")
    public ResponseEntity<BookingDtos.SlotsResponse> getSlots(
            @PathVariable UUID id,
            @RequestParam UUID serviceId,
            @RequestParam VehicleType vehicleType,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            HttpServletRequest httpRequest) {
        String ip = clientIpResolver.resolve(httpRequest);
        InMemoryRateLimiter.Result limit = rateLimiter.tryAcquire("slots:ip:" + ip, 60, Duration.ofMinutes(1));
        if (!limit.allowed()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                    "Too many requests. Please try again in " + limit.retryAfterSeconds() + " seconds.");
        }
        return ResponseEntity.ok(bookingService.getSlots(id, serviceId, vehicleType, date));
    }

    @PostMapping("/bookings")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<BookingDtos.BookingResponse> createOnline(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @Valid @RequestBody BookingDtos.CreateOnlineBookingRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(bookingService.createOnlineBooking(principal.userId(), request));
    }

    @GetMapping("/bookings/mine")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<BookingDtos.PagedBookingsResponse> mine(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestParam(defaultValue = "all") String scope,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(bookingService.listMyBookings(principal.userId(), scope, page, size));
    }

    @GetMapping("/bookings/{id}")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'OWNER', 'STAFF')")
    public ResponseEntity<BookingDtos.BookingResponse> detail(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID id) {
        return ResponseEntity.ok(bookingService.getBookingDetail(principal, id));
    }

    @PostMapping("/bookings/{id}/cancel")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'OWNER', 'STAFF')")
    public ResponseEntity<BookingDtos.BookingResponse> cancel(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID id,
            @RequestBody(required = false) BookingDtos.CancelBookingRequest request) {
        return ResponseEntity.ok(bookingService.cancelBooking(principal, id, request));
    }
}
