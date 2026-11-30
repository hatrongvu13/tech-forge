package com.htv.identity.infrastructure.security;

import com.htv.identity.application.port.RecoveryCodeHasher;
import com.htv.identity.application.port.SecretCipher;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Mã hóa secret TOTP bằng AES-256-GCM (IV 12 byte ngẫu nhiên đặt trước bản mã, thẻ xác thực 128 bit, {@code context}
 * làm dữ liệu gắn kèm) và băm mã khôi phục bằng HMAC-SHA256.
 */
final class MfaCrypto implements SecretCipher, RecoveryCodeHasher {

    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final MfaKeys keys;

    MfaCrypto(MfaKeys keys) {
        this.keys = keys;
    }

    @Override
    public Sealed seal(byte[] plaintext, String context) {
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            String kid = keys.currentKid();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, keys.encryptionKey(kid), new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            byte[] body = cipher.doFinal(plaintext);
            return new Sealed(kid, ByteBuffer.allocate(IV_BYTES + body.length).put(iv).put(body).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot encrypt the MFA secret", e);
        }
    }

    @Override
    public byte[] open(Sealed sealed, String context) {
        byte[] data = sealed.ciphertext();
        if (data.length <= IV_BYTES) {
            throw new IllegalStateException("MFA secret ciphertext is too short");
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, keys.encryptionKey(sealed.keyId()),
                    new GCMParameterSpec(TAG_BITS, data, 0, IV_BYTES));
            cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            return cipher.doFinal(data, IV_BYTES, data.length - IV_BYTES);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot decrypt the MFA secret (wrong key or tampered data)", e);
        }
    }

    @Override
    public String hash(UUID userId, String normalizedCode) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(keys.recoveryKey());
            mac.update(userId.toString().getBytes(StandardCharsets.UTF_8));
            mac.update((byte) 0);
            return HexFormat.of().formatHex(mac.doFinal(normalizedCode.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot hash the recovery code", e);
        }
    }
}
