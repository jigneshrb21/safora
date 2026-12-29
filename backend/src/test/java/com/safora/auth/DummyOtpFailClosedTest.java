package com.safora.auth;

import com.safora.config.SaforaProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DummyOtpFailClosedTest {

    private final OtpConfiguration config = new OtpConfiguration();

    @Test
    void appEnvDefaultsToProdAndBlocksDummyOtp() {
        SaforaProperties props = new SaforaProperties(null, "x", 900, 30, "y", "", true, "",
                "dummy", 300, 5, 15, "", "", "", 600, 300, 5_242_880L, "", "https://safora.example");
        assertThat(props.appEnv()).isEqualTo("prod");
        assertThatThrownBy(() -> config.otpSender(props, new MockEnvironment()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("forbidden in production");
    }

    @Test
    void prodProfileBlocksDummyOtpEvenWhenAppEnvIsDev() {
        SaforaProperties props = new SaforaProperties("dev", "x", 900, 30, "y", "", true, "",
                "dummy", 300, 5, 15, "", "", "", 600, 300, 5_242_880L, "", "https://safora.example");
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");

        assertThatThrownBy(() -> config.otpSender(props, env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("forbidden in production");
    }

    @Test
    void nonProdAllowsDummyOtp() {
        SaforaProperties props = new SaforaProperties("dev", "x", 900, 30, "y", "", true, "",
                "dummy", 300, 5, 15, "", "", "", 600, 300, 5_242_880L, "", "https://safora.example");
        assertThat(config.otpSender(props, new MockEnvironment())).isInstanceOf(DummyOtpSender.class);
    }

    @Test
    void disabledProviderIsAllowedInProd() {
        SaforaProperties props = new SaforaProperties("prod", "x", 900, 30, "y", "", true, "",
                "disabled", 300, 5, 15, "", "", "", 600, 300, 5_242_880L, "", "https://safora.example");
        assertThat(config.otpSender(props, new MockEnvironment())).isInstanceOf(DisabledOtpSender.class);
    }
}
