package com.htv.identity.infrastructure.security;

import com.nimbusds.jose.util.JSONObjectUtils;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.core.io.Resource;

/**
 * Khóa của MFA, nạp từ một file JSON (Secret):
 *
 * <pre>
 * { "encryptionKeys": [ { "kid": "2026-06", "key": "&lt;base64 32 byte&gt;" }, ... ],
 *   "recoveryKey": "&lt;base64 32 byte&gt;" }
 * </pre>
 *
 * Khóa mã hóa ĐẦU TIÊN dùng để mã hóa secret mới, mọi khóa dùng để giải mã (xoay khóa giống JWKS). Khóa HMAC của mã
 * khôi phục không xoay được (đổi là mọi mã khôi phục cũ mất tác dụng).
 */
final class MfaKeys {

    static final int KEY_BYTES = 32;

    private final String currentKid;
    private final Map<String, SecretKey> encryptionKeys;
    private final SecretKey recoveryKey;

    private MfaKeys(String currentKid, Map<String, SecretKey> encryptionKeys, SecretKey recoveryKey) {
        this.currentKid = currentKid;
        this.encryptionKeys = encryptionKeys;
        this.recoveryKey = recoveryKey;
    }

    String currentKid() {
        return currentKid;
    }

    SecretKey encryptionKey(String kid) {
        SecretKey key = encryptionKeys.get(kid);
        if (key == null) {
            throw new IllegalStateException("Unknown MFA encryption key id " + kid);
        }
        return key;
    }

    SecretKey recoveryKey() {
        return recoveryKey;
    }

    static MfaKeys load(Resource location, boolean ephemeral) {
        if (location != null) {
            try (InputStream in = location.getInputStream()) {
                return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new IllegalStateException("Cannot read the MFA keys file " + location.getDescription(), e);
            }
        }
        if (ephemeral) {
            return new MfaKeys("ephemeral", Map.of("ephemeral", random("AES")), random("HmacSHA256"));
        }
        throw new IllegalStateException("MFA is enabled but has no keys: set htv.identity.mfa.keys-location to the "
                + "keys file, or htv.identity.mfa.ephemeral-keys=true for local development only");
    }

    static MfaKeys parse(String json) {
        try {
            Map<String, Object> root = JSONObjectUtils.parse(json);
            List<Object> list = JSONObjectUtils.getJSONArray(root, "encryptionKeys");
            if (list == null || list.isEmpty()) {
                throw new IllegalStateException("MFA keys file has no encryptionKeys");
            }
            Map<String, SecretKey> keys = new LinkedHashMap<>();
            List<String> order = new ArrayList<>();
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> m) || !(m.get("kid") instanceof String kid) || kid.isBlank()
                        || !(m.get("key") instanceof String key)) {
                    throw new IllegalStateException("Every MFA encryption key needs a kid and a key");
                }
                if (keys.put(kid, new SecretKeySpec(decode(key), "AES")) != null) {
                    throw new IllegalStateException("Duplicate MFA encryption key id " + kid);
                }
                order.add(kid);
            }
            String recovery = JSONObjectUtils.getString(root, "recoveryKey");
            if (recovery == null) {
                throw new IllegalStateException("MFA keys file has no recoveryKey");
            }
            return new MfaKeys(order.get(0), Map.copyOf(keys), new SecretKeySpec(decode(recovery), "HmacSHA256"));
        } catch (ParseException e) {
            throw new IllegalStateException("MFA keys file is not valid JSON", e);
        }
    }

    private static byte[] decode(String base64) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("MFA key is not base64", e);
        }
        if (bytes.length != KEY_BYTES) {
            throw new IllegalStateException("MFA keys must be " + KEY_BYTES + " bytes");
        }
        return bytes;
    }

    private static SecretKey random(String algorithm) {
        byte[] bytes = new byte[KEY_BYTES];
        new SecureRandom().nextBytes(bytes);
        return new SecretKeySpec(bytes, algorithm);
    }
}
