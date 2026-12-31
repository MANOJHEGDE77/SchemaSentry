package com.schemasentry.common;

import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

@Service
public class CryptoService {

    private static final String PREFIX = "v1:";
    private static final int IV_LENGTH_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final AppProperties properties;
    private final SecureRandom secureRandom = new SecureRandom();
    private volatile SecretKey cachedKey;

    public CryptoService(AppProperties properties) {
        this.properties = properties;
    }

    public String encrypt(String plaintext) {
        if (plaintext == null) {
            throw new IllegalArgumentException("Plaintext must not be null");
        }
        SecretKey key = getKey();
        byte[] iv = new byte[IV_LENGTH_BYTES];
        secureRandom.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            ByteBuffer combined = ByteBuffer.allocate(iv.length + ciphertext.length);
            combined.put(iv);
            combined.put(ciphertext);
            return PREFIX + Base64.getEncoder().encodeToString(combined.array());
        } catch (Exception e) {
            throw new IllegalStateException("Failed to encrypt sensitive value", e);
        }
    }

    public String decrypt(String encrypted) {
        if (encrypted == null || !encrypted.startsWith(PREFIX)) {
            throw new IllegalStateException("Unsupported ciphertext format");
        }
        SecretKey key = getKey();
        byte[] decoded = Base64.getDecoder().decode(encrypted.substring(PREFIX.length()));
        if (decoded.length <= IV_LENGTH_BYTES) {
            throw new IllegalStateException("Corrupted ciphertext payload");
        }
        byte[] iv = new byte[IV_LENGTH_BYTES];
        byte[] ciphertext = new byte[decoded.length - IV_LENGTH_BYTES];
        System.arraycopy(decoded, 0, iv, 0, IV_LENGTH_BYTES);
        System.arraycopy(decoded, IV_LENGTH_BYTES, ciphertext, 0, ciphertext.length);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] plaintext = cipher.doFinal(ciphertext);
            return new String(plaintext, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to decrypt sensitive value", e);
        }
    }

    private SecretKey getKey() {
        SecretKey existing = cachedKey;
        if (existing != null) {
            return existing;
        }
        String raw = properties.security().credentialsMasterKey();
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("CREDENTIALS_MASTER_KEY is not configured");
        }
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(raw.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("CREDENTIALS_MASTER_KEY must be valid Base64", e);
        }
        if (keyBytes.length != 32) {
            throw new IllegalStateException("CREDENTIALS_MASTER_KEY must decode to exactly 32 bytes (AES-256)");
        }
        SecretKey key = new SecretKeySpec(keyBytes, "AES");
        cachedKey = key;
        return key;
    }
}
