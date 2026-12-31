package com.schemasentry.common;

import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class CryptoAndSecurityTests {

    private AppProperties testProps(boolean allowPrivate) {
        byte[] key = new byte[32];
        for (int i = 0; i < key.length; i++) key[i] = (byte) (i + 7);
        String keyB64 = Base64.getEncoder().encodeToString(key);
        return new AppProperties(
                new AppProperties.Security(keyB64, 3600, keyB64, false, allowPrivate),
                new AppProperties.Ai("http://localhost:8000", "tok", 1000, 2000, 5000, "1.0.0"),
                new AppProperties.Jobs(false, 4, 90, 3, 1000),
                new AppProperties.Limits(524288, 262144, 5, 15),
                new AppProperties.Risk(25, 50, 75, 50)
        );
    }

    @Test
    void aesGcmRoundTripAndUniqueNonce() {
        CryptoService crypto = new CryptoService(testProps(true));
        String enc1 = crypto.encrypt("super-secret-db-pass");
        String enc2 = crypto.encrypt("super-secret-db-pass");
        assertTrue(enc1.startsWith("v1:"));
        assertNotEquals(enc1, enc2);
        assertEquals("super-secret-db-pass", crypto.decrypt(enc1));
        assertEquals("super-secret-db-pass", crypto.decrypt(enc2));
        assertFalse(enc1.contains("super-secret"));
    }

    @Test
    void aesGcmDetectsTampering() {
        CryptoService crypto = new CryptoService(testProps(true));
        String enc = crypto.encrypt("password");
        char last = enc.charAt(enc.length() - 1);
        String tampered = enc.substring(0, enc.length() - 1) + (last == 'A' ? 'B' : 'A');
        assertThrows(IllegalStateException.class, () -> crypto.decrypt(tampered));
    }

    @Test
    void hostSafetyBlocksCloudMetadataAlways() {
        HostSafetyValidator devValidator = new HostSafetyValidator(testProps(true));
        assertThrows(ApiException.class, () -> devValidator.validateHost("169.254.169.254"));
        assertThrows(ApiException.class, () -> devValidator.validateHost("http://evil.com"));
        assertDoesNotThrow(() -> devValidator.validateHost("127.0.0.1"));
    }

    @Test
    void hostSafetyBlocksLoopbackAndPrivateInProd() {
        HostSafetyValidator prodValidator = new HostSafetyValidator(testProps(false));
        assertThrows(ApiException.class, () -> prodValidator.validateHost("127.0.0.1"));
        assertThrows(ApiException.class, () -> prodValidator.validateHost("10.0.0.5"));
        assertThrows(ApiException.class, () -> prodValidator.validateHost("192.168.1.10"));
    }

    @Test
    void riskThresholdsMapSeverityProperly() {
        AppProperties.Risk risk = testProps(true).risk();
        assertEquals("LOW", risk.severityFor(0));
        assertEquals("LOW", risk.severityFor(24));
        assertEquals("MEDIUM", risk.severityFor(25));
        assertEquals("HIGH", risk.severityFor(50));
        assertEquals("CRITICAL", risk.severityFor(75));
        assertEquals("CRITICAL", risk.severityFor(100));
    }
}
