package com.htv.identity.application;

import com.htv.identity.application.dto.MfaViews;
import com.htv.identity.application.port.RecoveryCodeHasher;
import com.htv.identity.application.port.SecretCipher;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.model.identity.MfaFactorEntity;
import com.htv.identity.domain.model.identity.MfaRecoveryCodeEntity;
import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.repository.MfaRepository;
import com.htv.identity.domain.repository.UserRoleAssignmentRepository;
import com.htv.shared.common.BusinessException;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Các bước MFA dùng chung cho đăng nhập, tự quản và quản trị: ai phải nhập mã, đăng ký, kiểm mã TOTP, dùng và tạo mã
 * khôi phục. Secret gốc chỉ tồn tại trong bộ nhớ trong lúc kiểm, rồi bị xóa trắng.
 */
@Component
public class MfaEngine {

    private final MfaSettings settings;
    private final MfaRepository mfa;
    private final UserRoleAssignmentRepository assignments;
    private final SecretCipher cipher;
    private final RecoveryCodeHasher hasher;
    private final Clock clock;

    public MfaEngine(MfaSettings settings, MfaRepository mfa, UserRoleAssignmentRepository assignments,
                     SecretCipher cipher, RecoveryCodeHasher hasher, Clock clock) {
        this.settings = settings;
        this.mfa = mfa;
        this.assignments = assignments;
        this.cipher = cipher;
        this.hasher = hasher;
        this.clock = clock;
    }

    public MfaSettings settings() {
        return settings;
    }

    /** @throws BusinessException {@code IDENTITY-4046} khi MFA của hệ thống đang tắt */
    public void requireEnabled() {
        if (!settings.enabled()) {
            throw new BusinessException(IdentityErrorCode.MFA_DISABLED);
        }
    }

    public enum LoginStep {
        /** Không cần MFA: phát token ngay. */
        NONE,
        /** Đã bật MFA: nhập mã. */
        VERIFY,
        /** Bị bắt buộc mà chưa đăng ký: đăng ký trước. */
        ENROLL
    }

    /** Bước sau khi mật khẩu đúng. MFA của hệ thống tắt thì luôn {@code NONE}. */
    public LoginStep loginStep(UserEntity user) {
        if (!settings.enabled()) {
            return LoginStep.NONE;
        }
        if (activeFactor(user.getId()).isPresent()) {
            return LoginStep.VERIFY;
        }
        return requiredRoles(user.getId()).isEmpty() && !user.isMfaRequired() ? LoginStep.NONE : LoginStep.ENROLL;
    }

    public List<String> requiredRoles(UUID userId) {
        return assignments.findEffectiveMfaRequiredRoleCodes(userId, clock.instant());
    }

    public boolean isRequired(UserEntity user) {
        return user.isMfaRequired() || !requiredRoles(user.getId()).isEmpty();
    }

    public MfaViews.Status status(UserEntity user) {
        Optional<MfaFactorEntity> factor = mfa.findFactor(user.getId());
        Instant now = clock.instant();
        String state = factor.map(f -> f.isActive() ? "ACTIVE" : f.isPendingUsable(now) ? "PENDING" : "NONE")
                .orElse("NONE");
        boolean active = "ACTIVE".equals(state);
        return new MfaViews.Status(settings.enabled(), state, active ? factor.get().getConfirmedAt() : null,
                active ? factor.get().getLastUsedAt() : null,
                active ? mfa.countUnusedRecoveryCodes(user.getId()) : 0, user.isMfaRequired(),
                requiredRoles(user.getId()));
    }

