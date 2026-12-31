package com.schemasentry.auth;

import com.schemasentry.common.AppProperties;
import com.schemasentry.common.JsonHelper;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JwtCookieServiceTests {

    private JwtCookieService service(long ttlSeconds) {
        byte[] key = new byte[32];
        for (int i = 0; i < key.length; i++) key[i] = (byte) (i + 42);
        String keyB64 = Base64.getEncoder().encodeToString(key);
        AppProperties props = new AppProperties(
                new AppProperties.Security(keyB64, ttlSeconds, keyB64, false, true),
                new AppProperties.Ai("http://localhost:8000", "tok", 1000, 2000, 5000, "1.0.0"),
                new AppProperties.Jobs(false, 4, 90, 3, 1000),
                new AppProperties.Limits(524288, 262144, 5, 15),
                new AppProperties.Risk(25, 50, 75, 50)
        );
        return new JwtCookieService(props, new JsonHelper(new ObjectMapper()));
    }

    @Test
    void createAndVerifyToken() {
        JwtCookieService jwt = service(3600);
        UserEntity user = new UserEntity(UUID.randomUUID(), "alice@example.com", "hash", "Alice", Instant.now());
        String token = jwt.createToken(user);
        var claims = jwt.parseAndVerify(token);
        assertTrue(claims.isPresent());
        assertEquals(user.getId(), claims.get().userId());
        assertEquals("alice@example.com", claims.get().email());
        assertEquals(1, claims.get().tokenVersion());
    }

    @Test
    void rejectsTamperedOrExpiredToken() {
        JwtCookieService jwt = service(3600);
        UserEntity user = new UserEntity(UUID.randomUUID(), "bob@example.com", "hash", "Bob", Instant.now());
        String valid = jwt.createToken(user);
        String tampered = valid.substring(0, valid.length() - 2) + "xx";
        assertTrue(jwt.parseAndVerify(tampered).isEmpty());

        JwtCookieService expiredJwt = service(-10);
        String expired = expiredJwt.createToken(user);
        assertTrue(expiredJwt.parseAndVerify(expired).isEmpty());
    }
}
