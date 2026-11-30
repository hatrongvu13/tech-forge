package com.htv.identity.domain.model.identity;

import com.htv.identity.domain.enums.MfaFactorStatus;
import com.htv.identity.domain.enums.MfaFactorType;
import com.htv.starter.jpa.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Một factor MFA của người dùng (tối đa một cho mỗi loại). Secret chỉ lưu dạng đã mã hóa; entity không bao giờ giữ
 * secret gốc.
 */
@Entity
@Table(name = "iam_mfa_factor")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MfaFactorEntity extends AuditableEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, updatable = false, length = 20)
    private MfaFactorType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private MfaFactorStatus status;

    @Column(name = "secret_ciphertext", nullable = false)
    private byte[] secretCiphertext;

    @Column(name = "secret_key_id", nullable = false, length = 64)
    private String secretKeyId;

    /** Bước TOTP của lần dùng gần nhất: mã của bước này hay bước cũ hơn không dùng lại được. */
    @Column(name = "last_used_step")
    private Long lastUsedStep;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    @Column(name = "pending_expires_at")
    private Instant pendingExpiresAt;

    public static MfaFactorEntity pendingTotp(UUID userId, String keyId, byte[] ciphertext, Instant expiresAt) {
        if (userId == null || keyId == null || ciphertext == null || ciphertext.length == 0 || expiresAt == null) {
            throw new IllegalArgumentException("userId, keyId, ciphertext and expiresAt are required");
        }
        MfaFactorEntity f = new MfaFactorEntity();
        f.userId = userId;
        f.type = MfaFactorType.TOTP;
        f.status = MfaFactorStatus.PENDING;
        f.secretKeyId = keyId;
        f.secretCiphertext = ciphertext.clone();
        f.pendingExpiresAt = expiresAt;
        return f;
    }

    /** Thay secret của factor đang chờ (người dùng bắt đầu đăng ký lại). */
    public void replacePending(String keyId, byte[] ciphertext, Instant expiresAt) {
        if (status != MfaFactorStatus.PENDING) {
            throw new IllegalStateException("only a pending factor can be replaced");
        }
        this.secretKeyId = keyId;
        this.secretCiphertext = ciphertext.clone();
        this.pendingExpiresAt = expiresAt;
    }

    public void activate(long step, Instant at) {
        if (status != MfaFactorStatus.PENDING) {
            throw new IllegalStateException("factor is already active");
        }
        this.status = MfaFactorStatus.ACTIVE;
        this.confirmedAt = at;
        this.lastUsedStep = step;
        this.lastUsedAt = at;
        this.pendingExpiresAt = null;
    }

    public boolean isActive() {
        return status == MfaFactorStatus.ACTIVE;
    }

    public boolean isPendingUsable(Instant now) {
        return status == MfaFactorStatus.PENDING && now.isBefore(pendingExpiresAt);
    }

    public byte[] getSecretCiphertext() {
        return secretCiphertext.clone();
    }
}
