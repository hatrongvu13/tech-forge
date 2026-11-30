package com.htv.identity.application;

import com.htv.identity.application.usecase.GetUserPermissionsUseCase;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.repository.PermissionQueryRepository;
import com.htv.identity.domain.repository.UserRepository;
import com.htv.shared.auth.PermissionCodes;
import com.htv.shared.common.BusinessException;
import java.time.Clock;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Luật chung cho mọi thao tác quản trị lên người dùng khác (thiết kế MFA mục 2).
 *
 * <p>"Cấp dưới" (D1): người gọi giữ mọi quyền mà người kia đang giữ hoặc sắp giữ (mọi lần gán chưa hết hạn, bất kể
 * trạng thái người kia), và người kia không phải chính người gọi. Không có luật này, ai giữ {@code user:change-status}
 * cũng khóa được super admin, và ai giữ {@code mfa:reset} cũng gỡ MFA của người mạnh hơn mình để chiếm tài khoản.
 */
@Component
public class AdminGuard {

    private final UserRepository users;
    private final PermissionQueryRepository queries;
    private final GetUserPermissionsUseCase permissions;
    private final Clock clock;

    public AdminGuard(UserRepository users, PermissionQueryRepository queries, GetUserPermissionsUseCase permissions,
                      Clock clock) {
        this.users = users;
        this.queries = queries;
        this.permissions = permissions;
        this.clock = clock;
    }

    /** Quyền đang hiệu lực của người gọi. */
    public Set<String> callerPermissions(UUID callerId) {
        return permissions.execute(callerId);
    }

    /** Người gọi phải đang có mọi quyền {@code codes} ({@code IDENTITY-4031}). */
    public void requireCallerCovers(UUID callerId, Collection<String> codes) {
        EscalationGuard.requireCovers(callerPermissions(callerId), codes);
    }

    /**
     * Người dùng chưa xóa ({@code IDENTITY-4041}). Dùng cho thao tác chỉ đọc.
     */
    public UserEntity existing(UUID userId) {
        return users.findById(userId).filter(u -> !u.isDeleted())
                .orElseThrow(() -> new BusinessException(IdentityErrorCode.USER_NOT_FOUND));
    }

    /**
     * Người dùng chưa xóa ({@code IDENTITY-4041}), khác người gọi và là cấp dưới của người gọi ({@code IDENTITY-4032}).
     */
    public UserEntity manageable(UUID callerId, UUID targetId) {
        UserEntity target = existing(targetId);
        if (targetId.equals(callerId)) {
            throw new BusinessException(IdentityErrorCode.NOT_SUBORDINATE, "caller cannot manage themselves here");
        }
        Set<String> held = callerPermissions(callerId);
        for (String code : queries.findHeldPermissionCodes(targetId, clock.instant())) {
            if (!PermissionCodes.anyCovers(held, code)) {
                throw new BusinessException(IdentityErrorCode.NOT_SUBORDINATE, "target holds " + code);
            }
        }
        return target;
    }

    /** Bản ghi chưa bị ai sửa kể từ khi client đọc ({@code IDENTITY-4094}). */
    public static void requireVersion(long sent, long current) {
        if (sent != current) {
            throw new BusinessException(IdentityErrorCode.VERSION_CONFLICT);
        }
    }
}
