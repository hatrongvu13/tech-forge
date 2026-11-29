package com.htv.identity.application.usecase;

import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.repository.UserRepository;
import com.htv.shared.common.BusinessException;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Thông tin người đang đăng nhập và quyền hiệu lực. Quyền ở đây chỉ để client ẩn/hiện chức năng;
 * server vẫn kiểm quyền thật ở mỗi lời gọi.
 */
@Service
public class GetCurrentUserUseCase {

    private final UserRepository users;
    private final GetUserPermissionsUseCase permissions;

    public GetCurrentUserUseCase(UserRepository users, GetUserPermissionsUseCase permissions) {
        this.users = users;
        this.permissions = permissions;
    }

    public record CurrentUser(UUID id, String username, String email, String fullName, Set<String> permissions) {
    }

    @Transactional(readOnly = true)
    public CurrentUser execute(UUID userId) {
        UserEntity user = users.findById(userId)
                .orElseThrow(() -> new BusinessException(IdentityErrorCode.USER_NOT_FOUND));
        return new CurrentUser(user.getId(), user.getUsername(), user.getEmail(), user.getFullName(),
                permissions.execute(userId));
    }
}
