package com.htv.identity.application.usecase;

import com.htv.identity.application.RefreshTokens;
import com.htv.identity.application.dto.TokenPair;
import com.htv.identity.application.port.AccessTokenIssuer;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.enums.TokenType;
import com.htv.identity.domain.enums.UserStatus;
import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.model.identity.UserSessionEntity;
import com.htv.identity.domain.model.identity.UserTokenEntity;
import com.htv.identity.domain.repository.SessionRepository;
import com.htv.identity.domain.repository.TokenRepository;
import com.htv.identity.domain.repository.UserRepository;
import com.htv.shared.common.BusinessException;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Đổi refresh token lấy cặp token mới (xoay vòng). Mỗi refresh token dùng được đúng một lần.
 *
 * <p>Dùng lại token đã dùng (hoặc hai lần làm mới cùng lúc bằng một token) bị coi là token có thể đã lộ:
 * cả phiên bị thu hồi. Client phải gộp các lần làm mới đồng thời thành một (single-flight).
 *
 * <p>{@code noRollbackFor}: việc thu hồi phiên phải được lưu dù lệnh trả lỗi.
 */
@Service
public class RefreshTokenUseCase {

    private static final Logger LOG = LoggerFactory.getLogger(RefreshTokenUseCase.class);

    private final TokenRepository tokens;
    private final SessionRepository sessions;
    private final UserRepository users;
    private final AccessTokenIssuer accessTokens;
    private final Clock clock;

    public RefreshTokenUseCase(TokenRepository tokens, SessionRepository sessions, UserRepository users,
                               AccessTokenIssuer accessTokens, Clock clock) {
        this.tokens = tokens;
        this.sessions = sessions;
        this.users = users;
        this.accessTokens = accessTokens;
        this.clock = clock;
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public TokenPair execute(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw invalid();
        }
        Instant now = clock.instant();
        UserTokenEntity old = tokens.findByHash(RefreshTokens.hash(refreshToken)).orElseThrow(this::invalid);

        // revokeIfActive là một câu lệnh nguyên tử: chỉ một bên thắng khi hai lần làm mới đến cùng lúc.
        if (old.getRevokedAt() != null || tokens.revokeIfActive(old.getId(), now) == 0) {
            LOG.warn("Refresh token reuse detected, revoking session {}", old.getSessionId());
            revokeSession(old.getSessionId(), now);
            throw invalid();
        }
        if (!now.isBefore(old.getExpiresAt())) {
            throw invalid();
        }
        UserSessionEntity session = sessions.findById(old.getSessionId()).orElseThrow(this::invalid);
        if (!session.isActive(now)) {
            throw invalid();
        }
        UserEntity user = users.findById(session.getUserId()).orElse(null);
        if (user == null || user.getStatus() != UserStatus.ACTIVE) {
            revokeSession(session.getId(), now);
            throw invalid();
        }

        String next = RefreshTokens.generate();
        tokens.save(UserTokenEntity.issue(session.getId(), TokenType.REFRESH, RefreshTokens.hash(next),
                session.getExpiresAt()));
        AccessTokenIssuer.IssuedAccessToken access = accessTokens.issue(user.getId(), session.getId(), session.getAmr());
        return new TokenPair(access.value(), access.expiresAt(), next, session.getExpiresAt());
    }

    private void revokeSession(java.util.UUID sessionId, Instant now) {
        tokens.revokeAllOfSession(sessionId, now);
        sessions.findById(sessionId).ifPresent(s -> s.revoke(now));
    }

    private BusinessException invalid() {
        return new BusinessException(IdentityErrorCode.INVALID_REFRESH_TOKEN);
    }
}
