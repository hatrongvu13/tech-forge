package com.htv.identity.application.usecase;

import com.htv.identity.application.MfaEngine;
import com.htv.identity.application.PasswordVerifier;
import com.htv.identity.application.SessionIssuer;
import com.htv.identity.application.dto.MfaViews;
import com.htv.identity.application.dto.TokenPair;
import com.htv.identity.application.port.MfaChallengeStore;
import com.htv.identity.application.port.MfaChallengeStore.Challenge;
import com.htv.identity.application.port.MfaChallengeStore.Purpose;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.enums.UserStatus;
import com.htv.identity.domain.model.audit.AuditLogEntity;
import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.repository.AuditLogRepository;
import com.htv.identity.domain.repository.UserRepository;
import com.htv.shared.common.BusinessException;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bước MFA sau khi mật khẩu đúng (API công khai, xác định bằng mã bước thay cho JWT).
 *
 * <ul>
 *   <li>Mã bước dùng một lần, hết hạn sau vài phút, gắn với người dùng và kênh (web hay native) của lần đăng nhập.
 *   <li>Mỗi lần sai: một lần đăng nhập sai (giới hạn chung với mật khẩu) và một lần sai của bước; đủ số lần thì bước
 *       bị hủy và phải đăng nhập lại.
 *   <li>Lỗi trả chung một mã cho mã sai và mã đã dùng ({@code IDENTITY-4013}), và cho mọi vấn đề của bước
 *       ({@code IDENTITY-4014}).
 * </ul>
 * {@code noRollbackFor}: lần sai (nhật ký, bước TOTP đã dùng) phải được lưu dù lệnh trả lỗi.
 */
@Service
public class MfaLoginUseCase {

    private final MfaEngine mfa;
    private final MfaChallengeStore challenges;
    private final UserRepository users;
    private final PasswordVerifier passwords;
    private final SessionIssuer sessions;
    private final AuditLogRepository audit;

    public MfaLoginUseCase(MfaEngine mfa, MfaChallengeStore challenges, UserRepository users,
                           PasswordVerifier passwords, SessionIssuer sessions, AuditLogRepository audit) {
        this.mfa = mfa;
        this.challenges = challenges;
        this.users = users;
        this.passwords = passwords;
        this.sessions = sessions;
        this.audit = audit;
    }

    /** Nhập mã TOTP hoặc một mã khôi phục (đúng một trong hai). */
    @Transactional(noRollbackFor = BusinessException.class)
    public TokenPair verify(String challengeId, String code, String recoveryCode, String channel) {
        mfa.requireEnabled();
        boolean hasCode = code != null && !code.isBlank();
        boolean hasRecovery = recoveryCode != null && !recoveryCode.isBlank();
        if (hasCode == hasRecovery) {
            throw new BusinessException(IdentityErrorCode.INVALID_MFA_REQUEST);
        }
        Challenge challenge = challenge(challengeId, Purpose.VERIFY, channel);
        UserEntity user = user(challengeId, challenge);
        passwords.requireNotBlocked(user);
        boolean ok = hasCode ? mfa.checkTotp(user, code) : mfa.useRecoveryCode(user, recoveryCode);
        if (!ok) {
            fail(challengeId, challenge, user);
        }
        TokenPair tokens = finish(challengeId, challenge, user);
        if (hasRecovery) {
            audit.save(AuditLogEntity.of(user.getId(), "MFA_RECOVERY_USED", "User", user.getId().toString(),
                    challenge.ipAddress()));
        }
        return tokens;
    }

    /** Bị bắt buộc mà chưa đăng ký: bắt đầu đăng ký ngay trong lúc đăng nhập. */
    @Transactional
    public MfaViews.Enrollment beginEnrollment(String challengeId, String channel) {
        mfa.requireEnabled();
        Challenge challenge = challenge(challengeId, Purpose.ENROLL, channel);
        return mfa.begin(user(challengeId, challenge));
    }

    /** Xác nhận mã đầu tiên: MFA được bật, phát token và trả mã khôi phục (một lần). */
    @Transactional(noRollbackFor = BusinessException.class)
    public MfaViews.EnrolledLogin confirmEnrollment(String challengeId, String code, String channel) {
        mfa.requireEnabled();
        Challenge challenge = challenge(challengeId, Purpose.ENROLL, channel);
        UserEntity user = user(challengeId, challenge);
        passwords.requireNotBlocked(user);
        List<String> recoveryCodes;
        try {
            recoveryCodes = mfa.confirm(user, code);
        } catch (BusinessException e) {
            if (e.getErrorCode() == IdentityErrorCode.INVALID_MFA_CODE) {
                fail(challengeId, challenge, user);
            }
            throw e;
        }
        TokenPair tokens = finish(challengeId, challenge, user);
        audit.save(AuditLogEntity.of(user.getId(), "MFA_ENROLLED", "User", user.getId().toString(),
                challenge.ipAddress()));
        return new MfaViews.EnrolledLogin(tokens, recoveryCodes);
    }

    private Challenge challenge(String challengeId, Purpose purpose, String channel) {
        return challenges.find(challengeId)
                .filter(c -> c.purpose() == purpose && c.channel() != null && c.channel().equals(channel))
                .orElseThrow(() -> new BusinessException(IdentityErrorCode.INVALID_MFA_CHALLENGE));
    }

    /** Người dùng bị khóa hay xóa giữa chừng: bước mất tác dụng. */
    private UserEntity user(String challengeId, Challenge challenge) {
        UserEntity user = users.findById(challenge.userId()).filter(u -> u.getStatus() == UserStatus.ACTIVE).orElse(null);
        if (user == null) {
            challenges.delete(challengeId);
            throw new BusinessException(IdentityErrorCode.INVALID_MFA_CHALLENGE);
        }
        return user;
    }

    private void fail(String challengeId, Challenge challenge, UserEntity user) {
        passwords.recordFailure(user);
        if (challenges.recordFailure(challengeId) >= mfa.settings().maxAttempts()) {
            challenges.delete(challengeId);
        }
        audit.save(AuditLogEntity.of(user.getId(), "MFA_FAILED", "User", user.getId().toString(),
                challenge.ipAddress()));
        throw new BusinessException(IdentityErrorCode.INVALID_MFA_CODE);
    }

    /** Lấy-và-xóa bước: hai yêu cầu cùng lúc thì chỉ một bên có token. */
    private TokenPair finish(String challengeId, Challenge challenge, UserEntity user) {
        if (challenges.consume(challengeId).isEmpty()) {
            throw new BusinessException(IdentityErrorCode.INVALID_MFA_CHALLENGE);
        }
        passwords.reset(user);
        return sessions.open(user.getId(), challenge.channel(), challenge.ipAddress(), challenge.userAgent(),
                SessionIssuer.AMR_PASSWORD_OTP);
    }
}
