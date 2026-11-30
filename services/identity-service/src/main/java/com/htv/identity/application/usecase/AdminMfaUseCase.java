package com.htv.identity.application.usecase;

import com.htv.identity.application.AdminGuard;
import com.htv.identity.application.MfaEngine;
import com.htv.identity.application.dto.MfaViews;
import com.htv.identity.application.dto.UserView;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.model.audit.AuditLogEntity;
import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.repository.AuditLogRepository;
import com.htv.identity.domain.repository.SessionRepository;
import com.htv.identity.domain.repository.UserRepository;
import com.htv.shared.common.BusinessException;
import java.time.Clock;
import java.util.UUID;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admin quản lý MFA của người dùng CẤP DƯỚI ({@link AdminGuard#manageable}): xem, bắt buộc, khôi phục (reset). Kể cả
 * xem cũng theo luật cấp dưới: không dò được MFA của người mạnh hơn mình. Admin không bao giờ thấy secret hay mã khôi
 * phục.
 */
@Service
public class AdminMfaUseCase {

    private final MfaEngine mfa;
    private final AdminGuard guard;
    private final UserRepository users;
    private final SessionRepository sessions;
    private final AuditLogRepository audit;
    private final Clock clock;

    public AdminMfaUseCase(MfaEngine mfa, AdminGuard guard, UserRepository users, SessionRepository sessions,
                           AuditLogRepository audit, Clock clock) {
        this.mfa = mfa;
        this.guard = guard;
        this.users = users;
        this.sessions = sessions;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public MfaViews.Status status(UUID callerId, UUID userId) {
        mfa.requireEnabled();
        return mfa.status(guard.manageable(callerId, userId));
    }

    /** Bật thì lần đăng nhập sau người kia bị bắt đăng ký (nếu chưa có). */
    @Transactional
    public UserView setRequired(UUID callerId, String callerIp, UUID userId, boolean required, long version) {
        mfa.requireEnabled();
        UserEntity user = guard.manageable(callerId, userId);
        AdminGuard.requireVersion(version, user.getVersion());
        if (user.isMfaRequired() != required) {
            user.requireMfa(required);
            try {
                users.flush();
            } catch (OptimisticLockingFailureException e) {
                throw new BusinessException(IdentityErrorCode.VERSION_CONFLICT, "concurrent update", e);
            }
            audit.save(AuditLogEntity.of(callerId, "MFA_REQUIREMENT_CHANGED", "User", userId.toString(), callerIp,
                    "mfaRequired " + required));
        }
        return UserView.of(user);
    }

    /**
     * Khôi phục MFA (người kia mất điện thoại): xóa factor và mọi mã khôi phục, đăng xuất mọi phiên. Lần đăng nhập sau:
     * bị bắt buộc thì phải đăng ký lại, không thì chỉ cần mật khẩu. Không đổi mật khẩu.
     */
    @Transactional
    public void reset(UUID callerId, String callerIp, UUID userId) {
        mfa.requireEnabled();
        guard.manageable(callerId, userId);
        mfa.remove(userId);
        sessions.revokeAllOfUser(userId, null, clock.instant());
        audit.save(AuditLogEntity.of(callerId, "MFA_RESET", "User", userId.toString(), callerIp));
    }
}
