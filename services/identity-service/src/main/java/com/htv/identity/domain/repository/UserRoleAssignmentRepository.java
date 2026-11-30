package com.htv.identity.domain.repository;

import com.htv.identity.domain.model.authorization.UserRoleAssignmentEntity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRoleAssignmentRepository {

    UserRoleAssignmentEntity save(UserRoleAssignmentEntity assignment);

    Optional<UserRoleAssignmentEntity> findById(UUID id);

    /** Mọi lần gán của người dùng (kể cả đã hết hạn), mới nhất trước. */
    List<UserRoleAssignmentEntity> findByUserId(UUID userId);

    /** Mã các role đang hiệu lực của người dùng mà bắt buộc MFA, sắp theo mã. */
    List<String> findEffectiveMfaRequiredRoleCodes(UUID userId, Instant now);

    /** Còn lần gán role này chưa hết hạn tại {@code now} (kể cả lần gán bắt đầu trong tương lai). */
    boolean existsUnexpiredByRoleId(UUID roleId, Instant now);

    /** Xóa mọi lần gán đã hết hạn của role (để xóa được role). Trả số dòng đã xóa. */
    int deleteExpiredByRoleId(UUID roleId, Instant now);
}
