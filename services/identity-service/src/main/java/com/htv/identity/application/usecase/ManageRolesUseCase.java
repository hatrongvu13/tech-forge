package com.htv.identity.application.usecase;

import com.htv.identity.application.AdminGuard;
import com.htv.identity.application.SuperAdminGuard;
import com.htv.identity.application.dto.RoleView;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.event.RolePermissionsChanged;
import com.htv.identity.domain.model.audit.AuditLogEntity;
import com.htv.identity.domain.model.authorization.PermissionEntity;
import com.htv.identity.domain.model.authorization.RoleEntity;
import com.htv.identity.domain.model.authorization.RolePermissionEntity;
import com.htv.identity.domain.repository.AuditLogRepository;
import com.htv.identity.domain.repository.PermissionCatalogRepository;
import com.htv.identity.domain.repository.PermissionQueryRepository;
import com.htv.identity.domain.repository.RolePermissionRepository;
import com.htv.identity.domain.repository.RoleRepository;
import com.htv.identity.domain.repository.UserRoleAssignmentRepository;
import com.htv.shared.common.BusinessException;
import com.htv.shared.common.CommonErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Xem, sửa, thay tập quyền và xóa role. Người gọi phải đang có mọi quyền của role (không đụng được role mạnh hơn
 * mình), và khi thay tập quyền thì có cả quyền mới ({@code IDENTITY-4031}). Role hệ thống không đổi tập quyền và
 * không xóa được ({@code IDENTITY-4096}). Mã role không bao giờ đổi.
 */
@Service
public class ManageRolesUseCase {

    private final RoleRepository roles;
    private final RolePermissionRepository rolePermissions;
    private final PermissionCatalogRepository catalog;
    private final PermissionQueryRepository queries;
    private final UserRoleAssignmentRepository assignments;
    private final AdminGuard guard;
    private final SuperAdminGuard superAdmins;
    private final AuditLogRepository audit;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public ManageRolesUseCase(RoleRepository roles, RolePermissionRepository rolePermissions,
                              PermissionCatalogRepository catalog, PermissionQueryRepository queries,
                              UserRoleAssignmentRepository assignments, AdminGuard guard, SuperAdminGuard superAdmins,
                              AuditLogRepository audit, ApplicationEventPublisher events, Clock clock) {
        this.roles = roles;
        this.rolePermissions = rolePermissions;
        this.catalog = catalog;
        this.queries = queries;
        this.assignments = assignments;
        this.guard = guard;
        this.superAdmins = superAdmins;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
    }

    public record Update(String name, String description, boolean mfaRequired, long version) {
    }

    @Transactional(readOnly = true)
    public RoleView get(UUID roleId) {
        return roles.findAllWithPermissions(clock.instant()).stream().filter(r -> r.id().equals(roleId)).findFirst()
                .map(RoleView::of).orElseThrow(() -> new BusinessException(IdentityErrorCode.ROLE_NOT_FOUND));
    }

    @Transactional
    public RoleView update(UUID callerId, String callerIp, UUID roleId, Update update) {
        RoleEntity role = find(roleId);
        AdminGuard.requireVersion(update.version(), role.getVersion());
        guard.requireCallerCovers(callerId, queries.findActivePermissionCodesOfRole(roleId));
        if (update.name() == null || update.name().isBlank()) {
            throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "role name is required");
        }
        role.rename(update.name(), update.description());
        role.requireMfa(update.mfaRequired());
        flush();
        audit.save(AuditLogEntity.of(callerId, "ROLE_UPDATED", "Role", roleId.toString(), callerIp,
                "mfaRequired " + update.mfaRequired()));
        return get(roleId);
    }

    /** Thay cả tập quyền của role. Trùng được gộp; tập rỗng là hợp lệ. */
    @Transactional
    public RoleView replacePermissions(UUID callerId, String callerIp, UUID roleId, List<String> codes, long version) {
        RoleEntity role = find(roleId);
        if (role.isSystemRole()) {
            throw new BusinessException(IdentityErrorCode.SYSTEM_ROLE_IMMUTABLE);
        }
        AdminGuard.requireVersion(version, role.getVersion());
        try {
            roles.bumpVersion(role); // khóa dòng role tới hết giao dịch: hai lần thay cùng lúc thì chạy lần lượt
        } catch (OptimisticLockingFailureException e) {
            throw new BusinessException(IdentityErrorCode.VERSION_CONFLICT, "concurrent update", e);
        }
        Set<String> wanted = new LinkedHashSet<>(codes == null ? List.of() : codes);
        List<PermissionEntity> permissions = new ArrayList<>();
        for (String code : wanted) {
            permissions.add(catalog.findByCode(code).filter(PermissionEntity::isActive)
                    .orElseThrow(() -> new BusinessException(IdentityErrorCode.UNKNOWN_PERMISSION, code)));
        }
        Set<String> current = queries.findActivePermissionCodesOfRole(roleId);
        Set<String> touched = new HashSet<>(current);
        touched.addAll(wanted);
        guard.requireCallerCovers(callerId, touched);
        if (current.contains("*") && !wanted.contains("*")) {
            superAdmins.keepOneWithoutRole(roleId);
        }
        rolePermissions.deleteAllOfRole(roleId);
        for (PermissionEntity p : permissions) {
            rolePermissions.save(RolePermissionEntity.grant(roleId, p.getId()));
        }
        events.publishEvent(new RolePermissionsChanged(roleId));
        audit.save(AuditLogEntity.of(callerId, "ROLE_PERMISSIONS_REPLACED", "Role", roleId.toString(), callerIp,
                "permissions " + String.join(",", wanted)));
        return get(roleId);
    }

    /**
     * Xóa role không còn ai mang ({@code IDENTITY-4093} nếu còn lần gán chưa hết hạn). Lần gán đã hết hạn bị xóa cùng
     * (nhật ký vẫn giữ việc gán và thu hồi).
     */
    @Transactional
    public void delete(UUID callerId, String callerIp, UUID roleId) {
        RoleEntity role = find(roleId);
        if (role.isSystemRole()) {
            throw new BusinessException(IdentityErrorCode.SYSTEM_ROLE_IMMUTABLE);
        }
        guard.requireCallerCovers(callerId, queries.findActivePermissionCodesOfRole(roleId));
        Instant now = clock.instant();
        if (assignments.existsUnexpiredByRoleId(roleId, now)) {
            throw new BusinessException(IdentityErrorCode.ROLE_IN_USE);
        }
        assignments.deleteExpiredByRoleId(roleId, now);
        rolePermissions.deleteAllOfRole(roleId);
        roles.delete(role);
        audit.save(AuditLogEntity.of(callerId, "ROLE_DELETED", "Role", roleId.toString(), callerIp,
                "code " + role.getCode()));
    }

    private RoleEntity find(UUID roleId) {
        return roles.findById(roleId).orElseThrow(() -> new BusinessException(IdentityErrorCode.ROLE_NOT_FOUND));
    }

    private void flush() {
        try {
            roles.flush();
        } catch (OptimisticLockingFailureException e) {
            throw new BusinessException(IdentityErrorCode.VERSION_CONFLICT, "concurrent update", e);
        }
    }
}
