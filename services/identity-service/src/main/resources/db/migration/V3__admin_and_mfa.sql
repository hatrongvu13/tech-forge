-- Phase 7: quản trị đầy đủ và MFA (docs/thiet-ke-mfa-quan-tri.md mục 5).

-- Bắt buộc MFA theo người dùng và theo role. Mặc định tắt.
ALTER TABLE iam_user ADD COLUMN mfa_required boolean NOT NULL DEFAULT false;
ALTER TABLE iam_role ADD COLUMN mfa_required boolean NOT NULL DEFAULT false;

-- Cách xác thực của phiên (RFC 8176): 'pwd' hoặc 'pwd otp'. Refresh giữ đúng giá trị của lần đăng nhập.
ALTER TABLE iam_user_session ADD COLUMN amr varchar(50) NOT NULL DEFAULT 'pwd';

-- ---------------------------------------------------------- iam_mfa_factor
-- Secret TOTP được mã hóa (AES-256-GCM), không băm được vì phải giải mã để kiểm mã.
CREATE TABLE iam_mfa_factor (
    id                  uuid         PRIMARY KEY,
    version             bigint       NOT NULL DEFAULT 0,
    created_at          timestamptz  NOT NULL,
    updated_at          timestamptz  NOT NULL,
    created_by          varchar(100),
    updated_by          varchar(100),
    user_id             uuid         NOT NULL REFERENCES iam_user (id),
    type                varchar(20)  NOT NULL,
    status              varchar(20)  NOT NULL,
    secret_ciphertext   bytea        NOT NULL,
    secret_key_id       varchar(64)  NOT NULL,
    last_used_step      bigint,
    confirmed_at        timestamptz,
    last_used_at        timestamptz,
    pending_expires_at  timestamptz,
    CONSTRAINT ck_iam_mfa_factor_type   CHECK (type IN ('TOTP')),
    CONSTRAINT ck_iam_mfa_factor_status CHECK (status IN ('PENDING', 'ACTIVE')),
    CONSTRAINT ck_iam_mfa_factor_pending CHECK (status <> 'PENDING' OR pending_expires_at IS NOT NULL),
    CONSTRAINT ux_iam_mfa_factor_user_type UNIQUE (user_id, type)
);

-- --------------------------------------------------- iam_mfa_recovery_code
-- Chỉ lưu HMAC-SHA256 của mã. Dùng một lần (used_at).
CREATE TABLE iam_mfa_recovery_code (
    id          uuid         PRIMARY KEY,
    created_at  timestamptz  NOT NULL,
    user_id     uuid         NOT NULL REFERENCES iam_user (id),
    code_hash   varchar(64)  NOT NULL,
    used_at     timestamptz,
    CONSTRAINT ux_iam_mfa_recovery_code UNIQUE (user_id, code_hash)
);

-- ------------------------------------------------------------- nhật ký, tìm kiếm
-- Mô tả ngắn của thay đổi, ví dụ "status ACTIVE->LOCKED". Không bao giờ chứa bí mật.
ALTER TABLE iam_audit_log ADD COLUMN detail varchar(500);
CREATE INDEX ix_iam_audit_log_created ON iam_audit_log (created_at DESC);
CREATE INDEX ix_iam_user_status       ON iam_user (status);
