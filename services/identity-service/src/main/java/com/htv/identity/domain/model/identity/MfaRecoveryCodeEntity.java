package com.htv.identity.domain.model.identity;

import com.htv.starter.jpa.AppendOnlyEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Một mã khôi phục MFA, chỉ lưu HMAC. Dòng không sửa qua entity: đánh dấu đã dùng là một câu UPDATE có điều kiện
 * ({@code used_at is null}) để hai yêu cầu cùng lúc không dùng được cùng một mã.
 */
@Entity
@Table(name = "iam_mfa_recovery_code")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MfaRecoveryCodeEntity extends AppendOnlyEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "code_hash", nullable = false, updatable = false, length = 64)
    private String codeHash;

    @Column(name = "used_at", updatable = false)
    private Instant usedAt;

    public static MfaRecoveryCodeEntity of(UUID userId, String codeHash) {
        if (userId == null || codeHash == null || codeHash.isBlank()) {
            throw new IllegalArgumentException("userId and codeHash are required");
        }
        MfaRecoveryCodeEntity c = new MfaRecoveryCodeEntity();
        c.userId = userId;
        c.codeHash = codeHash;
        return c;
    }
}
