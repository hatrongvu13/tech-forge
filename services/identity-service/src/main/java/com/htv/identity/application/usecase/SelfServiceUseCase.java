package com.htv.identity.application.usecase;

import com.htv.identity.application.PasswordPolicy;
import com.htv.identity.application.PasswordVerifier;
import com.htv.identity.application.ProfileRules;
import com.htv.identity.application.dto.SessionView;
import com.htv.identity.application.dto.UserView;
import com.htv.identity.application.port.PasswordHasher;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.model.audit.AuditLogEntity;
import com.htv.identity.domain.model.identity.UserCredentialEntity;
import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.model.identity.UserSessionEntity;
import com.htv.identity.domain.repository.AuditLogRepository;
import com.htv.identity.domain.repository.SessionRepository;
import com.htv.identity.domain.repository.TokenRepository;
import com.htv.identity.domain.repository.UserRepository;
import com.htv.shared.common.BusinessException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Người dùng tự quản tài khoản của mình (chỉ cần JWT): sửa hồ sơ, đổi mật khẩu, xem và đăng xuất từng thiết bị.
 *
 * <p>Đổi mật khẩu cần mật khẩu hiện tại; sai thì tính vào giới hạn đăng nhập sai (không đoán được mật khẩu qua đây
 * nhanh hơn qua màn hình đăng nhập), và mọi phiên KHÁC bị thu hồi.
 */
@Service
public class SelfServiceUseCase {

    private final UserRepository users;
    private final PasswordVerifier passwords;
    private final SessionRepository sessions;
    private final TokenRepository refreshes;
    private final PasswordHasher hasher;
    private final AuditLogRepository audit;
    private final Clock clock;

    public SelfServiceUseCase(UserRepository users, PasswordVerifier passwords, SessionRepository sessions,
                              TokenRepository refreshes, PasswordHasher hasher, AuditLogRepository audit, Clock clock) {
        this.users = users;
        this.passwords = passwords;
        this.sessions = sessions;
        this.refreshes = refreshes;
        this.hasher = hasher;
        this.audit = audit;
        this.clock = clock;
    }

    public record Profile(String email, String phone, String fullName) {
    }

    @Transactional
    public UserView updateProfile(UUID userId, String ip, Profile profile) {
        UserEntity user = me(userId);
        ProfileRules.checkPhone(profile.phone());
        user.updateProfile(profile.email(), profile.phone(), profile.fullName());
        try {
            users.flush();
        } catch (DataIntegrityViolationException e) {
            throw new BusinessException(IdentityErrorCode.USER_ALREADY_EXISTS, "unique constraint", e);
        }
        audit.save(AuditLogEntity.of(userId, "PROFILE_UPDATED", "User", userId.toString(), ip));
        return UserView.of(user);
    }

    @Transactional
    public void changePassword(UUID userId, UUID currentSessionId, String ip, String currentPassword,
                               String newPassword) {
        UserEntity user = me(userId);
        UserCredentialEntity credential = passwords.verify(user, currentPassword);
        PasswordPolicy.check(user.getUsername(), newPassword);
        credential.changePassword(hasher.hash(newPassword), null);
        sessions.revokeAllOfUser(userId, currentSessionId, clock.instant());
        audit.save(AuditLogEntity.of(userId, "PASSWORD_CHANGED", "User", userId.toString(), ip));
    }

    @Transactional(readOnly = true)
    public List<SessionView> sessions(UUID userId, UUID currentSessionId) {
        return sessions.findActiveByUserId(userId, clock.instant()).stream()
                .map(s -> SessionView.of(s, currentSessionId)).toList();
    }

    /** Đăng xuất một thiết bị của mình. Phiên của người khác: coi như không có ({@code IDENTITY-4047}). */
    @Transactional
    public void revokeSession(UUID userId, String ip, UUID sessionId) {
        Instant now = clock.instant();
        UserSessionEntity session = sessions.findById(sessionId)
                .filter(s -> s.getUserId().equals(userId) && s.isActive(now))
                .orElseThrow(() -> new BusinessException(IdentityErrorCode.SESSION_NOT_FOUND));
        refreshes.revokeAllOfSession(sessionId, now);
        sessions.findById(sessionId).ifPresent(s -> s.revoke(now));
        audit.save(AuditLogEntity.of(userId, "SESSION_REVOKED", "Session", session.getId().toString(), ip));
    }

    private UserEntity me(UUID userId) {
        return users.findById(userId).filter(u -> !u.isDeleted())
                .orElseThrow(() -> new BusinessException(IdentityErrorCode.USER_NOT_FOUND));
    }
}
