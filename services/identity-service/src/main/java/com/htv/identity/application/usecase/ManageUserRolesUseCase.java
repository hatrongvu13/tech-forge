package com.htv.identity.application.usecase;

import com.htv.identity.application.AdminGuard;
import com.htv.identity.application.SuperAdminGuard;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.model.audit.AuditLogEntity;
import com.htv.identity.domain.model.authorization.RoleEntity;
import com.htv.identity.domain.model.authorization.UserRoleAssignmentEntity;
import com.htv.identity.domain.repository.AuditLogRepository;
import com.htv.identity.domain.repository.PermissionQueryRepository;
import com.htv.identity.domain.repository.RoleRepository;
import com.htv.identity.domain.repository.UserRoleAssignmentRepository;
import com.htv.shared.common.BusinessException;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gán và thu hồi role của người dùng. Ba luật:
 * <ul>
 *   <li>người kia là cấp dưới của người gọi và không phải chính người gọi ({@link AdminGuard#manageable});
 *   <li>người gọi đang có mọi quyền của role đó, cả khi thu hồi ({@code IDENTITY-4031});
 *   <li>thu hồi không được làm mất super admin cuối cùng ({@link SuperAdminGuard}).
 * </ul>
 * Việc ghi và xóa cache quyền nằm ở {@link ChangeUserRolesUseCase}.
 */
@Service
public class ManageUserRolesUseCase {

    private final RoleRepository roles;
    private final UserRoleAssignmentRepository assignments;
    private final PermissionQueryRepository queries;
    private final AdminGuard guard;
    private final SuperAdminGuard superAdmins;
    private final ChangeUserRolesUseCase changeRoles;
    private final AuditLogRepository audit;

    public ManageUserRolesUseCase(RoleRepository roles, UserRoleAssignmentRepository assignments,
                                  PermissionQueryRepository queries, AdminGuard guard, SuperAdminGuard superAdmins,
                                  ChangeUserRolesUseCase changeRoles, AuditLogRepository audit) {
        this.roles = roles;
        this.assignments = assignments;
        this.queries = queries;
        this.guard = guard;
        this.superAdmins = superAdmins;
        this.changeRoles = changeRoles;
        this.audit = audit;
    }

    /** @return id của lần gán */
    @Transactional
    public UUID assign(UUID callerId, String callerIp, UUID userId, UUID roleId, Instant from, Instant to) {
        guard.manageable(callerId, userId);
        RoleEntity role = roles.findById(roleId).orElseThrow(() -> new BusinessException(IdentityErrorCode.ROLE_NOT_FOUND));
        guard.requireCallerCovers(callerId, queries.findActivePermissionCodesOfRole(roleId));
        UUID assignmentId = changeRoles.assign(userId, roleId, from, to, callerId);
        audit.save(AuditLogEntity.of(callerId, "ROLE_ASSIGNED", "UserRole", assignmentId.toString(), callerIp,
                "user " + userId + " role " + role.getCode()));
        return assignmentId;
    }

    @Transactional
    public void revoke(UUID callerId, String callerIp, UUID userId, UUID assignmentId) {
        UserRoleAssignmentEntity assignment = assignments.findById(assignmentId)
                .filter(a -> a.getUserId().equals(userId)) // lần gán của người khác: coi như không có, không lộ sự tồn tại
                .orElseThrow(() -> new BusinessException(IdentityErrorCode.ASSIGNMENT_NOT_FOUND));
        guard.manageable(callerId, userId);
        guard.requireCallerCovers(callerId, queries.findActivePermissionCodesOfRole(assignment.getRoleId()));
        superAdmins.keepOneWithoutAssignment(assignmentId);
        changeRoles.end(assignmentId, null);
        audit.save(AuditLogEntity.of(callerId, "ROLE_REVOKED", "UserRole", assignmentId.toString(), callerIp,
                "user " + userId));
    }
}
