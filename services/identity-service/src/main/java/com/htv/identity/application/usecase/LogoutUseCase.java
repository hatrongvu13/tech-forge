package com.htv.identity.application.usecase;

import com.htv.identity.application.RefreshTokens;
import com.htv.identity.domain.repository.SessionRepository;
import com.htv.identity.domain.repository.TokenRepository;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Đăng xuất: thu hồi phiên của refresh token. Gọi lại hoặc token lạ thì không làm gì (idempotent).
 * Access token còn sống tối đa vài phút, không có danh sách đen.
 */
@Service
public class LogoutUseCase {

    private final TokenRepository tokens;
    private final SessionRepository sessions;
    private final Clock clock;

    public LogoutUseCase(TokenRepository tokens, SessionRepository sessions, Clock clock) {
        this.tokens = tokens;
        this.sessions = sessions;
        this.clock = clock;
    }

    @Transactional
    public void execute(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            return;
        }
        Instant now = clock.instant();
        tokens.findByHash(RefreshTokens.hash(refreshToken)).ifPresent(token -> {
            tokens.revokeAllOfSession(token.getSessionId(), now);
            sessions.findById(token.getSessionId()).ifPresent(s -> s.revoke(now));
        });
    }
}
