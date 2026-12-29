package com.safora.auth;

import com.safora.common.ApiException;
import org.springframework.http.HttpStatus;

public class DisabledOtpSender implements OtpSender {

    @Override
    public void send(String phone, OtpPurpose purpose, String code) {
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "OTP_DISABLED", "OTP delivery is not configured.");
    }
}
