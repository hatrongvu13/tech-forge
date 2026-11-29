package com.htv.identity.application.usecase;

import com.htv.identity.application.port.PasswordHasher;
import com.htv.identity.domain.model.identity.UserCredentialEntity;
import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.repository.CredentialRepository;
import com.htv.identity.domain.repository.IamReferenceRepository;
import com.htv.identity.domain.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tạo người dùng quản trị đầu tiên khi hệ thống chưa có người dùng nào. Mật khẩu do người vận hành đưa vào
 * (biến môi trường), không có mật khẩu mặc định. Chạy lại khi đã có người dùng thì không làm gì.
 */
@Service
public class BootstrapAdminUseCase {

    private static final Logger LOG = LoggerFactory.getLogger(BootstrapAdminUseCase.class);
    static final String ADMIN_ROLE = "SUPER_ADMIN";
    static final int MIN_PASSWORD_CHARS = 12;

    private final UserRepository users;
    private final CredentialRepository credentials;
    private final IamReferenceRepository references;
    private final ChangeUserRolesUseCase roles;
    private final PasswordHasher hasher;

    public BootstrapAdminUseCase(UserRepository users, CredentialRepository credentials,
                                 IamReferenceRepository references, ChangeUserRolesUseCase roles,
                                 PasswordHasher hasher) {
        this.users = users;
        this.credentials = credentials;
        this.references = references;
        this.roles = roles;
        this.hasher = hasher;
    }

    /** @return true nếu đã tạo người dùng. */
    @Transactional
    public boolean execute(String username, String password) {
        if (users.existsAny()) {
            return false;
        }
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("bootstrap admin username must not be blank");
        }
        if (password == null || password.length() < MIN_PASSWORD_CHARS
                || password.getBytes(StandardCharsets.UTF_8).length > PasswordHasher.MAX_PASSWORD_BYTES) {
            throw new IllegalArgumentException("bootstrap admin password must be " + MIN_PASSWORD_CHARS + " to "
                    + PasswordHasher.MAX_PASSWORD_BYTES + " bytes");
        }
        UUID roleId = references.findRoleIdByCode(ADMIN_ROLE).orElseThrow(
                () -> new IllegalStateException("Role " + ADMIN_ROLE + " is missing; Flyway V2 did not run"));
        UserEntity user = users.save(UserEntity.register(username, null, null, "Administrator"));
        credentials.save(UserCredentialEntity.local(user.getId(), hasher.hash(password)));
        roles.assign(user.getId(), roleId, null, null, null);
        LOG.info("Created the first administrator '{}'", user.getUsername());
        return true;
    }
}
