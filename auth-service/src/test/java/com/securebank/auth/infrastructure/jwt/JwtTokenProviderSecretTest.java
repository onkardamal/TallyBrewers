package com.securebank.auth.infrastructure.jwt;

import com.securebank.auth.config.SecureBankProperties;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Focused tests for JWT signing-key validation, independent of the Spring context and database.
 */
class JwtTokenProviderSecretTest {

    /** An environment variable name that is never set, to simulate a missing JWT_SECRET. */
    private static final String UNSET_VAR = "SECUREBANK_TEST_JWT_SECRET_INTENTIONALLY_UNSET";

    private static SecureBankProperties propertiesWithSecret(String secret) {
        SecureBankProperties properties = new SecureBankProperties();
        properties.getJwt().setSecret(secret);
        properties.getJwt().setIssuer("securebank-auth-service");
        properties.getJwt().setAudience("securebank-app");
        properties.getJwt().setAccessTokenTtlMinutes(15);
        return properties;
    }

    private static String bindSecret(String rawValue) {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(
                new MapPropertySource("test", Map.of("securebank.jwt.secret", rawValue)));
        return Binder.get(env)
                .bind("securebank.jwt", Bindable.of(SecureBankProperties.Jwt.class))
                .map(SecureBankProperties.Jwt::getSecret)
                .orElse(null);
    }

    @Test
    void rejectsMissingSecret() {
        assertThatThrownBy(() -> new JwtTokenProvider(propertiesWithSecret(null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET");
    }

    @Test
    void rejectsBlankSecret() {
        assertThatThrownBy(() -> new JwtTokenProvider(propertiesWithSecret("   ")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsSecretShorterThan32Bytes() {
        String shortSecret = "a".repeat(JwtTokenProvider.MIN_SECRET_BYTES - 1);
        assertThatThrownBy(() -> new JwtTokenProvider(propertiesWithSecret(shortSecret)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("too short")
                .hasMessageNotContaining(shortSecret);
    }

    @Test
    void measuresLengthInUtf8Bytes() {
        // 16 two-byte characters = 32 UTF-8 bytes: accepted.
        String multiByte = "\u00e9".repeat(16);
        assertThat(multiByte.getBytes(StandardCharsets.UTF_8)).hasSize(32);
        assertThatCode(() -> JwtTokenProvider.validateSecret(multiByte)).doesNotThrowAnyException();
    }

    @Test
    void acceptsSecretOfExactly32BytesAndIssuesVerifiableToken() {
        String secret = "k".repeat(JwtTokenProvider.MIN_SECRET_BYTES);
        JwtTokenProvider provider = new JwtTokenProvider(propertiesWithSecret(secret));

        String token = provider.generateAccessToken(1L, "user@example.test", "User");

        assertThat(provider.validateToken(token).getSubject()).isEqualTo("user@example.test");
    }

    @Test
    void emptyPlaceholderDefaultBindsToEmptyStringAndIsRejected() {
        // application.yml uses ${JWT_SECRET:} so a missing variable binds to "".
        String bound = bindSecret("${" + UNSET_VAR + ":}");

        assertThat(bound).isEmpty();
        assertThatThrownBy(() -> JwtTokenProvider.validateSecret(bound))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void bareUnresolvedPlaceholderBindsLiterallyAndIsRejected() {
        // Documents why application.yml must not use a bare ${JWT_SECRET}: the binder keeps an
        // unresolvable placeholder as a non-blank literal, which a blank check alone would accept.
        String bound = bindSecret("${" + UNSET_VAR + "}");

        assertThat(bound).isEqualTo("${" + UNSET_VAR + "}");
        assertThatThrownBy(() -> JwtTokenProvider.validateSecret(bound))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("unresolved placeholder");
    }
}
