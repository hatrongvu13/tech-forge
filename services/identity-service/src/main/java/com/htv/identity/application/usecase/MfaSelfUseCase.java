package com.htv.identity.application.usecase;

import com.htv.identity.application.MfaEngine;
import com.htv.identity.application.PasswordVerifier;
import com.htv.identity.application.dto.MfaViews;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.model.audit.AuditLogEntity;
import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.repository.AuditLogRepository;
import com.htv.identity.domain.repository.SessionRepository;
import com.htv.identity.domain.repository.UserRepository;
import com.htv.shared.common.BusinessException;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Người dùng tự quản MFA của mình (cần JWT). Thao tác nhạy cảm hỏi lại mật khẩu hoặc mã: ai cầm được máy đang đăng
 * nhập cũng không tắt được MFA. Bật hay tắt MFA đăng xuất mọi phiên KHÁC.
 */
@Service
public class MfaSelfUseCase {

    private final MfaEngine mfa;
    private final UserRepository users;
    private final PasswordVerifier passwords;
    private final SessionRepository sessions;
    private final AuditLogRepository audit;
    private final Clock clock;

    public MfaSelfUseCase(MfaEngine mfa, UserRepository users, PasswordVerifier passwords, SessionRepository sessions,
                          AuditLogRepository audit, Clock clock) {
        this.mfa = mfa;
        this.users = users;
        this.passwords = passwords;
        this.sessions = sessions;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public MfaViews.Status status(UUID userId) {
        mfa.requireEnabled();
        return mfa.status(me(userId));
    }

    @Transactional
    public MfaViews.Enrollment begin(UUID userId, String password) {
        mfa.requireEnabled();
        UserEntity user = me(userId);
        passwords.verify(user, password);
        return mfa.begin(user);
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public MfaViews.RecoveryCodes confirm(UUID userId, UUID currentSessionId, String ip, String code) {
        mfa.requireEnabled();
        UserEntity user = me(userId);
        passwords.requireNotBlocked(user);
        List<String> codes;
        try {
            codes = mfa.confirm(user, code);
        } catch (BusinessException e) {
            if (e.getErrorCode() == IdentityErrorCode.INVALID_MFA_CODE) {
                passwords.recordFailure(user);
            }
            throw e;
        }
        sessions.revokeAllOfUser(userId, currentSessionId, clock.instant());
        audit.save(AuditLogEntity.of(userId, "MFA_ENROLLED", "User", userId.toString(), ip));
        return new MfaViews.RecoveryCodes(codes);
    }

    /** Tạo bộ mã khôi phục mới (bộ cũ hết tác dụng). Cần mã TOTP hiện tại. */
    @Transactional(noRollbackFor = BusinessException.class)
    public MfaViews.RecoveryCodes regenerateRecoveryCodes(UUID userId, String ip, String code) {
        mfa.requireEnabled();
        UserEntity user = me(userId);
        requireActive(userId);
        requireCode(user, code);
        List<String> codes = mfa.newRecoveryCodes(userId);
        audit.save(AuditLogEntity.of(userId, "MFA_RECOVERY_REGENERATED", "User", userId.toString(), ip));
        return new MfaViews.RecoveryCodes(codes);
    }

    /** Tắt MFA: cần mật khẩu và mã TOTP. Bị bắt buộc thì không tắt được ({@code IDENTITY-4033}). */
    @Transactional(noRollbackFor = BusinessException.class)
    public void disable(UUID userId, UUID currentSessionId, String ip, String password, String code) {
        mfa.requireEnabled();
        UserEntity user = me(userId);
        if (mfa.isRequired(user)) {
            throw new BusinessException(IdentityErrorCode.MFA_REQUIRED_BY_POLICY);
        }
        requireActive(userId);
        passwords.verify(user, password);
        requireCode(user, code);
        mfa.remove(userId);
        sessions.revokeAllOfUser(userId, currentSessionId, clock.instant());
        audit.save(AuditLogEntity.of(userId, "MFA_DISABLED", "User", userId.toString(), ip));
    }

    private void requireActive(UUID userId) {
        if (mfa.activeFactor(userId).isEmpty()) {
            throw new BusinessException(IdentityErrorCode.MFA_NOT_ENROLLED);
        }
    }

    private void requireCode(UserEntity user, String code) {
        passwords.requireNotBlocked(user);
        if (!mfa.checkTotp(user, code)) {
            passwords.recordFailure(user);
            throw new BusinessException(IdentityErrorCode.INVALID_MFA_CODE);
        }
    }

    private UserEntity me(UUID userId) {
        return users.findById(userId).filter(u -> !u.isDeleted())
                .orElseThrow(() -> new BusinessException(IdentityErrorCode.USER_NOT_FOUND));
    }
}
