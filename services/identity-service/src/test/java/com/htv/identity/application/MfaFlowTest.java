package com.htv.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.htv.identity.application.dto.LoginResult;
import com.htv.identity.application.dto.MfaViews;
import com.htv.identity.application.port.AccessTokenIssuer;
import com.htv.identity.application.port.AccessTokenIssuer.IssuedAccessToken;
import com.htv.identity.application.port.LoginAttemptLimiter;
import com.htv.identity.application.port.MfaChallengeStore;
import com.htv.identity.application.port.PasswordHasher;
import com.htv.identity.application.port.RecoveryCodeHasher;
import com.htv.identity.application.port.SecretCipher;
import com.htv.identity.application.usecase.AdminMfaUseCase;
import com.htv.identity.application.usecase.GetUserPermissionsUseCase;
import com.htv.identity.application.usecase.LoginUseCase;
import com.htv.identity.application.usecase.MfaLoginUseCase;
import com.htv.identity.application.usecase.MfaSelfUseCase;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.model.identity.MfaFactorEntity;
import com.htv.identity.domain.model.identity.MfaRecoveryCodeEntity;
import com.htv.identity.domain.model.identity.UserCredentialEntity;
import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.model.identity.UserSessionEntity;
import com.htv.identity.domain.repository.AuditLogRepository;
import com.htv.identity.domain.repository.CredentialRepository;
import com.htv.identity.domain.repository.MfaRepository;
import com.htv.identity.domain.repository.PermissionQueryRepository;
import com.htv.identity.domain.repository.SessionRepository;
import com.htv.identity.domain.repository.TokenRepository;
import com.htv.identity.domain.repository.UserRepository;
import com.htv.identity.domain.repository.UserRoleAssignmentRepository;
import com.htv.shared.common.BusinessException;
import com.htv.shared.common.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Cả vòng MFA trên đối tượng giả trong bộ nhớ (không DB, không Redis): đăng ký, đăng nhập có mã, mã khôi phục, chống
 * dùng lại, giới hạn lần sai, bắt buộc theo role, tắt, admin reset.
 */
class MfaFlowTest {