    /**
     * Tạo secret mới, factor ở trạng thái chờ. Gọi lại khi đang chờ thì thay secret (QR cũ hết tác dụng).
     *
     * @throws BusinessException {@code IDENTITY-4097} nếu đã bật MFA
     */
    public MfaViews.Enrollment begin(UserEntity user) {
        Optional<MfaFactorEntity> existing = mfa.findFactor(user.getId());
        if (existing.filter(MfaFactorEntity::isActive).isPresent()) {
            throw new BusinessException(IdentityErrorCode.MFA_ALREADY_ENROLLED);
        }
        byte[] secret = Totp.newSecret();
        try {
            SecretCipher.Sealed sealed = cipher.seal(secret, context(user.getId()));
            Instant expiresAt = clock.instant().plus(settings.enrollmentTtl());
            if (existing.isPresent()) {
                existing.get().replacePending(sealed.keyId(), sealed.ciphertext(), expiresAt);
            } else {
                mfa.save(MfaFactorEntity.pendingTotp(user.getId(), sealed.keyId(), sealed.ciphertext(), expiresAt));
            }
            return new MfaViews.Enrollment(Totp.Base32.encode(secret),
                    Totp.otpauthUri(settings.issuerName(), user.getUsername(), secret), expiresAt);
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
    }

    /**
     * Xác nhận mã đầu tiên: factor thành ACTIVE và tạo bộ mã khôi phục mới.
     *
     * @return mã khôi phục dạng gốc (chỉ trả một lần)
     * @throws BusinessException {@code IDENTITY-4045} nếu không có factor đang chờ (hoặc đã hết hạn),
     *                           {@code IDENTITY-4013} nếu mã sai
     */
    public List<String> confirm(UserEntity user, String code) {
        Instant now = clock.instant();
        MfaFactorEntity factor = mfa.findFactor(user.getId()).filter(f -> f.isPendingUsable(now))
                .orElseThrow(() -> new BusinessException(IdentityErrorCode.MFA_NOT_ENROLLED));
        long step = withSecret(factor, secret -> Totp.match(secret, code, now, null));
        if (step == Totp.NO_MATCH) {
            throw new BusinessException(IdentityErrorCode.INVALID_MFA_CODE);
        }
        factor.activate(step, now);
        return newRecoveryCodes(user.getId());
    }

    /** Mã TOTP đúng và chưa dùng; ghi bước đã dùng (một mã chỉ dùng được một lần). */
    public boolean checkTotp(UserEntity user, String code) {
        Instant now = clock.instant();
        Optional<MfaFactorEntity> factor = activeFactor(user.getId());
        if (factor.isEmpty()) {
            return false;
        }
        long step = withSecret(factor.get(), secret -> Totp.match(secret, code, now, factor.get().getLastUsedStep()));
        return step != Totp.NO_MATCH && mfa.advanceLastUsedStep(factor.get().getId(), step, now) == 1;
    }

    /** Mã khôi phục đúng và chưa dùng; đánh dấu đã dùng. */
    public boolean useRecoveryCode(UserEntity user, String code) {
        String normalized = RecoveryCodes.normalize(code);
        if (normalized == null || activeFactor(user.getId()).isEmpty()) {
            return false;
        }
        return mfa.useRecoveryCode(user.getId(), hasher.hash(user.getId(), normalized), clock.instant()) == 1;
    }

    /** Bỏ bộ mã cũ, tạo bộ mới. @return mã dạng gốc (chỉ trả một lần) */
    public List<String> newRecoveryCodes(UUID userId) {
        mfa.deleteRecoveryCodes(userId);
        List<String> codes = RecoveryCodes.generate(settings.recoveryCodeCount());
        mfa.saveRecoveryCodes(codes.stream()
                .map(c -> MfaRecoveryCodeEntity.of(userId, hasher.hash(userId, RecoveryCodes.normalize(c)))).toList());
        return codes;
    }

    public Optional<MfaFactorEntity> activeFactor(UUID userId) {
        return mfa.findFactor(userId).filter(MfaFactorEntity::isActive);
    }

    /** Xóa factor và mọi mã khôi phục (tắt, reset, xóa người dùng). */
    public void remove(UUID userId) {
        mfa.deleteAll(userId);
    }

    private long withSecret(MfaFactorEntity factor, java.util.function.ToLongFunction<byte[]> use) {
        byte[] secret = cipher.open(new SecretCipher.Sealed(factor.getSecretKeyId(), factor.getSecretCiphertext()),
                context(factor.getUserId()));
        try {
            return use.applyAsLong(secret);
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
    }

    /** Bản mã gắn với người dùng: chép sang người khác thì không giải mã được. */
    private static String context(UUID userId) {
        return "mfa-totp:" + userId;
    }
}
