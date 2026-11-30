package com.htv.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.htv.identity.application.dto.TokenPair;
import com.htv.identity.application.port.AccessTokenIssuer;
import com.htv.identity.application.port.AccessTokenIssuer.IssuedAccessToken;
import com.htv.identity.application.port.LoginAttemptLimiter;
import com.htv.identity.application.port.PasswordHasher;
import com.htv.identity.application.usecase.LoginUseCase;
import com.htv.identity.application.usecase.RefreshTokenUseCase;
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
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** Logic đăng nhập và xoay vòng refresh, bằng mock. Không cần DB hay Docker. */
class AuthUseCasesTest {

    private static final Instant NOW = Instant.parse("2026-11-29T00:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private final UserRepository users = mock(UserRepository.class);
    private final CredentialRepository credentials = mock(CredentialRepository.class);
    private final SessionRepository sessions = mock(SessionRepository.class);
    private final TokenRepository tokens = mock(TokenRepository.class);
    private final PasswordHasher hasher = mock(PasswordHasher.class);
    private final AccessTokenIssuer accessTokens = mock(AccessTokenIssuer.class);
    private final LoginAttemptLimiter limiter = mock(LoginAttemptLimiter.class);

    private final AuthPolicy policy = new AuthPolicy(Duration.ofDays(14));
    private final UUID userId = UUID.randomUUID();
    private UserEntity user;

    private LoginUseCase login;
    private RefreshTokenUseCase refresh;

    @BeforeEach
    void setUp() {
        user = UserEntity.register("alice", null, null, "Alice");
        ReflectionTestUtils.setField(user, "id", userId);
        when(sessions.save(any())).thenAnswer(i -> {
            UserSessionEntity s = i.getArgument(0);
            ReflectionTestUtils.setField(s, "id", UUID.randomUUID());
            return s;
        });
        when(tokens.save(any())).thenAnswer(i -> i.getArgument(0));
        when(accessTokens.issue(any(), any(), any())).thenReturn(new IssuedAccessToken("jwt", NOW.plusSeconds(300)));
        MfaEngine mfaOff = new MfaEngine(new MfaSettings(false, "Test", Duration.ofMinutes(5), 5, Duration.ofMinutes(10), 10),
                mock(com.htv.identity.domain.repository.MfaRepository.class),
                mock(com.htv.identity.domain.repository.UserRoleAssignmentRepository.class),
                mock(com.htv.identity.application.port.SecretCipher.class),
                mock(com.htv.identity.application.port.RecoveryCodeHasher.class), clock);
        login = new LoginUseCase(users, credentials, hasher, limiter,
                new SessionIssuer(sessions, tokens, accessTokens, policy, clock), mfaOff,
                mock(com.htv.identity.application.port.MfaChallengeStore.class), clock);
        refresh = new RefreshTokenUseCase(tokens, sessions, users, accessTokens, clock);
    }

    private LoginUseCase.Command command(String username, String password) {
        return new LoginUseCase.Command(username, password, "web", "127.0.0.1", "test");
    }

    private void givenLocalPassword(String hash) {
        when(users.findByUsername("alice")).thenReturn(Optional.of(user));
        when(credentials.findLocalByUserId(userId))
                .thenReturn(Optional.of(UserCredentialEntity.local(userId, hash)));
    }

    // ------------------------------------------------------------------ login

    @Test
    void loginSucceedsAndStoresOnlyTheHashOfTheRefreshToken() {
        givenLocalPassword("hash");
        when(hasher.matches("secret-password", "hash")).thenReturn(true);

        TokenPair pair = login.execute(command("alice", "secret-password")).tokens();

        assertThat(pair.accessToken()).isEqualTo("jwt");
        assertThat(pair.refreshToken()).isNotBlank();
        assertThat(pair.refreshExpiresAt()).isEqualTo(NOW.plus(Duration.ofDays(14)));
        var saved = org.mockito.ArgumentCaptor.forClass(UserTokenEntity.class);
        verify(tokens).save(saved.capture());
        assertThat(saved.getValue().getTokenHash()).isEqualTo(RefreshTokens.hash(pair.refreshToken()))
                .isNotEqualTo(pair.refreshToken());
        verify(limiter).reset("alice");
    }

    @Test
    void wrongPasswordAndUnknownUserGiveTheSameError() {
        givenLocalPassword("hash");
        when(hasher.matches(anyString(), anyString())).thenReturn(false);
        when(users.findByUsername("nobody")).thenReturn(Optional.empty());

        BusinessException wrong = catchBusiness(() -> login.execute(command("alice", "bad")));
        BusinessException unknown = catchBusiness(() -> login.execute(command("nobody", "bad")));

        assertThat(wrong.getErrorCode()).isEqualTo(IdentityErrorCode.INVALID_CREDENTIALS)
                .isEqualTo(unknown.getErrorCode());
        verify(hasher).spendTimeLikeMatch("bad");
        verify(limiter).recordFailure("alice");
        verify(limiter).recordFailure("nobody");
        verify(sessions, never()).save(any());
    }

    @Test
    void inactiveUserCannotLogInEvenWithTheRightPassword() {
        user.changeStatus(UserStatus.LOCKED);
        givenLocalPassword("hash");
        when(hasher.matches("secret-password", "hash")).thenReturn(true);

        assertThat(catchBusiness(() -> login.execute(command("alice", "secret-password"))).getErrorCode())
                .isEqualTo(IdentityErrorCode.INVALID_CREDENTIALS);
    }

    @Test
    void blockedUsernameIsRejectedBeforeAnyPasswordCheck() {
        when(limiter.isBlocked("alice")).thenReturn(true);

        assertThat(catchBusiness(() -> login.execute(command("alice", "x"))).getErrorCode())
                .isEqualTo(IdentityErrorCode.TOO_MANY_LOGIN_ATTEMPTS);
        verify(hasher, never()).matches(anyString(), anyString());
    }

    @Test
    void passwordLongerThanBcryptLimitIsRejectedWithoutMatching() {
        givenLocalPassword("hash");

        assertThat(catchBusiness(() -> login.execute(command("alice", "a".repeat(73)))).getErrorCode())
                .isEqualTo(IdentityErrorCode.INVALID_CREDENTIALS);
        verify(hasher, never()).matches(anyString(), anyString());
    }

    // ---------------------------------------------------------------- refresh

    private UserTokenEntity storedToken(String raw, UUID sessionId, Instant expiresAt) {
        UserTokenEntity t = UserTokenEntity.issue(sessionId, TokenType.REFRESH, RefreshTokens.hash(raw), expiresAt);
        ReflectionTestUtils.setField(t, "id", UUID.randomUUID());
        when(tokens.findByHash(RefreshTokens.hash(raw))).thenReturn(Optional.of(t));
        return t;
    }

    private UserSessionEntity activeSession() {
        UserSessionEntity s = UserSessionEntity.open(userId, "web", null, null, NOW.plus(Duration.ofDays(10)));
        ReflectionTestUtils.setField(s, "id", UUID.randomUUID());
        when(sessions.findById(s.getId())).thenReturn(Optional.of(s));
        when(users.findById(userId)).thenReturn(Optional.of(user));
        return s;
    }

    @Test
    void refreshRotatesAndKeepsTheSessionExpiry() {
        UserSessionEntity session = activeSession();
        UserTokenEntity old = storedToken("old-token", session.getId(), NOW.plus(Duration.ofDays(10)));
        when(tokens.revokeIfActive(old.getId(), NOW)).thenReturn(1);

        TokenPair pair = refresh.execute("old-token");

        assertThat(pair.refreshToken()).isNotEqualTo("old-token");
        assertThat(pair.refreshExpiresAt()).isEqualTo(session.getExpiresAt());
        verify(tokens).revokeIfActive(old.getId(), NOW);
    }

    @Test
    void reusingAnAlreadyRevokedRefreshTokenRevokesTheWholeSession() {
        UserSessionEntity session = activeSession();
        UserTokenEntity old = storedToken("old-token", session.getId(), NOW.plus(Duration.ofDays(10)));
        old.revoke(NOW.minusSeconds(60));

        BusinessException e = catchBusiness(() -> refresh.execute("old-token"));

        assertThat(e.getErrorCode()).isEqualTo(IdentityErrorCode.INVALID_REFRESH_TOKEN);
        verify(tokens).revokeAllOfSession(session.getId(), NOW);
        assertThat(session.getRevokedAt()).isEqualTo(NOW);
    }

    @Test
    void losingTheRaceOnTheSameTokenAlsoRevokesTheSession() {
        UserSessionEntity session = activeSession();
        UserTokenEntity old = storedToken("old-token", session.getId(), NOW.plus(Duration.ofDays(10)));
        when(tokens.revokeIfActive(old.getId(), NOW)).thenReturn(0);

        assertThat(catchBusiness(() -> refresh.execute("old-token")).getErrorCode())
                .isEqualTo(IdentityErrorCode.INVALID_REFRESH_TOKEN);
        verify(tokens).revokeAllOfSession(session.getId(), NOW);
    }

    @Test
    void unknownBlankAndExpiredTokensAreRejected() {
        UserSessionEntity session = activeSession();
        UserTokenEntity expired = storedToken("expired", session.getId(), NOW.minusSeconds(1));
        when(tokens.revokeIfActive(expired.getId(), NOW)).thenReturn(1);
        when(tokens.findByHash(RefreshTokens.hash("unknown"))).thenReturn(Optional.empty());

        for (String token : new String[] {"unknown", "expired", " ", null}) {
            assertThat(catchBusiness(() -> refresh.execute(token)).getErrorCode())
                    .isEqualTo(IdentityErrorCode.INVALID_REFRESH_TOKEN);
        }
    }

    @Test
    void refreshFailsAndRevokesWhenTheUserIsNoLongerActive() {
        UserSessionEntity session = activeSession();
        UserTokenEntity old = storedToken("old-token", session.getId(), NOW.plus(Duration.ofDays(10)));
        when(tokens.revokeIfActive(old.getId(), NOW)).thenReturn(1);
        user.changeStatus(UserStatus.INACTIVE);

        assertThat(catchBusiness(() -> refresh.execute("old-token")).getErrorCode())
                .isEqualTo(IdentityErrorCode.INVALID_REFRESH_TOKEN);
        verify(tokens).revokeAllOfSession(session.getId(), NOW);
    }

    private static BusinessException catchBusiness(Runnable action) {
        try {
            action.run();
        } catch (BusinessException e) {
            return e;
        }
        throw new AssertionError("expected BusinessException");
    }
}
