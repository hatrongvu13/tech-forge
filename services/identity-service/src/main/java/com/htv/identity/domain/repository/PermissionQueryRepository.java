package com.htv.identity.domain.repository;

import com.htv.identity.domain.enums.UserStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Truy vấn đọc cho việc tính quyền. */
public interface PermissionQueryRepository {

    /** Trạng thái người dùng; rỗng nếu không tồn tại. */
    Optional<UserStatus> findUserStatus(UUID userId);

    /**
     * Mã các quyền đang hiệu lực của người dùng: gán role còn hiệu lực tại {@code now}, quyền còn {@code active}.
     * Có thể gồm {@code *} và {@code <miền>:*}.
     */
    Set<String> findEffectivePermissionCodes(UUID userId, Instant now);

    /**
     * Mã các quyền đang active của mọi lần gán CHƯA HẾT HẠN, kể cả lần gán bắt đầu trong tương lai, và bất kể trạng
     * thái người dùng. Dùng để so cấp bậc: người bị khóa vẫn giữ nguyên "cấp" của mình (nếu không, ai cũng mở khóa
     * được một super admin đang bị khóa).
     */
    Set<String> findHeldPermissionCodes(UUID userId, Instant now);

    /**
     * Mỗi dòng là một lần gán đang hiệu lực, cho một người dùng {@code ACTIVE}, của một role đang giữ quyền {@code *}
     * active. Dùng để không bao giờ làm mất super admin cuối cùng.
     */
    List<SuperAdminGrant> findSuperAdminGrants(Instant now);

    record SuperAdminGrant(UUID userId, UUID roleId, UUID assignmentId) {
    }

    /** Mã các quyền đang {@code active} mà role giữ (có thể gồm {@code *} và {@code <miền>:*}). */
    Set<String> findActivePermissionCodesOfRole(UUID roleId);

    /** Mọi người dùng từng được gán role này (kể cả đã hết hạn), để xóa cache khi quyền của role đổi. */
    Set<UUID> findUserIdsByRoleId(UUID roleId);

    /** Mọi người dùng từng mang một role đang giữ một trong các quyền này, để xóa cache khi quyền bật/tắt. */
    Set<UUID> findUserIdsByPermissionIds(Collection<UUID> permissionIds);
}
