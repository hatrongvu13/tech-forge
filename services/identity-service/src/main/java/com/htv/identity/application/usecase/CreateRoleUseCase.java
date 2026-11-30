package com.htv.identity.application.usecase;

import com.htv.identity.application.EscalationGuard;
import com.htv.identity.application.dto.RoleView;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.model.audit.AuditLogEntity;
import com.htv.identity.domain.model.authorization.PermissionEntity;
import com.htv.identity.domain.model.authorization.RoleEntity;
import com.htv.identity.domain.model.authorization.RolePermissionEntity;
import com.htv.identity.domain.repository.AuditLogRepository;
import com.htv.identity.domain.repository.PermissionCatalogRepository;
import com.htv.identity.domain.repository.RolePermissionRepository;
import com.htv.identity.domain.repository.RoleRepository;
import com.htv.shared.common.BusinessException;
import com.htv.shared.common.CommonErrorCode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tạo role và cấp cho nó một tập quyền (theo mã). Chỉ cấp được quyền đã có trong danh mục và đang active, và chỉ cấp
 * quyền mà người gọi đang có ({@link EscalationGuard}). Role không có quyền nào cũng hợp lệ (dùng để thử ca bị từ chối).
 * Role mới chưa gán cho ai nên không cần xóa cache quyền.
 */
@Service
public class CreateRoleUseCase {

    static final Pattern CODE = Pattern.compile("^[A-Z][A-Z0-9_]{1,63}$");

    private final RoleRepository roles;
    private final RolePermissionRepository rolePermissions;
    private final PermissionCatalogRepository catalog;
    private final GetUserPermissionsUseCase callerPermissions;
    private final AuditLogRepository audit;

    public CreateRoleUseCase(RoleRepository roles, RolePermissionRepository rolePermissions,
                             PermissionCatalogRepository catalog, GetUserPermissionsUseCase callerPermissions,
                             AuditLogRepository audit) {
        this.roles = roles;
        this.rolePermissions = rolePermissions;
        this.catalog = catalog;
        this.callerPermissions = callerPermissions;
        this.audit = audit;
    }

    public record Command(String code, String name, String description, boolean mfaRequired, List<String> permissions) {
    }

    @Transactional
    public RoleView execute(UUID callerId, String callerIp, Command command) {
        String code = command.code() == null ? "" : command.code().trim();
        if (!CODE.matcher(code).matches()) {
            throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "role code must match " + CODE.pattern());
        }
        if (command.name() == null || command.name().isBlank()) {
            throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "role name is required");
        }
        Set<String> codes = new LinkedHashSet<>(command.permissions() == null ? List.of() : command.permissions());
        List<PermissionEntity> permissions = new ArrayList<>();
        for (String permissionCode : codes) {
            permissions.add(catalog.findByCode(permissionCode).filter(PermissionEntity::isActive).orElseThrow(
                    () -> new BusinessException(IdentityErrorCode.UNKNOWN_PERMISSION, permissionCode)));
        }
        EscalationGuard.requireCovers(callerPermissions.execute(callerId), codes);
        if (roles.existsByCode(code)) {
            throw new BusinessException(IdentityErrorCode.ROLE_ALREADY_EXISTS);
        }
        RoleEntity role;
        try {
            RoleEntity draft = RoleEntity.create(code, command.name(), command.description());
            draft.requireMfa(command.mfaRequired());
            role = roles.save(draft);
            for (PermissionEntity permission : permissions) {
                rolePermissions.save(RolePermissionEntity.grant(role.getId(), permission.getId()));
            }
        } catch (DataIntegrityViolationException e) {
            throw new BusinessException(IdentityErrorCode.ROLE_ALREADY_EXISTS, "unique constraint", e);
        }
        audit.save(AuditLogEntity.of(callerId, "ROLE_CREATED", "Role", role.getId().toString(), callerIp));
        return new RoleView(role.getId(), role.getCode(), role.getName(), role.getDescription(), role.isSystemRole(),
                role.isMfaRequired(), role.getVersion(), 0, codes.stream().sorted().toList());
    }
}
