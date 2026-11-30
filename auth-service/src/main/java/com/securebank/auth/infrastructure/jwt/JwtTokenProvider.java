package com.securebank.auth.infrastructure.jwt;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.securebank.auth.config.SecureBankProperties;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Component
public class JwtTokenProvider {

    /**
     * Minimum HMAC-SHA256 key length. RFC 7518 section 3.2 requires a key of at least
     * the hash output size (256 bits = 32 bytes) for HS256.
     */
    static final int MIN_SECRET_BYTES = 32;

    private final SecureBankProperties properties;
    private final Algorithm algorithm;
    private final JWTVerifier verifier;

    public JwtTokenProvider(SecureBankProperties properties) {
        this.properties = properties;
        String secret = properties.getJwt().getSecret();
        validateSecret(secret);
        this.algorithm = Algorithm.HMAC256(secret);
        this.verifier = JWT.require(algorithm)
                .withIssuer(properties.getJwt().getIssuer())
                .withAudience(properties.getJwt().getAudience())
                .build();
    }

    /**
     * Fail fast on a missing or weak signing key, so the service never starts with a key
     * that is empty, too short, or an unresolved "${...}" placeholder left by property binding.
     * The secret value itself is never included in the exception message.
     */
    static void validateSecret(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                    "JWT secret is not configured. Set the JWT_SECRET environment variable "
                            + "to at least " + MIN_SECRET_BYTES + " random bytes.");
        }
        if (secret.startsWith("${")) {
            throw new IllegalStateException(
                    "JWT secret is an unresolved placeholder. Set the JWT_SECRET environment variable.");
        }
        int length = secret.getBytes(StandardCharsets.UTF_8).length;
        if (length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "JWT secret is too short (" + length + " bytes). It must be at least "
                            + MIN_SECRET_BYTES + " bytes.");
        }
    }

    /**
     * Generate a signed JWT access token for a user.
     *
     * @param userId the user ID
     * @param email  the user's email address
     * @param name   the user's name
     * @return the serialized JWT token string
     */
    public String generateAccessToken(Long userId, String email, String name) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(properties.getJwt().getAccessTokenTtlMinutes(), ChronoUnit.MINUTES);

        return JWT.create()
                .withSubject(email)
                .withIssuer(properties.getJwt().getIssuer())
                .withAudience(properties.getJwt().getAudience())
                .withClaim("userId", userId)
                .withClaim("name", name)
                .withIssuedAt(now)
                .withExpiresAt(expiresAt)
                .sign(algorithm);
    }

    /**
     * Validate and decode a JWT token.
     *
     * @param token the serialized JWT token string
     * @return the decoded JWT
     * @throws JWTVerificationException if signature is invalid or token has expired
     */
    public DecodedJWT validateToken(String token) throws JWTVerificationException {
        return verifier.verify(token);
    }
}
