package com.htv.identity.application.usecase;

import com.htv.identity.application.MfaEngine;
import com.htv.identity.application.SessionIssuer;
import com.htv.identity.application.dto.LoginResult;
import com.htv.identity.application.port.LoginAttemptLimiter;
import com.htv.identity.application.port.MfaChallengeStore;
import com.htv.identity.application.port.MfaChallengeStore.Challenge;
import com.htv.identity.application.port.MfaChallengeStore.Purpose;
import com.htv.identity.application.port.PasswordHasher;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.enums.UserStatus;
import com.htv.identity.domain.model.identity.UserCredentialEntity;
import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.repository.CredentialRepository;
import com.htv.identity.domain.repository.UserRepository;
import com.htv.shared.common.BusinessException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Đăng nhập bằng tên đăng nhập và mật khẩu (credential LOCAL). Mọi lý do thất bại trả cùng một lỗi
 * {@code IDENTITY-4011} để không lộ tài khoản nào tồn tại. Quá số lần sai thì tạm khóa ({@code IDENTITY-4291}).
 *
 * <p>Cần MFA thì chưa phát token: trả một bước nhập mã (hoặc bước đăng ký nếu bị bắt buộc mà chưa có). Bộ đếm lần sai
 * KHÔNG được xóa lúc này mà chỉ khi qua MFA: nếu xóa, người biết mật khẩu cứ đăng nhập lại để có thêm lượt đoán mã.
 */
@Service
public class LoginUseCase {

    private final UserRepository users;
    private final CredentialRepository credentials;
    private final PasswordHasher hasher;
    private final LoginAttemptLimiter limiter;
    private final SessionIssuer sessions;
    private final MfaEngine mfa;
    private final MfaChallengeStore challenges;
    private final Clock clock;

    public LoginUseCase(UserRepository users, CredentialRepository credentials, PasswordHasher hasher,
                        LoginAttemptLimiter limiter, SessionIssuer sessions, MfaEngine mfa,
                        MfaChallengeStore challenges, Clock clock) {
        this.users = users;
        this.credentials = credentials;
        this.hasher = hasher;
        this.limiter = limiter;
        this.sessions = sessions;
        this.mfa = mfa;
        this.challenges = challenges;
        this.clock = clock;
    }

    public record Command(String username, String password, String channel, String ipAddress, String userAgent) {
    }

    @Transactional
    public LoginResult execute(Command command) {
        String username = command.username() == null ? "" : command.username().trim();
        String password = command.password() == null ? "" : command.password();
        if (limiter.isBlocked(username)) {
            throw new BusinessException(IdentityErrorCode.TOO_MANY_LOGIN_ATTEMPTS);
        }
        Instant now = clock.instant();
        UserEntity user = authenticate(username, password, now);

        MfaEngine.LoginStep step = mfa.loginStep(user);
        if (step == MfaEngine.LoginStep.NONE) {
            limiter.reset(username);
            return LoginResult.authenticated(sessions.open(user.getId(), command.channel(), command.ipAddress(),
                    command.userAgent(), SessionIssuer.AMR_PASSWORD));
        }
        Purpose purpose = step == MfaEngine.LoginStep.VERIFY ? Purpose.VERIFY : Purpose.ENROLL;
        var ttl = mfa.settings().challengeTtl();
        String id = challenges.create(new Challenge(user.getId(), purpose, command.channel(), command.ipAddress(),
                command.userAgent(), 0), ttl);
        return LoginResult.mfa(id, purpose, now.plus(ttl));
    }

    private UserEntity authenticate(String username, String password, Instant now) {
        UserEntity user = username.isEmpty() ? null : users.findByUsername(username).orElse(null);
        UserCredentialEntity credential = user == null ? null : credentials.findLocalByUserId(user.getId()).orElse(null);
        boolean passwordOk;
        if (credential == null || password.getBytes(StandardCharsets.UTF_8).length > PasswordHasher.MAX_PASSWORD_BYTES) {
            hasher.spendTimeLikeMatch(password);
            passwordOk = false;
        } else {
            passwordOk = hasher.matches(password, credential.getPasswordHash());
        }
        boolean usable = user != null && user.getStatus() == UserStatus.ACTIVE
                && credential != null
                && (credential.getExpiredAt() == null || now.isBefore(credential.getExpiredAt()));
        if (!passwordOk || !usable) {
            limiter.recordFailure(username);
            throw new BusinessException(IdentityErrorCode.INVALID_CREDENTIALS);
        }
        return user;
    }
}
