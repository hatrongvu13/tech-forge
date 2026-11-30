package com.htv.identity.application.port;

/**
 * Mã hóa bí mật để lưu (secret TOTP). Mã hóa có xác thực: bản mã bị sửa hay dán sang người khác ({@code context} khác)
 * thì giải mã thất bại.
 */
public interface SecretCipher {

    /** @param context dữ liệu gắn kèm (ví dụ id người dùng), không mã hóa nhưng được xác thực */
    Sealed seal(byte[] plaintext, String context);

    /** @throws IllegalStateException nếu không có khóa {@code keyId} hoặc bản mã không hợp lệ */
    byte[] open(Sealed sealed, String context);

    /** @param keyId khóa đã dùng (để xoay khóa: khóa mới mã hóa, khóa cũ vẫn giải mã) */
    record Sealed(String keyId, byte[] ciphertext) {
    }
}
