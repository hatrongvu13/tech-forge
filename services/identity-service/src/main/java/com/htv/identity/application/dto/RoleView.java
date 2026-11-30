package com.htv.identity.application.dto;

import com.htv.identity.domain.repository.RoleRepository.RoleSummary;
import java.util.List;
import java.util.UUID;

/**
 * Role kèm mã các quyền đang active mà nó giữ.
 *
 * @param activeUsers số người đang mang role (lần gán còn hiệu lực)
 */
public record RoleView(UUID id, String code, String name, String description, boolean systemRole, boolean mfaRequired,
                       long version, long activeUsers, List<String> permissions) {

    public static RoleView of(RoleSummary r) {
        return new RoleView(r.id(), r.code(), r.name(), r.description(), r.systemRole(), r.mfaRequired(), r.version(),
                r.activeUsers(), r.permissions());
    }
}
