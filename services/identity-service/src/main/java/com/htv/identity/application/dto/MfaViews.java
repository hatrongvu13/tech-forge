package com.htv.identity.application.dto;

import java.time.Instant;
import java.util.List;

/** Dữ liệu MFA trả ra ngoài. Không bao giờ chứa secret đã lưu hay băm của mã khôi phục. */
public final class MfaViews {

    private MfaViews() {
    }

    /**
     * Bắt đầu đăng ký: secret và URI để client vẽ QR. Chỉ trả MỘT lần, lúc tạo.
     *
     * @param secret dạng base32, để người dùng gõ tay nếu không quét được QR
     */
    public record Enrollment(String secret, String otpauthUri, Instant expiresAt) {
    }

    /** Mã khôi phục dạng gốc. Chỉ trả MỘT lần, lúc tạo; server chỉ giữ HMAC. */
    public record RecoveryCodes(List<String> codes) {

        public RecoveryCodes {
            codes = List.copyOf(codes);
        }
    }

    /**
     * Trạng thái MFA của một người dùng.
     *
     * @param systemEnabled   tính năng MFA của hệ thống đang bật
     * @param state           NONE, PENDING hoặc ACTIVE
     * @param requiredByUser  admin bắt người này bật MFA
     * @param requiredByRoles mã các role đang hiệu lực bắt bật MFA
     */
    public record Status(boolean systemEnabled, String state, Instant confirmedAt, Instant lastUsedAt,
                         long recoveryCodesLeft, boolean requiredByUser, List<String> requiredByRoles) {

        public Status {
            requiredByRoles = List.copyOf(requiredByRoles);
        }

        public boolean required() {
            return requiredByUser || !requiredByRoles.isEmpty();
        }
    }

    /** Hoàn tất đăng ký trong lúc đăng nhập: có token và mã khôi phục. */
    public record EnrolledLogin(TokenPair tokens, List<String> recoveryCodes) {

        public EnrolledLogin {
            recoveryCodes = List.copyOf(recoveryCodes);
        }
    }
}
