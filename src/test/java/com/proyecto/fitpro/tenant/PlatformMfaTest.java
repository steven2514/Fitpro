package com.proyecto.fitpro.tenant;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import static org.assertj.core.api.Assertions.assertThat;

class PlatformMfaTest {
    @Test
    void matchesTheSixDigitRfc6238Vector() {
        byte[] secret = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
        assertThat(PlatformMfa.code(secret, 1)).isEqualTo("287082");
    }
}
