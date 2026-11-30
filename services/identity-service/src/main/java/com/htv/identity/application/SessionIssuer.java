package com.htv.identity.application;

import com.htv.identity.application.dto.TokenPair;
import com.htv.identity.application.port.AccessTokenIssuer;
import com.htv.identity.domain.enums.TokenType;
import com.htv.identity.domain.model.identity.UserSessionEntity;
import com.htv.identity.domain.model.identity.UserTokenEntity;
import com.htv.identity.domain.repository.SessionRepository;
import com.htv.identity.domain.repository.TokenRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Mở phiên và phát cặp access/refresh sau khi người dùng đã xác thực xong (chỉ mật khẩu, hoặc mật khẩu và MFA).
 * Dùng chung cho đăng nhập thường và bước nhập mã MFA.
 */
@Component
public class SessionIssuer {

    public static final String AMR_PASSWORD = "pwd";
    public static final String AMR_PASSWORD_OTP = "pwd otp";

    private final SessionRepository sessions;
    private final TokenRepository refreshes;
    private final AccessTokenIssuer accessTokens;
    private final AuthPolicy policy;
    private final Clock clock;

    public SessionIssuer(SessionRepository sessions, TokenRepository refreshes, AccessTokenIssuer accessTokens,
                         AuthPolicy policy, Clock clock) {
        this.sessions = sessions;
        this.refreshes = refreshes;
        this.accessTokens = accessTokens;
        this.policy = policy;
        this.clock = clock;
    }

    public TokenPair open(UUID userId, String channel, String ipAddress, String userAgent, String amr) {
        Instant expiresAt = clock.instant().plus(policy.sessionTtl());
        UserSessionEntity session = sessions.save(UserSessionEntity.open(userId, channel, ipAddress, userAgent,
                expiresAt, amr));
        String refresh = RefreshTokens.generate();
        refreshes.save(UserTokenEntity.issue(session.getId(), TokenType.REFRESH, RefreshTokens.hash(refresh), expiresAt));
        AccessTokenIssuer.IssuedAccessToken access = accessTokens.issue(userId, session.getId(), amr);
        return new TokenPair(access.value(), access.expiresAt(), refresh, expiresAt);
    }
}
