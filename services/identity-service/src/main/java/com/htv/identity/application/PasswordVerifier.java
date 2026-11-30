package com.htv.identity.application;

import com.htv.identity.application.port.LoginAttemptLimiter;
import com.htv.identity.application.port.PasswordHasher;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.model.identity.UserCredentialEntity;
import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.repository.CredentialRepository;
import com.htv.shared.common.BusinessException;
import org.springframework.stereotype.Component;

/**
 * Hỏi lại mật khẩu của người đang đăng nhập trước một thao tác nhạy cảm (đổi mật khẩu, bật hay tắt MFA). Sai thì tính
 * vào giới hạn đăng nhập sai: không đoán mật khẩu qua đây nhanh hơn qua màn hình đăng nhập.
 */
@Component
public class PasswordVerifier {

    private final CredentialRepository credentials;
    private final PasswordHasher hasher;
    private final LoginAttemptLimiter limiter;

    public PasswordVerifier(CredentialRepository credentials, PasswordHasher hasher, LoginAttemptLimiter limiter) {
        this.credentials = credentials;
        this.hasher = hasher;
        this.limiter = limiter;
    }

    /**
     * @return credential cục bộ của người dùng (để đổi mật khẩu)
     * @throws BusinessException {@code IDENTITY-4291} khi đang bị tạm khóa, {@code IDENTITY-4011} khi sai
     */
    public UserCredentialEntity verify(UserEntity user, String password) {
        requireNotBlocked(user);
        UserCredentialEntity credential = credentials.findLocalByUserId(user.getId())
                .orElseThrow(() -> new BusinessException(IdentityErrorCode.INVALID_CREDENTIALS));
        if (password == null || !hasher.matches(password, credential.getPasswordHash())) {
            limiter.recordFailure(user.getUsername());
            throw new BusinessException(IdentityErrorCode.INVALID_CREDENTIALS);
        }
        return credential;
    }

    public void requireNotBlocked(UserEntity user) {
        if (limiter.isBlocked(user.getUsername())) {
            throw new BusinessException(IdentityErrorCode.TOO_MANY_LOGIN_ATTEMPTS);
        }
    }

    /** Một lần nhập mã MFA sai cũng là một lần đăng nhập sai. */
    public void recordFailure(UserEntity user) {
        limiter.recordFailure(user.getUsername());
    }

    public void reset(UserEntity user) {
        limiter.reset(user.getUsername());
    }
}
