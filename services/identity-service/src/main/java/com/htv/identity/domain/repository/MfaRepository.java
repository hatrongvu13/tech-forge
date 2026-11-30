package com.htv.identity.domain.repository;

import com.htv.identity.domain.model.identity.MfaFactorEntity;
import com.htv.identity.domain.model.identity.MfaRecoveryCodeEntity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Factor MFA và mã khôi phục của người dùng. */
public interface MfaRepository {

    MfaFactorEntity save(MfaFactorEntity factor);

    /** Factor TOTP của người dùng (đang chờ hay đang dùng). */
    Optional<MfaFactorEntity> findFactor(UUID userId);

    /**
     * Ghi bước TOTP vừa dùng, chỉ khi nó mới hơn bước đã ghi, trong một câu lệnh: hai yêu cầu cùng một mã thì chỉ
     * một bên thắng.
     *
     * @return 1 nếu ghi được, 0 nếu mã này (hay mã mới hơn) đã được dùng
     */
    int advanceLastUsedStep(UUID factorId, long step, Instant at);

    void saveRecoveryCodes(List<MfaRecoveryCodeEntity> codes);

    /**
     * Đánh dấu một mã khôi phục đã dùng, chỉ khi nó chưa dùng, trong một câu lệnh.
     *
     * @return 1 nếu dùng được, 0 nếu mã sai hoặc đã dùng
     */
    int useRecoveryCode(UUID userId, String codeHash, Instant at);

    long countUnusedRecoveryCodes(UUID userId);

    void deleteRecoveryCodes(UUID userId);

    /** Xóa factor và mọi mã khôi phục của người dùng (tắt hay reset MFA). */
    void deleteAll(UUID userId);
}
