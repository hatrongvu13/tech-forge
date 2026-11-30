package com.htv.identity.domain.repository;

import com.htv.identity.domain.enums.UserStatus;
import com.htv.identity.domain.model.identity.UserEntity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository {

    UserEntity save(UserEntity user);

    /** Ghi thay đổi xuống DB ngay, để lỗi trùng email hay sửa đồng thời hiện ra trong lệnh gọi (không đợi COMMIT). */
    void flush();

    Optional<UserEntity> findById(UUID id);

    /** Tìm không phân biệt hoa thường (khớp index {@code lower(username)}). */
    Optional<UserEntity> findByUsername(String username);

    boolean existsAny();

    /**
     * Một trang người dùng, mới nhất trước (id UUID v7 tăng theo thời gian).
     *
     * @param after id cuối của trang trước, null = trang đầu
     * @param limit số dòng tối đa
     */
    List<UserEntity> findPage(UserFilter filter, UUID after, int limit);

    /**
     * @param query  tiền tố của tên đăng nhập, email hay họ tên (không phân biệt hoa thường); null = không lọc
     * @param status null = mọi trạng thái trừ {@code DELETED}
     * @param roleId chỉ người đang mang role này (lần gán chưa hết hạn tại {@code now}); null = không lọc
     */
    record UserFilter(String query, UserStatus status, UUID roleId, Instant now) {
    }
}
