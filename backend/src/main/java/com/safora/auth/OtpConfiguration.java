package com.safora.auth;

import com.safora.config.SaforaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.util.Arrays;
import java.util.Locale;

@Configuration
public class OtpConfiguration {

    @Bean
    OtpSender otpSender(SaforaProperties properties, Environment environment) {
        String provider = properties.otpProvider();
        boolean prodProfile = Arrays.stream(environment.getActiveProfiles())
                .map(p -> p.toLowerCase(Locale.ROOT))
                .anyMatch(p -> "prod".equals(p) || "production".equals(p));

        if ("dummy".equals(provider)) {
            if (properties.isProductionEnv() || prodProfile) {
                throw new IllegalStateException("OTP_PROVIDER=dummy is forbidden in production.");
            }
            return new DummyOtpSender();
        }
        if ("disabled".equals(provider)) {
            return new DisabledOtpSender();
        }
        throw new IllegalStateException("Unsupported OTP_PROVIDER: " + provider);
    }
}
