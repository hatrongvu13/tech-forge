package com.htv.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.htv.api.model.CursorPage;
import com.htv.identity.application.dto.AuditLogView;
import com.htv.identity.application.dto.SessionView;
import com.htv.identity.application.port.LoginAttemptLimiter;
import com.htv.identity.application.port.PasswordHasher;
import com.htv.identity.application.usecase.AdminSessionsUseCase;
import com.htv.identity.application.usecase.GetUserPermissionsUseCase;
import com.htv.identity.application.usecase.QueryCatalogUseCase;
import com.htv.identity.application.usecase.SelfServiceUseCase;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.model.audit.AuditLogEntity;
import com.htv.identity.domain.model.identity.UserCredentialEntity;
import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.model.identity.UserSessionEntity;
import com.htv.identity.domain.repository.AuditLogRepository;
import com.htv.identity.domain.repository.CredentialRepository;
import com.htv.identity.domain.repository.PermissionCatalogRepository;
import com.htv.identity.domain.repository.PermissionQueryRepository;
import com.htv.identity.domain.repository.SessionRepository;
import com.htv.identity.domain.repository.TokenRepository;
import com.htv.identity.domain.repository.UserRepository;
import com.htv.shared.common.BusinessException;
import com.htv.shared.common.CommonErrorCode;
import com.htv.shared.common.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

/** Tự quản tài khoản (/me), phiên của người khác, danh mục quyền và nhật ký. Dùng mock, không cần DB. */
class SelfServiceTest {

