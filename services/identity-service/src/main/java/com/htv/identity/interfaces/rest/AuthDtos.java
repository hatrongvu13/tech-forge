package com.htv.identity.interfaces.rest;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Dữ liệu vào/ra của API đăng nhập. Gom một chỗ vì đều nhỏ và chỉ dùng cho {@link AuthController}. */
final class AuthDtos {

    private AuthDtos() {
    }

    record LoginRequest(@NotBlank @Size(max = 100) String username, @NotBlank @Size(max = 128) String password) {
    }

    /** Client native gửi refresh trong body. Web dùng cookie nên có thể bỏ trống. */
    record RefreshRequest(@Size(max = 512) String refreshToken) {
    }

    /**
     * @param refreshToken null với client web (refresh nằm trong cookie HttpOnly)
     * @param expiresIn    số giây còn lại của access token
     */
    record TokenResponse(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String accessToken,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, allowableValues = "Bearer") String tokenType,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long expiresIn,
            @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED, nullable = true) String refreshToken) {
    }

    /**
     * Kết quả đăng nhập. {@code AUTHENTICATED}: có token như {@link TokenResponse}. {@code MFA_REQUIRED}: nhập mã ở
     * {@code /auth/mfa/verify}. {@code MFA_ENROLLMENT_REQUIRED}: bị bắt buộc bật MFA, đăng ký ở {@code /auth/mfa/enroll}.
     */
    record LoginResponse(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED,
                    allowableValues = {"AUTHENTICATED", "MFA_REQUIRED", "MFA_ENROLLMENT_REQUIRED"}) String status,
            @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED, nullable = true) String accessToken,
            @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED, nullable = true, allowableValues = "Bearer") String tokenType,
            @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED, nullable = true) Long expiresIn,
            @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED, nullable = true) String refreshToken,
            @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED, nullable = true, description = "Mã bước MFA, dùng một lần") String challengeId,
            @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED, nullable = true, description = "Số giây còn lại của bước MFA") Long challengeExpiresIn,
            @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED, nullable = true, description = "TOTP, RECOVERY_CODE") List<String> methods) {
    }

    record MfaVerifyRequest(
            @NotBlank @Size(max = 64) String challengeId,
            @Size(max = 16) @Schema(description = "Mã 6 số từ ứng dụng xác thực") String code,
            @Size(max = 32) @Schema(description = "Một mã khôi phục, thay cho code") String recoveryCode) {
    }

    record MfaChallengeRequest(@NotBlank @Size(max = 64) String challengeId) {
    }

    record MfaEnrollConfirmRequest(
            @NotBlank @Size(max = 64) String challengeId,
            @NotBlank @Size(max = 16) String code) {
    }

    record EnrollmentResponse(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "Base32, để gõ tay nếu không quét được QR") String secret,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "otpauth://, client vẽ thành QR") String otpauthUri,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant expiresAt) {
    }

    record EnrolledLoginResponse(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) LoginResponse login,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "Chỉ hiện một lần. Người dùng phải cất giữ") List<String> recoveryCodes) {
    }

    record MeResponse(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String username,
            @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED, nullable = true) String email,
            @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED, nullable = true) String fullName,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Set<String> permissions) {
    }
}
