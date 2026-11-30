package com.htv.identity.application;

import com.htv.identity.application.port.PasswordHasher;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.shared.common.BusinessException;
import java.nio.charset.StandardCharsets;

/** Luật mật khẩu cục bộ: từ 12 ký tự, tối đa 72 byte (giới hạn BCrypt), không trùng tên đăng nhập. */
public final class PasswordPolicy {

    public static final int MIN_CHARS = 12;

    private PasswordPolicy() {
    }

    /** @throws BusinessException {@code IDENTITY-4002} nếu không đạt */
    public static void check(String username, String password) {
        if (password == null || password.length() < MIN_CHARS
                || password.getBytes(StandardCharsets.UTF_8).length > PasswordHasher.MAX_PASSWORD_BYTES
                || password.equalsIgnoreCase(username)) {
            throw new BusinessException(IdentityErrorCode.INVALID_PASSWORD);
        }
    }
}
