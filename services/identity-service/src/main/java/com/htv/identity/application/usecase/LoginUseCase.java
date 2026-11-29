package com.htv.identity.application.usecase;

import com.htv.identity.application.AuthPolicy;
import com.htv.identity.application.RefreshTokens;
import com.htv.identity.application.dto.TokenPair;
import com.htv.identity.application.port.AccessTokenIssuer;
import com.htv.identity.application.port.LoginAttemptLimiter;
import com.htv.identity.application.port.PasswordHasher;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.enums.TokenType;
import com.htv.identity.domain.enums.UserStatus;
import com.htv.identity.domain.model.identity.UserCredentialEntity;
import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.model.identity.UserSessionEntity;
import com.htv.identity.domain.model.identity.UserTokenEntity;
import com.htv.identity.domain.repository.CredentialRepository;
import com.htv.identity.domain.repository.SessionRepository;
import com.htv.identity.domain.repository.TokenRepository;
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
 */
@Service
public class LoginUseCase {

    private final UserRepository users;
    private final CredentialRepository credentials;
    private final SessionRepository sessions;
    private final TokenRepository tokens;
    private final PasswordHasher hasher;
    private final AccessTokenIssuer accessTokens;
    private final LoginAttemptLimiter limiter;
    private final AuthPolicy policy;
    private final Clock clock;

    public LoginUseCase(UserRepository users, CredentialRepository credentials, SessionRepository sessions,
                        TokenRepository tokens, PasswordHasher hasher, AccessTokenIssuer accessTokens,
                        LoginAttemptLimiter limiter, AuthPolicy policy, Clock clock) {
        this.users = users;
        this.credentials = credentials;
        this.sessions = sessions;
        this.tokens = tokens;
        this.hasher = hasher;
        this.accessTokens = accessTokens;
        this.limiter = limiter;
        this.policy = policy;
        this.clock = clock;
    }

    public record Command(String username, String password, String channel, String ipAddress, String userAgent) {
    }

    @Transactional
    public TokenPair execute(Command command) {
        String username = command.username() == null ? "" : command.username().trim();
        String password = command.password() == null ? "" : command.password();
        if (limiter.isBlocked(username)) {
            throw new BusinessException(IdentityErrorCode.TOO_MANY_LOGIN_ATTEMPTS);
        }
        Instant now = clock.instant();
        UserEntity user = authenticate(username, password, now);
        limiter.reset(username);

        Instant expiresAt = now.plus(policy.sessionTtl());
        UserSessionEntity session = sessions.save(UserSessionEntity.open(user.getId(), command.channel(),
                command.ipAddress(), command.userAgent(), expiresAt));
        String refresh = RefreshTokens.generate();
        tokens.save(UserTokenEntity.issue(session.getId(), TokenType.REFRESH, RefreshTokens.hash(refresh), expiresAt));
        AccessTokenIssuer.IssuedAccessToken access = accessTokens.issue(user.getId(), session.getId());
        return new TokenPair(access.value(), access.expiresAt(), refresh, expiresAt);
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
