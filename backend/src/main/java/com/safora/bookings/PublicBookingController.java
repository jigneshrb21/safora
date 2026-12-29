package com.safora.bookings;

import com.safora.common.ApiException;
import com.safora.config.ClientIpResolver;
import com.safora.config.InMemoryRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/public")
public class PublicBookingController {

    private final BookingService bookingService;
    private final InMemoryRateLimiter rateLimiter;
    private final ClientIpResolver clientIpResolver;

    public PublicBookingController(BookingService bookingService,
                                   InMemoryRateLimiter rateLimiter,
                                   ClientIpResolver clientIpResolver) {
        this.bookingService = bookingService;
        this.rateLimiter = rateLimiter;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping("/shops/{id}/walk-ins")
    public ResponseEntity<BookingDtos.QrWalkInCreatedResponse> createQrWalkIn(
            @PathVariable UUID id,
            @Valid @RequestBody BookingDtos.CreateQrWalkInRequest request,
            HttpServletRequest httpRequest) {
        String ip = clientIpResolver.resolve(httpRequest);
        checkLimit("qr-walkin:ip:" + ip, 10, Duration.ofMinutes(1));
        checkLimit("qr-walkin:shop:" + id + ":" + ip, 5, Duration.ofMinutes(1));
        return ResponseEntity.status(HttpStatus.CREATED).body(bookingService.createQrWalkIn(id, request));
    }

    @GetMapping("/bookings/{trackingToken}")
    public ResponseEntity<BookingDtos.PublicTrackingResponse> track(
            @PathVariable String trackingToken,
            HttpServletRequest httpRequest) {
        String ip = clientIpResolver.resolve(httpRequest);
        checkLimit("qr-track:ip:" + ip, 60, Duration.ofMinutes(1));
        return ResponseEntity.ok(bookingService.trackByToken(trackingToken));
    }

    @PostMapping("/bookings/{trackingToken}/cancel")
    public ResponseEntity<BookingDtos.StatusOnlyResponse> cancel(
            @PathVariable String trackingToken,
            HttpServletRequest httpRequest) {
        String ip = clientIpResolver.resolve(httpRequest);
        checkLimit("qr-cancel:ip:" + ip, 20, Duration.ofMinutes(1));
        return ResponseEntity.ok(bookingService.cancelByToken(trackingToken));
    }

    private void checkLimit(String key, int max, Duration window) {
        InMemoryRateLimiter.Result result = rateLimiter.tryAcquire(key, max, window);
        if (!result.allowed()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                    "Too many requests. Please try again in " + result.retryAfterSeconds() + " seconds.");
        }
    }
}