    /** Đồng hồ chỉnh được: TOTP phụ thuộc thời gian. */
    static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-06-01T00:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }
    }

    /** Giữ đúng ngữ nghĩa của bản JPA: một mã/bước chỉ dùng một lần. */
    static final class InMemoryMfa implements MfaRepository {
        final Map<UUID, MfaFactorEntity> factors = new HashMap<>();
        final List<MfaRecoveryCodeEntity> codes = new ArrayList<>();
        final Map<String, Instant> used = new HashMap<>();

        @Override
        public MfaFactorEntity save(MfaFactorEntity factor) {
            ReflectionTestUtils.setField(factor, "id", UUID.randomUUID());
            factors.put(factor.getUserId(), factor);
            return factor;
        }

        @Override
        public Optional<MfaFactorEntity> findFactor(UUID userId) {
            return Optional.ofNullable(factors.get(userId));
        }

        @Override
        public int advanceLastUsedStep(UUID factorId, long step, Instant at) {
            for (MfaFactorEntity f : factors.values()) {
                if (f.getId().equals(factorId) && (f.getLastUsedStep() == null || f.getLastUsedStep() < step)) {
                    ReflectionTestUtils.setField(f, "lastUsedStep", step);
                    ReflectionTestUtils.setField(f, "lastUsedAt", at);
                    return 1;
                }
            }
            return 0;
        }

        @Override
        public void saveRecoveryCodes(List<MfaRecoveryCodeEntity> list) {
            codes.addAll(list);
        }

        @Override
        public int useRecoveryCode(UUID userId, String codeHash, Instant at) {
            boolean exists = codes.stream().anyMatch(c -> c.getUserId().equals(userId) && c.getCodeHash().equals(codeHash));
            return exists && used.putIfAbsent(userId + codeHash, at) == null ? 1 : 0;
        }

        @Override
        public long countUnusedRecoveryCodes(UUID userId) {
            return codes.stream().filter(c -> c.getUserId().equals(userId) && !used.containsKey(userId + c.getCodeHash())).count();
        }

        @Override
        public void deleteRecoveryCodes(UUID userId) {
            codes.removeIf(c -> c.getUserId().equals(userId));
            used.keySet().removeIf(k -> k.startsWith(userId.toString()));
        }

        @Override
        public void deleteAll(UUID userId) {
            deleteRecoveryCodes(userId);
            factors.remove(userId);
        }
    }

    static final class InMemoryChallenges implements MfaChallengeStore {
        final Map<String, Challenge> map = new HashMap<>();
        int next;

        @Override
        public String create(Challenge c, Duration ttl) {
            String id = "challenge-" + next++;
            map.put(id, c);
            return id;
        }

        @Override
        public Optional<Challenge> find(String id) {
            return Optional.ofNullable(map.get(id));
        }

        @Override
        public int recordFailure(String id) {
            Challenge c = map.get(id);
            if (c == null) {
                return 0;
            }
            Challenge n = new Challenge(c.userId(), c.purpose(), c.channel(), c.ipAddress(), c.userAgent(), c.failures() + 1);
            map.put(id, n);
            return n.failures();
        }

        @Override
        public Optional<Challenge> consume(String id) {
            return Optional.ofNullable(map.remove(id));
        }

        @Override
        public void delete(String id) {
            map.remove(id);
        }
    }

    /** "Mã hóa" giả: đảo byte và gắn context, đủ để kiểm rằng tầng application dùng đúng context. */
    static final class FakeCipher implements SecretCipher, RecoveryCodeHasher {
        @Override
        public Sealed seal(byte[] plaintext, String context) {
            byte[] out = new byte[plaintext.length];
            for (int i = 0; i < out.length; i++) {
                out[i] = (byte) ~plaintext[i];
            }
            return new Sealed(context, out);
        }

        @Override
        public byte[] open(Sealed sealed, String context) {
            if (!sealed.keyId().equals(context)) {
                throw new IllegalStateException("wrong context");
            }
            return seal(sealed.ciphertext(), context).ciphertext();
        }

        @Override
        public String hash(UUID userId, String normalizedCode) {
            try {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest((userId + ":" + normalizedCode).getBytes(StandardCharsets.UTF_8)));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private final MutableClock clock = new MutableClock();
    private final InMemoryMfa store = new InMemoryMfa();
    private final InMemoryChallenges challenges = new InMemoryChallenges();
    private final FakeCipher cipher = new FakeCipher();

    private final UserRepository users = mock(UserRepository.class);
    private final CredentialRepository credentials = mock(CredentialRepository.class);
    private final PasswordHasher hasher = mock(PasswordHasher.class);
    private final LoginAttemptLimiter limiter = mock(LoginAttemptLimiter.class);
    private final SessionRepository sessions = mock(SessionRepository.class);
    private final TokenRepository refreshes = mock(TokenRepository.class);
    private final AccessTokenIssuer accessTokens = mock(AccessTokenIssuer.class);
    private final UserRoleAssignmentRepository assignments = mock(UserRoleAssignmentRepository.class);
    private final AuditLogRepository audit = mock(AuditLogRepository.class);

    private MfaEngine engine(boolean enabled) {
        return new MfaEngine(new MfaSettings(enabled, "Tech Forge", Duration.ofMinutes(5), 5, Duration.ofMinutes(10), 10),
                store, assignments, cipher, cipher, clock);
    }

    private final MfaEngine mfa = engine(true);
    private final SessionIssuer sessionIssuer = new SessionIssuer(sessions, refreshes, accessTokens,
            new AuthPolicy(Duration.ofDays(14)), clock);
    private final PasswordVerifier passwords = new PasswordVerifier(credentials, hasher, limiter);
    private final LoginUseCase login = new LoginUseCase(users, credentials, hasher, limiter, sessionIssuer, mfa,
            challenges, clock);
    private final MfaLoginUseCase mfaLogin = new MfaLoginUseCase(mfa, challenges, users, passwords, sessionIssuer, audit);
    private final MfaSelfUseCase self = new MfaSelfUseCase(mfa, users, passwords, sessions, audit, clock);

    private final UUID aliceId = UUID.randomUUID();
    private final UserEntity alice = UserEntity.register("alice", null, null, null);
    private final UUID currentSession = UUID.randomUUID();

    {
        ReflectionTestUtils.setField(alice, "id", aliceId);
        when(users.findById(aliceId)).thenReturn(Optional.of(alice));
        when(users.findByUsername("alice")).thenReturn(Optional.of(alice));
        when(credentials.findLocalByUserId(aliceId)).thenReturn(Optional.of(UserCredentialEntity.local(aliceId, "$hash")));
        when(hasher.matches("right password", "$hash")).thenReturn(true);
        when(sessions.save(any())).thenAnswer(i -> {
            UserSessionEntity s = i.getArgument(0);
            ReflectionTestUtils.setField(s, "id", UUID.randomUUID());
            return s;
        });
        when(accessTokens.issue(any(), any(), any())).thenReturn(new IssuedAccessToken("jwt", clock.now.plusSeconds(300)));
    }

    private static ErrorCode codeOf(Runnable action) {
        try {
            action.run();
        } catch (BusinessException e) {
            return e.getErrorCode();
        }
        throw new AssertionError("expected BusinessException");
    }

    private LoginResult passwordLogin(String channel) {
        return login.execute(new LoginUseCase.Command("alice", "right password", channel, "10.0.0.1", "ua"));
    }

    private String codeNow(MfaViews.Enrollment e) {
        return Totp.code(Totp.Base32.decode(e.secret()), Totp.stepOf(clock.instant()));
    }

    /** Bật MFA cho alice qua API tự quản. @return bản đăng ký (để tính mã) */
    private MfaViews.Enrollment enrollAlice() {
        MfaViews.Enrollment e = self.begin(aliceId, "right password");
        assertThat(self.confirm(aliceId, currentSession, null, codeNow(e)).codes()).hasSize(10);
        clock.advance(Duration.ofSeconds(30)); // bước sau: mã mới
        return e;
    }

    // ================================================================ mặc định tắt

    @Test
    void whenMfaIsOffNothingChangesAndEveryMfaApiIsUnavailable() {
        MfaEngine off = engine(false);
        alice.requireMfa(true);
        LoginUseCase plain = new LoginUseCase(users, credentials, hasher, limiter, sessionIssuer, off, challenges, clock);

        LoginResult result = plain.execute(new LoginUseCase.Command("alice", "right password", "web", null, null));

        assertThat(result.tokens()).isNotNull();
        verify(accessTokens).issue(any(), any(), eq("pwd"));
        MfaSelfUseCase offSelf = new MfaSelfUseCase(off, users, passwords, sessions, audit, clock);
        assertThat(codeOf(() -> offSelf.status(aliceId))).isEqualTo(IdentityErrorCode.MFA_DISABLED);
        assertThat(codeOf(() -> offSelf.begin(aliceId, "right password"))).isEqualTo(IdentityErrorCode.MFA_DISABLED);
        MfaLoginUseCase offLogin = new MfaLoginUseCase(off, challenges, users, passwords, sessionIssuer, audit);
        assertThat(codeOf(() -> offLogin.verify("x", "123456", null, "web"))).isEqualTo(IdentityErrorCode.MFA_DISABLED);
    }

    @Test
    void withMfaOnButNotSetUpLoginIsUnchanged() {
        assertThat(passwordLogin("web").tokens()).isNotNull();
        verify(limiter).reset("alice");
    }

    // ================================================================ đăng ký

    @Test
    void enrollmentNeedsThePasswordAndAValidFirstCode() {
        when(hasher.matches("guess", "$hash")).thenReturn(false);
        assertThat(codeOf(() -> self.begin(aliceId, "guess"))).isEqualTo(IdentityErrorCode.INVALID_CREDENTIALS);

        MfaViews.Enrollment e = self.begin(aliceId, "right password");
        assertThat(e.otpauthUri()).startsWith("otpauth://totp/Tech%20Forge:alice?secret=" + e.secret());
        assertThat(self.status(aliceId).state()).isEqualTo("PENDING");
        // secret không nằm nguyên văn trong kho
        assertThat(store.factors.get(aliceId).getSecretCiphertext()).isNotEqualTo(Totp.Base32.decode(e.secret()));

        assertThat(codeOf(() -> self.confirm(aliceId, currentSession, null, "000000"))).isEqualTo(IdentityErrorCode.INVALID_MFA_CODE);
        verify(limiter, times(2)).recordFailure("alice"); // mật khẩu sai ở trên + mã sai

        MfaViews.RecoveryCodes codes = self.confirm(aliceId, currentSession, null, codeNow(e));
        assertThat(codes.codes()).hasSize(10);
        assertThat(self.status(aliceId).state()).isEqualTo("ACTIVE");
        assertThat(self.status(aliceId).recoveryCodesLeft()).isEqualTo(10);
        verify(sessions).revokeAllOfUser(aliceId, currentSession, clock.instant());
        assertThat(codeOf(() -> self.begin(aliceId, "right password"))).isEqualTo(IdentityErrorCode.MFA_ALREADY_ENROLLED);
    }

    @Test
    void aPendingEnrollmentExpires() {
        MfaViews.Enrollment e = self.begin(aliceId, "right password");
        clock.advance(Duration.ofMinutes(11));
        assertThat(codeOf(() -> self.confirm(aliceId, currentSession, null, codeNow(e)))).isEqualTo(IdentityErrorCode.MFA_NOT_ENROLLED);
    }

    // ================================================================ đăng nhập có MFA

    @Test
    void loginWithMfaNeedsTheCodeAndOnlyThenIssuesTokens() {
        MfaViews.Enrollment e = enrollAlice();

        LoginResult step1 = passwordLogin("web");
        assertThat(step1.tokens()).isNull();
        assertThat(step1.mfa().purpose()).isEqualTo(MfaChallengeStore.Purpose.VERIFY);
        verify(limiter, never()).reset("alice"); // chưa qua MFA thì chưa xóa bộ đếm lần sai
        verify(sessions, never()).save(any());

        assertThat(mfaLogin.verify(step1.mfa().challengeId(), codeNow(e), null, "web")).isNotNull();
        verify(accessTokens).issue(eq(aliceId), any(), eq("pwd otp"));
        verify(limiter).reset("alice");
        // bước đã dùng
        assertThat(codeOf(() -> mfaLogin.verify(step1.mfa().challengeId(), codeNow(e), null, "web")))
                .isEqualTo(IdentityErrorCode.INVALID_MFA_CHALLENGE);
    }

    @Test
    void theSameCodeCannotBeUsedTwice() {
        MfaViews.Enrollment e = enrollAlice();
        String code = codeNow(e);
        mfaLogin.verify(passwordLogin("web").mfa().challengeId(), code, null, "web");

        String second = passwordLogin("web").mfa().challengeId();
        assertThat(codeOf(() -> mfaLogin.verify(second, code, null, "web"))).isEqualTo(IdentityErrorCode.INVALID_MFA_CODE);
    }

    @Test
    void fiveWrongCodesKillTheChallengeAndEachCountsAsAFailedLogin() {
        enrollAlice();
        String id = passwordLogin("web").mfa().challengeId();
        for (int i = 0; i < 5; i++) {
            assertThat(codeOf(() -> mfaLogin.verify(id, "000000", null, "web"))).isEqualTo(IdentityErrorCode.INVALID_MFA_CODE);
        }
        verify(limiter, times(5)).recordFailure("alice");
        assertThat(codeOf(() -> mfaLogin.verify(id, "000000", null, "web"))).isEqualTo(IdentityErrorCode.INVALID_MFA_CHALLENGE);

        // bị tạm khóa thì không thử tiếp được, kể cả với bước mới
        when(limiter.isBlocked("alice")).thenReturn(true);
        assertThat(codeOf(() -> passwordLogin("web"))).isEqualTo(IdentityErrorCode.TOO_MANY_LOGIN_ATTEMPTS);
    }

    @Test
    void theChallengeIsBoundToTheChannelAndNeedsExactlyOneCode() {
        MfaViews.Enrollment e = enrollAlice();
        String id = passwordLogin("web").mfa().challengeId();
        assertThat(codeOf(() -> mfaLogin.verify(id, codeNow(e), null, "android"))).isEqualTo(IdentityErrorCode.INVALID_MFA_CHALLENGE);
        assertThat(codeOf(() -> mfaLogin.verify(id, codeNow(e), "ABCDE-FGHJK", "web"))).isEqualTo(IdentityErrorCode.INVALID_MFA_REQUEST);
        assertThat(codeOf(() -> mfaLogin.verify(id, " ", null, "web"))).isEqualTo(IdentityErrorCode.INVALID_MFA_REQUEST);
        assertThat(codeOf(() -> mfaLogin.verify("forged", codeNow(e), null, "web"))).isEqualTo(IdentityErrorCode.INVALID_MFA_CHALLENGE);
    }

    @Test
    void aRecoveryCodeWorksExactlyOnce() {
        MfaViews.Enrollment e = self.begin(aliceId, "right password");
        List<String> codes = self.confirm(aliceId, currentSession, null, codeNow(e)).codes();

        assertThat(mfaLogin.verify(passwordLogin("android").mfa().challengeId(), null, codes.get(3).toLowerCase(), "android"))
                .isNotNull();
        assertThat(self.status(aliceId).recoveryCodesLeft()).isEqualTo(9);
        String again = passwordLogin("android").mfa().challengeId();
        assertThat(codeOf(() -> mfaLogin.verify(again, null, codes.get(3), "android"))).isEqualTo(IdentityErrorCode.INVALID_MFA_CODE);
    }

    @Test
    void aUserLockedMidwayLosesTheChallenge() {
        MfaViews.Enrollment e = enrollAlice();
        String id = passwordLogin("web").mfa().challengeId();
        alice.changeStatus(com.htv.identity.domain.enums.UserStatus.LOCKED);
        assertThat(codeOf(() -> mfaLogin.verify(id, codeNow(e), null, "web"))).isEqualTo(IdentityErrorCode.INVALID_MFA_CHALLENGE);
        assertThat(challenges.map).isEmpty();
    }

    // ================================================================ bắt buộc

    @Test
    void requiredByARoleForcesEnrollmentDuringLogin() {
        when(assignments.findEffectiveMfaRequiredRoleCodes(eq(aliceId), any())).thenReturn(List.of("USER_ADMIN"));

        LoginResult step1 = passwordLogin("web");
        assertThat(step1.mfa().purpose()).isEqualTo(MfaChallengeStore.Purpose.ENROLL);
        String id = step1.mfa().challengeId();
        // bước ENROLL không dùng để nhập mã đăng nhập được
        assertThat(codeOf(() -> mfaLogin.verify(id, "123456", null, "web"))).isEqualTo(IdentityErrorCode.INVALID_MFA_CHALLENGE);

        MfaViews.Enrollment e = mfaLogin.beginEnrollment(id, "web");
        MfaViews.EnrolledLogin done = mfaLogin.confirmEnrollment(id, codeNow(e), "web");
        assertThat(done.tokens()).isNotNull();
        assertThat(done.recoveryCodes()).hasSize(10);
        verify(accessTokens).issue(eq(aliceId), any(), eq("pwd otp"));

        // bị bắt buộc thì không tự tắt được
        clock.advance(Duration.ofSeconds(30));
        assertThat(codeOf(() -> self.disable(aliceId, currentSession, null, "right password", codeNow(e))))
                .isEqualTo(IdentityErrorCode.MFA_REQUIRED_BY_POLICY);
        assertThat(self.status(aliceId).requiredByRoles()).containsExactly("USER_ADMIN");
    }

    @Test
    void disablingNeedsPasswordAndCode() {
        MfaViews.Enrollment e = enrollAlice();
        assertThat(codeOf(() -> self.disable(aliceId, currentSession, null, "right password", "000000")))
                .isEqualTo(IdentityErrorCode.INVALID_MFA_CODE);
        assertThat(self.status(aliceId).state()).isEqualTo("ACTIVE");

        self.disable(aliceId, currentSession, null, "right password", codeNow(e));
        assertThat(self.status(aliceId).state()).isEqualTo("NONE");
        assertThat(passwordLogin("web").tokens()).isNotNull();
    }

    @Test
    void regeneratingRecoveryCodesInvalidatesTheOldSet() {
        MfaViews.Enrollment e = self.begin(aliceId, "right password");
        List<String> old = self.confirm(aliceId, currentSession, null, codeNow(e)).codes();
        clock.advance(Duration.ofSeconds(30));
        List<String> fresh = self.regenerateRecoveryCodes(aliceId, null, codeNow(e)).codes();

        assertThat(fresh).doesNotContainAnyElementsOf(old);
        String id = passwordLogin("web").mfa().challengeId();
        assertThat(codeOf(() -> mfaLogin.verify(id, null, old.get(0), "web"))).isEqualTo(IdentityErrorCode.INVALID_MFA_CODE);
        assertThat(mfaLogin.verify(id, null, fresh.get(0), "web")).isNotNull();
    }

    // ================================================================ admin

    @Test
    void anAdminResetsTheMfaOfASubordinateOnly() {
        enrollAlice();
        UUID adminId = UUID.randomUUID();
        PermissionQueryRepository queries = mock(PermissionQueryRepository.class);
        GetUserPermissionsUseCase permissions = mock(GetUserPermissionsUseCase.class);
        AdminMfaUseCase admin = new AdminMfaUseCase(mfa, new AdminGuard(users, queries, permissions, clock), users,
                sessions, audit, clock);
        when(queries.findHeldPermissionCodes(eq(aliceId), any())).thenReturn(Set.of("order:read", "billing:pay"));

        when(permissions.execute(adminId)).thenReturn(Set.of("mfa:*", "order:*"));
        assertThat(codeOf(() -> admin.reset(adminId, null, aliceId))).isEqualTo(IdentityErrorCode.NOT_SUBORDINATE);
        assertThat(codeOf(() -> admin.status(adminId, aliceId))).isEqualTo(IdentityErrorCode.NOT_SUBORDINATE);

        when(permissions.execute(adminId)).thenReturn(Set.of("mfa:*", "order:*", "billing:*"));
        assertThat(admin.status(adminId, aliceId).state()).isEqualTo("ACTIVE");
        admin.reset(adminId, "10.0.0.9", aliceId);

        assertThat(store.factors).doesNotContainKey(aliceId);
        assertThat(store.codes).isEmpty();
        verify(sessions).revokeAllOfUser(aliceId, null, clock.instant());
        assertThat(passwordLogin("web").tokens()).isNotNull();

        // bắt buộc rồi đăng nhập: phải đăng ký lại
        admin.setRequired(adminId, null, aliceId, true, alice.getVersion());
        assertThat(passwordLogin("web").mfa().purpose()).isEqualTo(MfaChallengeStore.Purpose.ENROLL);
        assertThat(codeOf(() -> admin.setRequired(adminId, null, aliceId, false, 99))).isEqualTo(IdentityErrorCode.VERSION_CONFLICT);
    }
}
