package com.htv.identity.application;

import java.time.Duration;

/**
 * Cấu hình MFA mà tầng application cần (D3: mặc định tắt toàn hệ thống).
 *
 * @param enabled           tắt thì mọi API MFA trả {@code IDENTITY-4046} và đăng nhập chỉ cần mật khẩu
 * @param issuerName        tên hiện trong ứng dụng xác thực
 * @param challengeTtl      thời gian sống của bước nhập mã sau mật khẩu
 * @param maxAttempts       số lần nhập sai tối đa của một bước nhập mã
 * @param enrollmentTtl     thời gian để xác nhận mã đầu tiên khi đăng ký
 * @param recoveryCodeCount số mã khôi phục mỗi lần tạo
 */
public record MfaSettings(boolean enabled, String issuerName, Duration challengeTtl, int maxAttempts,
                          Duration enrollmentTtl, int recoveryCodeCount) {

    public MfaSettings {
        if (issuerName == null || issuerName.isBlank()) {
            throw new IllegalArgumentException("issuerName is required");
        }
        if (challengeTtl.isNegative() || challengeTtl.isZero() || enrollmentTtl.isNegative() || enrollmentTtl.isZero()) {
            throw new IllegalArgumentException("TTLs must be positive");
        }
        if (maxAttempts < 1 || recoveryCodeCount < 1 || recoveryCodeCount > 20) {
            throw new IllegalArgumentException("maxAttempts must be >= 1, recoveryCodeCount 1..20");
        }
    }
}