    private static final Instant NOW = Instant.parse("2026-06-01T00:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final UUID me = UUID.randomUUID();
    private final UUID currentSession = UUID.randomUUID();

    private final UserRepository users = mock(UserRepository.class);
    private final CredentialRepository credentials = mock(CredentialRepository.class);
    private final SessionRepository sessions = mock(SessionRepository.class);
    private final TokenRepository refreshes = mock(TokenRepository.class);
    private final PasswordHasher hasher = mock(PasswordHasher.class);
    private final LoginAttemptLimiter limiter = mock(LoginAttemptLimiter.class);
    private final AuditLogRepository audit = mock(AuditLogRepository.class);
    private final SelfServiceUseCase self = new SelfServiceUseCase(users,
            new PasswordVerifier(credentials, hasher, limiter), sessions, refreshes, hasher, audit, clock);

    private final UserEntity user = withId(UserEntity.register("alice", null, null, null), me);
    private final UserCredentialEntity credential = UserCredentialEntity.local(me, "$2a$old");

    {
        when(users.findById(me)).thenReturn(Optional.of(user));
        when(credentials.findLocalByUserId(me)).thenReturn(Optional.of(credential));
    }

    private static <T> T withId(T entity, UUID id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }

    private static ErrorCode codeOf(Runnable action) {
        try {
            action.run();
        } catch (BusinessException e) {
            return e.getErrorCode();
        }
        throw new AssertionError("expected BusinessException");
    }

    @Test
    void changingThePasswordNeedsTheCurrentOneAndKeepsThisSession() {
        when(hasher.matches("old password ok", "$2a$old")).thenReturn(true);
        when(hasher.hash("brand new password")).thenReturn("$2a$new");

        self.changePassword(me, currentSession, null, "old password ok", "brand new password");

        assertThat(credential.getPasswordHash()).isEqualTo("$2a$new");
        verify(sessions).revokeAllOfUser(me, currentSession, NOW);
        verify(limiter, never()).recordFailure(anyString());
    }

    @Test
    void aWrongCurrentPasswordCountsAsAFailedLogin() {
        assertThat(codeOf(() -> self.changePassword(me, currentSession, null, "guess", "brand new password")))
                .isEqualTo(IdentityErrorCode.INVALID_CREDENTIALS);
        verify(limiter).recordFailure("alice");
        verify(sessions, never()).revokeAllOfUser(any(), any(), any());

        when(limiter.isBlocked("alice")).thenReturn(true);
        assertThat(codeOf(() -> self.changePassword(me, currentSession, null, "guess", "brand new password")))
                .isEqualTo(IdentityErrorCode.TOO_MANY_LOGIN_ATTEMPTS);
    }

    @Test
    void theNewPasswordFollowsThePolicy() {
        when(hasher.matches("old password ok", "$2a$old")).thenReturn(true);
        assertThat(codeOf(() -> self.changePassword(me, currentSession, null, "old password ok", "alice")))
                .isEqualTo(IdentityErrorCode.INVALID_PASSWORD);
        assertThat(credential.getPasswordHash()).isEqualTo("$2a$old");
    }

    @Test
    void updatesOwnProfile() {
        assertThat(self.updateProfile(me, null, new SelfServiceUseCase.Profile("a@x.test", null, "Alice")).email())
                .isEqualTo("a@x.test");
        assertThat(codeOf(() -> self.updateProfile(me, null, new SelfServiceUseCase.Profile(null, "abc", null))))
                .isEqualTo(CommonErrorCode.INVALID_REQUEST);
    }

    @Test
    void listsAndRevokesOnlyOwnSessions() {
        UserSessionEntity mine = withId(UserSessionEntity.open(me, "web", "1.1.1.1", "ua", NOW.plusSeconds(3600)), currentSession);
        UserSessionEntity other = withId(UserSessionEntity.open(me, "native", null, null, NOW.plusSeconds(3600)), UUID.randomUUID());
        when(sessions.findActiveByUserId(me, NOW)).thenReturn(List.of(mine, other));

        List<SessionView> list = self.sessions(me, currentSession);
        assertThat(list).extracting(SessionView::current).containsExactly(true, false);
        assertThat(list.get(0).amr()).isEqualTo("pwd");

        when(sessions.findById(other.getId())).thenReturn(Optional.of(other));
        self.revokeSession(me, null, other.getId());
        verify(refreshes).revokeAllOfSession(other.getId(), NOW);
        assertThat(other.getRevokedAt()).isEqualTo(NOW);

        UserSessionEntity someoneElse = withId(UserSessionEntity.open(UUID.randomUUID(), "web", null, null, NOW.plusSeconds(60)), UUID.randomUUID());
        when(sessions.findById(someoneElse.getId())).thenReturn(Optional.of(someoneElse));
        assertThat(codeOf(() -> self.revokeSession(me, null, someoneElse.getId()))).isEqualTo(IdentityErrorCode.SESSION_NOT_FOUND);
        assertThat(codeOf(() -> self.revokeSession(me, null, other.getId()))).isEqualTo(IdentityErrorCode.SESSION_NOT_FOUND);
    }

    // ------------------------------------------------------------ phiên của người khác

    @Test
    void adminRevokesSessionsOnlyOfSubordinates() {
        PermissionQueryRepository queries = mock(PermissionQueryRepository.class);
        GetUserPermissionsUseCase permissions = mock(GetUserPermissionsUseCase.class);
        AdminSessionsUseCase admin = new AdminSessionsUseCase(sessions,
                new AdminGuard(users, queries, permissions, clock), audit, clock);
        UUID adminId = UUID.randomUUID();
        when(permissions.execute(adminId)).thenReturn(Set.of("session:*"));
        when(queries.findHeldPermissionCodes(me, NOW)).thenReturn(Set.of("order:read"));
        assertThat(codeOf(() -> admin.revokeAll(adminId, null, me))).isEqualTo(IdentityErrorCode.NOT_SUBORDINATE);

        when(permissions.execute(adminId)).thenReturn(Set.of("*"));
        when(sessions.revokeAllOfUser(me, null, NOW)).thenReturn(2);
        assertThat(admin.revokeAll(adminId, null, me)).isEqualTo(2);
        ArgumentCaptor<AuditLogEntity> log = ArgumentCaptor.forClass(AuditLogEntity.class);
        verify(audit).save(log.capture());
        assertThat(log.getValue().getDetail()).isEqualTo("sessions 2");
    }

    // ------------------------------------------------------------ nhật ký

    @Test
    void auditLogsArePagedAndValidated() {
        PermissionCatalogRepository catalog = mock(PermissionCatalogRepository.class);
        QueryCatalogUseCase query = new QueryCatalogUseCase(catalog, audit);
        AuditLogEntity a = withId(AuditLogEntity.of(me, "X", "User", "1", null), UUID.randomUUID());
        AuditLogEntity b = withId(AuditLogEntity.of(me, "Y", "User", "1", null), UUID.randomUUID());
        when(audit.findPage(any(), isNull(), eq(2))).thenReturn(List.of(a, b));

        CursorPage<AuditLogView> page = query.auditLogs(new QueryCatalogUseCase.AuditQuery(me, " ", null, null, null,
                null, null, 1));
        assertThat(page.items()).extracting(AuditLogView::action).containsExactly("X");
        assertThat(page.nextCursor()).isEqualTo(a.getId().toString());

        assertThat(codeOf(() -> query.auditLogs(new QueryCatalogUseCase.AuditQuery(null, null, null, null, NOW, NOW,
                null, null)))).isEqualTo(CommonErrorCode.INVALID_REQUEST);
        assertThat(codeOf(() -> query.auditLogs(new QueryCatalogUseCase.AuditQuery(null, null, null, null, null, null,
                "nope", null)))).isEqualTo(CommonErrorCode.INVALID_REQUEST);
    }
}
