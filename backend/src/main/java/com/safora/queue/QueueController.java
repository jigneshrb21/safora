package com.safora.queue;

import com.safora.bookings.BookingDtos;
import com.safora.bookings.BookingService;
import com.safora.common.ApiException;
import com.safora.config.AuthUserPrincipal;
import com.safora.config.ClientIpResolver;
import com.safora.config.InMemoryRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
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
public class QueueController {

    private final BookingService bookingService;
    private final InMemoryRateLimiter rateLimiter;
    private final ClientIpResolver clientIpResolver;

    public QueueController(BookingService bookingService,
                           InMemoryRateLimiter rateLimiter,
                           ClientIpResolver clientIpResolver) {
        this.bookingService = bookingService;
        this.rateLimiter = rateLimiter;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping("/shops/{id}/walk-ins")
    @PreAuthorize("hasAnyRole('OWNER', 'STAFF')")
    public ResponseEntity<BookingDtos.BookingResponse> staffWalkIn(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID id,
            @Valid @RequestBody BookingDtos.CreateStaffWalkInRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(bookingService.createStaffWalkIn(principal, id, request));
    }

    @GetMapping("/shops/{id}/queue")
    @PreAuthorize("hasAnyRole('OWNER', 'STAFF')")
    public ResponseEntity<BookingDtos.QueueResponse> queue(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ResponseEntity.ok(bookingService.getQueue(principal, id, date));
    }

    @PostMapping("/bookings/{id}/accept")
    @PreAuthorize("hasAnyRole('OWNER', 'STAFF')")
    public ResponseEntity<BookingDtos.BookingResponse> accept(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID id) {
        return ResponseEntity.ok(bookingService.acceptBooking(principal, id));
    }

    @PostMapping("/bookings/{id}/reject")
    @PreAuthorize("hasAnyRole('OWNER', 'STAFF')")
    public ResponseEntity<BookingDtos.BookingResponse> reject(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID id,
            @RequestBody(required = false) BookingDtos.RejectBookingRequest request) {
        return ResponseEntity.ok(bookingService.rejectBooking(principal, id, request));
    }

    @PostMapping("/bookings/{id}/arrive")
    @PreAuthorize("hasAnyRole('OWNER', 'STAFF')")
    public ResponseEntity<BookingDtos.BookingResponse> arrive(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID id) {
        return ResponseEntity.ok(bookingService.markArrived(principal, id));
    }

    @PatchMapping("/bookings/{id}/vehicle")
    @PreAuthorize("hasAnyRole('OWNER', 'STAFF')")
    public ResponseEntity<BookingDtos.BookingResponse> correctVehicle(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID id,
            @Valid @RequestBody BookingDtos.CorrectVehicleRequest request) {
        return ResponseEntity.ok(bookingService.correctVehicle(principal, id, request));
    }

    @PostMapping("/bookings/{id}/start")
    @PreAuthorize("hasAnyRole('OWNER', 'STAFF')")
    public ResponseEntity<BookingDtos.BookingResponse> start(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID id,
            @RequestBody(required = false) BookingDtos.StartBookingRequest request,
            HttpServletRequest httpRequest) {
        String ip = clientIpResolver.resolve(httpRequest);
        InMemoryRateLimiter.Result res = rateLimiter.tryAcquire(
                "booking-start:" + id + ":" + ip, 15, Duration.ofMinutes(1));
        if (!res.allowed()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                    "Too many start attempts. Please try again in " + res.retryAfterSeconds() + " seconds.");
        }
        return ResponseEntity.ok(bookingService.startWashing(principal, id, request));
    }

    @PostMapping("/bookings/{id}/done")
    @PreAuthorize("hasAnyRole('OWNER', 'STAFF')")
    public ResponseEntity<BookingDtos.BookingResponse> done(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID id) {
        return ResponseEntity.ok(bookingService.markDone(principal, id));
    }

    @PostMapping("/bookings/{id}/paid")
    @PreAuthorize("hasAnyRole('OWNER', 'STAFF')")
    public ResponseEntity<BookingDtos.BookingResponse> paid(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID id,
            @Valid @RequestBody BookingDtos.PaidBookingRequest request) {
        return ResponseEntity.ok(bookingService.markPaid(principal, id, request));
    }

    @PostMapping("/bookings/{id}/no-show")
    @PreAuthorize("hasAnyRole('OWNER', 'STAFF')")
    public ResponseEntity<BookingDtos.BookingResponse> noShow(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID id,
            @RequestBody(required = false) BookingDtos.NoShowRequest request) {
        return ResponseEntity.ok(bookingService.markNoShow(principal, id, request));
    }

    @GetMapping("/shops/{id}/earnings")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<BookingDtos.EarningsResponse> earnings(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(bookingService.getEarnings(principal, id, from, to));
    }

    @GetMapping("/shops/{id}/qr")
    @PreAuthorize("hasAnyRole('OWNER', 'STAFF')")
    public ResponseEntity<BookingDtos.ShopQrResponse> counterQr(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID id) {
        return ResponseEntity.ok(bookingService.getCounterQr(principal, id));
    }
}
