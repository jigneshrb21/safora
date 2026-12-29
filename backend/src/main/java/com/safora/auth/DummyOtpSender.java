package com.safora.auth;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Non-production OTP sender only. Never instantiated when APP_ENV or active profile is prod/production.
 */
public class DummyOtpSender implements OtpSender {

    private final ConcurrentMap<String, String> lastCodes = new ConcurrentHashMap<>();

    @Override
    public void send(String phone, OtpPurpose purpose, String code) {
        lastCodes.put(phone + ":" + purpose.name(), code);
    }

    public String peekLastCode(String phone, OtpPurpose purpose) {
        return lastCodes.get(phone + ":" + purpose.name());
    }
}
