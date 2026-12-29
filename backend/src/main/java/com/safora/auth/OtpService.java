package com.safora.auth;

import com.safora.common.ApiException;
import com.safora.config.SaforaProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class OtpService {

    private static final int MAX_ATTEMPTS = 5;

    private final OtpChallengeRepository otpChallengeRepository;
    private final OtpSender otpSender;
    private final JwtService jwtService;
    private final long ttlSeconds;

    public OtpService(OtpChallengeRepository otpChallengeRepository, OtpSender otpSender,
                      JwtService jwtService, SaforaProperties properties) {
        this.otpChallengeRepository = otpChallengeRepository;
        this.otpSender = otpSender;
        this.jwtService = jwtService;
        this.ttlSeconds = properties.otpTtlSeconds();
    }

    @Transactional
    public AuthDtos.OtpRequestResponse request(AuthDtos.OtpRequest request) {
        Instant now = Instant.now();
        String code = CryptoUtils.generateSixDigitCode();
        OtpChallenge challenge = new OtpChallenge(
                request.phone(),
                request.purpose(),
                CryptoUtils.sha256Hex(code),
                MAX_ATTEMPTS,
                now.plusSeconds(ttlSeconds),
                now
        );
        otpSender.send(request.phone(), request.purpose(), code);
        otpChallengeRepository.save(challenge);
        return new AuthDtos.OtpRequestResponse(challenge.getId(), ttlSeconds);
    }

    @Transactional(noRollbackFor = ApiException.class)
    public AuthDtos.OtpVerifyResponse verify(AuthDtos.OtpVerifyRequest request) {
        Instant now = Instant.now();
        OtpChallenge challenge = otpChallengeRepository.findById(request.challengeId())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_OTP", "Invalid OTP challenge."));

        if (challenge.isConsumed() || challenge.isExpired(now) || challenge.isExhausted()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_OTP", "OTP challenge is expired or no longer valid.");
        }

        if (!CryptoUtils.constantTimeEquals(challenge.getCodeHash(), CryptoUtils.sha256Hex(request.code()))) {
            challenge.incrementAttempts(now);
            otpChallengeRepository.save(challenge);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_OTP", "Invalid OTP code.");
        }

        challenge.markConsumed(now);
        otpChallengeRepository.save(challenge);
        String verificationToken = CryptoUtils.generateOpaqueToken();
        return new AuthDtos.OtpVerifyResponse(true, verificationToken);
    }
}
