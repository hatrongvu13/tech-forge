package com.htv.identity.application.port;

import java.util.UUID;

/** Băm mã khôi phục (HMAC với khóa bí mật). Gắn với người dùng: cùng một mã ở hai người cho hai giá trị khác nhau. */
public interface RecoveryCodeHasher {

    /** @param normalizedCode mã đã qua {@code RecoveryCodes.normalize} */
    String hash(UUID userId, String normalizedCode);
}
