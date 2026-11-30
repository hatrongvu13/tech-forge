package com.htv.identity.interfaces.rest;

import com.htv.identity.application.dto.MfaViews;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

/** Dữ liệu vào/ra của API MFA (tự quản và quản trị). Không bao giờ có secret đã lưu hay băm của mã khôi phục. */
final class MfaDtos {

    private MfaDtos() {
    }

    record PasswordRequest(@NotBlank @Size(max = 128) String password) {
    }

    record CodeRequest(@NotBlank @Size(max = 16) @Schema(description = "Mã 6 số từ ứng dụng xác thực") String code) {
    }

    record DisableMfaRequest(
            @NotBlank @Size(max = 128) String password,
            @NotBlank @Size(max = 16) @Schema(description = "Mã 6 số từ ứng dụng xác thực") String code) {
    }

    record MfaRequirementRequest(
            @NotNull Boolean required,
            @NotNull @Schema(description = AdminDtos.VERSION_DOC) Long version) {
    }

    record RecoveryCodesResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED, description = "Chỉ hiện một lần. Bộ cũ (nếu có) hết tác dụng") List<String> codes) {
    }

    record MfaStatusResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED, description = "MFA của hệ thống đang bật") boolean systemEnabled,
            @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = {"NONE", "PENDING", "ACTIVE"}) String state,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) Instant confirmedAt,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) Instant lastUsedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) long recoveryCodesLeft,
            @Schema(requiredMode = RequiredMode.REQUIRED, description = "Bị bắt buộc (từ người dùng hay từ role)") boolean required,
            @Schema(requiredMode = RequiredMode.REQUIRED, description = "Admin bắt riêng người này") boolean requiredByUser,
            @Schema(requiredMode = RequiredMode.REQUIRED, description = "Mã các role bắt MFA") List<String> requiredByRoles) {

        static MfaStatusResponse of(MfaViews.Status s) {
            return new MfaStatusResponse(s.systemEnabled(), s.state(), s.confirmedAt(), s.lastUsedAt(),
                    s.recoveryCodesLeft(), s.required(), s.requiredByUser(), s.requiredByRoles());
        }
    }
}
