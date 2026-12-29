package com.safora.auth;

public interface OtpSender {
    void send(String phone, OtpPurpose purpose, String code);
}
