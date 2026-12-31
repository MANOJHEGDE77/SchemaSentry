package com.schemasentry.auth;

import com.schemasentry.common.AppProperties;
import com.schemasentry.common.JsonHelper;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class JwtCookieService {

    public static final String COOKIE_NAME = "SS_SESSION";
    private static final String HEADER_B64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
    private static final Base64.Encoder B64_ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64_DEC = Base64.getUrlDecoder();

    private final AppProperties properties;
    private final JsonHelper jsonHelper;

    public JwtCookieService(AppProperties properties, JsonHelper jsonHelper) {
        this.properties = properties;
        this.jsonHelper = jsonHelper;
    }

    public record TokenClaims(UUID userId, String email, int tokenVersion, Instant expiresAt) {}

    public String createToken(UserEntity user) {
        long now = Instant.now().getEpochSecond();
        long exp = now + properties.security().jwtTtlSeconds();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sub", user.getId().toString());
        payload.put("email", user.getEmail());
        payload.put("ver", user.getTokenVersion());
        payload.put("iat", now);
        payload.put("exp", exp);
        payload.put("iss", "schemasentry");

        String payloadB64 = B64_ENC.encodeToString(jsonHelper.toJson(payload).getBytes(StandardCharsets.UTF_8));
        String signingInput = HEADER_B64 + "." + payloadB64;
        String sigB64 = sign(signingInput);
        return signingInput + "." + sigB64;
    }

    public Optional<TokenClaims> parseAndVerify(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            return Optional.empty();
        }
        if (!HEADER_B64.equals(parts[0])) {
            return Optional.empty();
        }
        String signingInput = parts[0] + "." + parts[1];
        String expectedSig = sign(signingInput);
        if (!MessageDigest.isEqual(expectedSig.getBytes(StandardCharsets.UTF_8),
                parts[2].getBytes(StandardCharsets.UTF_8))) {
            return Optional.empty();
        }
        try {
            byte[] decoded = B64_DEC.decode(parts[1]);
            JsonNode claims = jsonHelper.readTree(new String(decoded, StandardCharsets.UTF_8));
            if (!"schemasentry".equals(claims.path("iss").asString(""))) {
                return Optional.empty();
            }
            long exp = claims.path("exp").asLong(0);
            if (exp <= Instant.now().getEpochSecond()) {
                return Optional.empty();
            }
            UUID userId = UUID.fromString(claims.path("sub").asString(""));
            String email = claims.path("email").asString("");
            int ver = claims.path("ver").asInt(-1);
            if (ver < 1 || email.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(new TokenClaims(userId, email, ver, Instant.ofEpochSecond(exp)));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    public Optional<String> extractCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        for (Cookie cookie : cookies) {
            if (COOKIE_NAME.equals(cookie.getName())) {
                return Optional.ofNullable(cookie.getValue());
            }
        }
        return Optional.empty();
    }

    public void attachSessionCookie(HttpServletResponse response, String token) {
        ResponseCookie cookie = ResponseCookie.from(COOKIE_NAME, token)
                .httpOnly(true)
                .secure(properties.security().secureCookies())
                .sameSite("Lax")
                .path("/")
                .maxAge(Duration.ofSeconds(properties.security().jwtTtlSeconds()))
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    public void clearSessionCookie(HttpServletResponse response) {
        ResponseCookie cookie = ResponseCookie.from(COOKIE_NAME, "")
                .httpOnly(true)
                .secure(properties.security().secureCookies())
                .sameSite("Lax")
                .path("/")
                .maxAge(Duration.ZERO)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private String sign(String signingInput) {
        byte[] keyBytes = getSecretBytes();
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(keyBytes, "HmacSHA256"));
            byte[] signature = mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8));
            return B64_ENC.encodeToString(signature);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to sign session token", e);
        }
    }

    private byte[] getSecretBytes() {
        String raw = properties.security().jwtSecret();
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("JWT_SECRET is not configured");
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(raw.trim());
        } catch (IllegalArgumentException e) {
            bytes = raw.trim().getBytes(StandardCharsets.UTF_8);
        }
        if (bytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET must be at least 32 bytes");
        }
        return bytes;
    }
}
