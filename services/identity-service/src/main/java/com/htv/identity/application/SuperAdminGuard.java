package com.htv.identity.application;

import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.repository.PermissionQueryRepository;
import com.htv.identity.domain.repository.PermissionQueryRepository.SuperAdminGrant;
import com.htv.shared.common.BusinessException;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.stereotype.Component;

/**
 * Không bao giờ để hệ thống mất super admin cuối cùng (người dùng ACTIVE đang giữ {@code *}): mất người đó thì không
 * ai quản trị được nữa và chỉ còn cách sửa thẳng DB. Lỗi {@code IDENTITY-4095}.
 *
 * <p>Chỉ chặn khi thao tác thật sự đụng tới một super admin. Hai yêu cầu cùng lúc (ví dụ hai admin cùng khóa nhau)
 * vẫn có thể lọt; đây là lưới an toàn cho thao tác nhầm, không phải khóa giao dịch.
 */
@Component
public class SuperAdminGuard {

    private final PermissionQueryRepository queries;
    private final Clock clock;

    public SuperAdminGuard(PermissionQueryRepository queries, Clock clock) {
        this.queries = queries;
        this.clock = clock;
    }

    /** Người dùng sắp mất quyền (khóa, tắt, xóa). */
    public void keepOneWithoutUser(UUID userId) {
        keepOneWithout(g -> g.userId().equals(userId));
    }

    /** Một lần gán sắp bị thu hồi. */
    public void keepOneWithoutAssignment(UUID assignmentId) {
        keepOneWithout(g -> g.assignmentId().equals(assignmentId));
    }

    /** Role sắp mất quyền {@code *} (hoặc bị xóa). */
    public void keepOneWithoutRole(UUID roleId) {
        keepOneWithout(g -> g.roleId().equals(roleId));
    }

    private void keepOneWithout(Predicate<SuperAdminGrant> removed) {
        List<SuperAdminGrant> grants = queries.findSuperAdminGrants(clock.instant());
        if (grants.stream().noneMatch(removed)) {
            return;
        }
        boolean someoneLeft = grants.stream().anyMatch(removed.negate());
        if (!someoneLeft) {
            throw new BusinessException(IdentityErrorCode.LAST_SUPER_ADMIN);
        }
    }
}
