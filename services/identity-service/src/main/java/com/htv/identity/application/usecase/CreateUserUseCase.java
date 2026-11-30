package com.htv.identity.application.usecase;

import com.htv.identity.application.PasswordPolicy;
import com.htv.identity.application.ProfileRules;
import com.htv.identity.application.dto.UserView;
import com.htv.identity.application.port.PasswordHasher;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.model.audit.AuditLogEntity;
import com.htv.identity.domain.model.identity.UserCredentialEntity;
import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.repository.AuditLogRepository;
import com.htv.identity.domain.repository.CredentialRepository;
import com.htv.identity.domain.repository.UserRepository;
import com.htv.shared.common.BusinessException;
import com.htv.shared.common.CommonErrorCode;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tạo người dùng với mật khẩu cục bộ. Người dùng mới KHÔNG có role nào, nên chưa có quyền gì cho tới khi được gán.
 * Mật khẩu theo {@link PasswordPolicy}.
 */
@Service
public class CreateUserUseCase {

    static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9._@-]{3,100}$");

    private final UserRepository users;
    private final CredentialRepository credentials;
    private final AuditLogRepository audit;
    private final PasswordHasher hasher;

    public CreateUserUseCase(UserRepository users, CredentialRepository credentials, AuditLogRepository audit,
                             PasswordHasher hasher) {
        this.users = users;
        this.credentials = credentials;
        this.audit = audit;
        this.hasher = hasher;
    }

    public record Command(String username, String password, String email, String phone, String fullName,
                          boolean mfaRequired) {
    }

    @Transactional
    public UserView execute(UUID callerId, String callerIp, Command command) {
        String username = command.username() == null ? "" : command.username().trim();
        if (!USERNAME.matcher(username).matches()) {
            throw new BusinessException(CommonErrorCode.INVALID_REQUEST,
                    "username must be 3-100 characters of letters, digits, . _ @ -");
        }
        PasswordPolicy.check(username, command.password());
        ProfileRules.checkPhone(command.phone());
        if (users.findByUsername(username).isPresent()) {
            throw new BusinessException(IdentityErrorCode.USER_ALREADY_EXISTS);
        }
        UserEntity user;
        try {
            UserEntity draft = UserEntity.register(username, command.email(), command.phone(), command.fullName());
            draft.requireMfa(command.mfaRequired());
            user = users.save(draft);
            credentials.save(UserCredentialEntity.local(user.getId(), hasher.hash(command.password())));
        } catch (DataIntegrityViolationException e) {
            // hai yêu cầu cùng lúc, hoặc email trùng: chỉ mục duy nhất của DB là nguồn sự thật cuối cùng
            throw new BusinessException(IdentityErrorCode.USER_ALREADY_EXISTS, "unique constraint", e);
        }
        audit.save(AuditLogEntity.of(callerId, "USER_CREATED", "User", user.getId().toString(), callerIp));
        return UserView.of(user);
    }
}
