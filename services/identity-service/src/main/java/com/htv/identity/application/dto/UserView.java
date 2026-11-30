package com.htv.identity.application.dto;

import com.htv.identity.domain.model.identity.UserEntity;
import java.time.Instant;
import java.util.UUID;

/**
 * Người dùng trả ra ngoài. Không bao giờ chứa mật khẩu hay băm mật khẩu.
 *
 * @param version gửi lại khi sửa, để phát hiện hai người sửa cùng lúc
 */
public record UserView(UUID id, String username, String email, String phone, String fullName, String status,
                       boolean mfaRequired, long version, Instant createdAt) {

    public static UserView of(UserEntity u) {
        return new UserView(u.getId(), u.getUsername(), u.getEmail(), u.getPhone(), u.getFullName(),
                u.getStatus().name(), u.isMfaRequired(), u.getVersion(), u.getCreatedAt());
    }
}
