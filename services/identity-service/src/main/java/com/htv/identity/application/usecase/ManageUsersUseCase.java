package com.htv.identity.application.usecase;

import com.htv.identity.application.AdminGuard;
import com.htv.identity.application.MfaEngine;
import com.htv.identity.application.PasswordPolicy;
import com.htv.identity.application.ProfileRules;
import com.htv.identity.application.SuperAdminGuard;
import com.htv.identity.application.dto.UserView;
import com.htv.identity.application.port.PasswordHasher;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.enums.UserStatus;
import com.htv.identity.domain.event.UserStatusChanged;
import com.htv.identity.domain.model.audit.AuditLogEntity;
import com.htv.identity.domain.model.authorization.UserRoleAssignmentEntity;
import com.htv.identity.domain.model.identity.UserCredentialEntity;
import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.repository.AuditLogRepository;
import com.htv.identity.domain.repository.CredentialRepository;
import com.htv.identity.domain.repository.SessionRepository;
import com.htv.identity.domain.repository.UserRepository;
import com.htv.identity.domain.repository.UserRoleAssignmentRepository;
import com.htv.shared.common.BusinessException;
import java.time.Clock;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sửa, đổi trạng thái, đặt mật khẩu và xóa người dùng khác. Mọi thao tác: người kia là cấp dưới ({@link AdminGuard}),
 * ghi nhật ký. Thao tác làm người kia mất quyền không được làm mất super admin cuối cùng ({@link SuperAdminGuard}).
 * Khóa, tắt, xóa và đặt mật khẩu thu hồi mọi phiên của người kia (access token cũ còn sống tối đa 5 phút).
 */
@Service
public class ManageUsersUseCase {

    /** Trạng thái đổi được bằng API này. {@code DELETED} đi qua {@link #delete}. */
    static final Set<UserStatus> SETTABLE = Set.of(UserStatus.ACTIVE, UserStatus.INACTIVE, UserStatus.LOCKED);

    private final UserRepository users;
    private final CredentialRepository credentials;
    private final UserRoleAssignmentRepository assignments;
    private final SessionRepository sessions;
    private final PasswordHasher hasher;
    private final AdminGuard guard;
    private final SuperAdminGuard superAdmins;
    private final AuditLogRepository audit;
    private final ApplicationEventPublisher events;
    private final MfaEngine mfa;
    private final Clock clock;

    public ManageUsersUseCase(UserRepository users, CredentialRepository credentials,
                              UserRoleAssignmentRepository assignments, SessionRepository sessions,
                              PasswordHasher hasher, AdminGuard guard, SuperAdminGuard superAdmins,
                              AuditLogRepository audit, ApplicationEventPublisher events, MfaEngine mfa,
                              Clock clock) {
        this.users = users;
        this.credentials = credentials;
        this.assignments = assignments;
        this.sessions = sessions;
        this.hasher = hasher;
        this.guard = guard;
        this.superAdmins = superAdmins;
        this.audit = audit;
        this.events = events;
        this.mfa = mfa;
        this.clock = clock;
    }

    public record Profile(String email, String phone, String fullName, long version) {
    }

    /** Thay cả hồ sơ: trường để trống thì xóa giá trị cũ. */
    @Transactional
    public UserView updateProfile(UUID callerId, String callerIp, UUID userId, Profile profile) {
        UserEntity user = guard.manageable(callerId, userId);
        AdminGuard.requireVersion(profile.version(), user.getVersion());
        ProfileRules.checkPhone(profile.phone());
        user.updateProfile(profile.email(), profile.phone(), profile.fullName());
        flush();
        audit.save(AuditLogEntity.of(callerId, "USER_UPDATED", "User", userId.toString(), callerIp));
        return UserView.of(user);
    }

    @Transactional
    public UserView changeStatus(UUID callerId, String callerIp, UUID userId, String status, long version) {
        UserStatus next = parseSettable(status);
        UserEntity user = guard.manageable(callerId, userId);
        AdminGuard.requireVersion(version, user.getVersion());
        UserStatus before = user.getStatus();
        if (before == next) {
            return UserView.of(user);
        }
        if (next != UserStatus.ACTIVE) {
            superAdmins.keepOneWithoutUser(userId);
        }
        user.changeStatus(next);
        flush();
        if (next != UserStatus.ACTIVE) {
            sessions.revokeAllOfUser(userId, null, clock.instant());
        }
        events.publishEvent(new UserStatusChanged(userId));
        audit.save(AuditLogEntity.of(callerId, "USER_STATUS_CHANGED", "User", userId.toString(), callerIp,
                "status " + before + "->" + next));
        return UserView.of(user);
    }

    /** Admin đặt mật khẩu mới. Không trả hay ghi mật khẩu ở đâu cả. */
    @Transactional
    public void setPassword(UUID callerId, String callerIp, UUID userId, String password) {
        UserEntity user = guard.manageable(callerId, userId);
        PasswordPolicy.check(user.getUsername(), password);
        UserCredentialEntity credential = credentials.findLocalByUserId(userId)
                .orElseThrow(() -> new BusinessException(IdentityErrorCode.USER_NOT_FOUND, "no local credential"));
        credential.changePassword(hasher.hash(password), null);
        sessions.revokeAllOfUser(userId, null, clock.instant());
        audit.save(AuditLogEntity.of(callerId, "USER_PASSWORD_SET", "User", userId.toString(), callerIp));
    }

    /**
     * Xóa mềm (D6): trạng thái {@code DELETED}, kết thúc mọi lần gán đang hiệu lực, xóa MFA, thu hồi mọi phiên. Dòng được giữ
     * cho nhật ký; tên đăng nhập không dùng lại được. Lần gán bắt đầu trong tương lai giữ nguyên: người đã xóa không
     * có quyền nào, và không ai khôi phục được người đã xóa.
     */
    @Transactional
    public void delete(UUID callerId, String callerIp, UUID userId) {
        UserEntity user = guard.manageable(callerId, userId);
        superAdmins.keepOneWithoutUser(userId);
        Instant now = clock.instant();
        user.changeStatus(UserStatus.DELETED);
        for (UserRoleAssignmentEntity a : assignments.findByUserId(userId)) {
            if (a.isEffective(now) && a.getEffectiveFrom().isBefore(now)) {
                a.endAt(now);
            }
        }
        flush();
        mfa.remove(userId);
        sessions.revokeAllOfUser(userId, null, now);
        events.publishEvent(new UserStatusChanged(userId));
        audit.save(AuditLogEntity.of(callerId, "USER_DELETED", "User", userId.toString(), callerIp));
    }

    private void flush() {
        try {
            users.flush();
        } catch (OptimisticLockingFailureException e) {
            throw new BusinessException(IdentityErrorCode.VERSION_CONFLICT, "concurrent update", e);
        } catch (DataIntegrityViolationException e) {
            throw new BusinessException(IdentityErrorCode.USER_ALREADY_EXISTS, "unique constraint", e);
        }
    }

    private static UserStatus parseSettable(String status) {
        try {
            UserStatus s = UserStatus.valueOf(status == null ? "" : status.trim());
            if (SETTABLE.contains(s)) {
                return s;
            }
        } catch (IllegalArgumentException e) {
            // rơi xuống lỗi chung bên dưới
        }
        throw new BusinessException(IdentityErrorCode.INVALID_STATUS_TRANSITION, "status must be one of " + SETTABLE);
    }
}
