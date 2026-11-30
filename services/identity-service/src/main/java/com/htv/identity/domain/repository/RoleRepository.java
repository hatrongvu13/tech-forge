package com.htv.identity.domain.repository;

import com.htv.identity.domain.model.authorization.RoleEntity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RoleRepository {

    RoleEntity save(RoleEntity role);

    void flush();

    Optional<RoleEntity> findById(UUID id);

    boolean existsByCode(String code);

    /**
     * Khóa dòng role tới hết giao dịch và tăng {@code version} ngay, dù dòng role không đổi (ví dụ chỉ đổi tập quyền):
     * hai người cùng sửa tập quyền thì người sau bị từ chối. {@code version} đã cũ: OptimisticLockingFailureException.
     */
    void bumpVersion(RoleEntity role);

    /** Xóa role. Chỉ gọi khi đã xóa quyền và lần gán của nó. */
    void delete(RoleEntity role);

    /**
     * Mọi role kèm mã các quyền đang active và số người đang mang, sắp theo mã role. Số role nhỏ (hàng chục), không
     * phân trang.
     */
    List<RoleSummary> findAllWithPermissions(Instant now);

    /** @param activeUsers số người dùng có lần gán role này còn hiệu lực tại {@code now} */
    record RoleSummary(UUID id, String code, String name, String description, boolean systemRole, boolean mfaRequired,
                       long version, long activeUsers, List<String> permissions) {
    }
}
