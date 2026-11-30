package com.htv.identity.interfaces.rest;

import com.htv.identity.application.dto.AuditLogView;
import com.htv.identity.application.dto.PermissionView;
import com.htv.identity.application.dto.SessionView;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

/** Dữ liệu vào/ra của API tự quản tài khoản, phiên, danh mục quyền và nhật ký. */
final class SelfDtos {

    private SelfDtos() {
    }

    record UpdateProfileRequest(
            @Email @Size(max = 255) @Schema(description = "Bỏ trống là xóa") String email,
            @Size(max = 32) @Schema(description = "Bỏ trống là xóa") String phone,
            @Size(max = 255) @Schema(description = "Bỏ trống là xóa") String fullName) {
    }

    record ChangePasswordRequest(
            @NotBlank @Size(max = 128) String currentPassword,
            @NotBlank @Size(max = 128) @Schema(description = "12 ký tự trở lên, tối đa 72 byte, không trùng tên đăng nhập") String newPassword) {
    }

    record SessionResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true, description = "web hoặc native") String channel,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) String ipAddress,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) String userAgent,
            @Schema(requiredMode = RequiredMode.REQUIRED) Instant createdAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) Instant expiresAt,
            @Schema(requiredMode = RequiredMode.REQUIRED, description = "Cách xác thực: \"pwd\" hoặc \"pwd otp\"") String amr,
            @Schema(requiredMode = RequiredMode.REQUIRED, description = "Là phiên đang gọi API này") boolean current) {

        static SessionResponse of(SessionView s) {
            return new SessionResponse(s.id(), s.channel(), s.ipAddress(), s.userAgent(), s.createdAt(), s.expiresAt(),
                    s.amr(), s.current());
        }
    }

    record PermissionResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) String code,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) String description,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true, description = "null với quyền đặc biệt *") String serviceName,
            @Schema(requiredMode = RequiredMode.REQUIRED, description = "false: service không còn khai báo, không có tác dụng") boolean active) {

        static PermissionResponse of(PermissionView p) {
            return new PermissionResponse(p.code(), p.description(), p.serviceName(), p.active());
        }
    }

    record AuditLogResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = RequiredMode.REQUIRED) Instant createdAt,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true, description = "Người thực hiện") UUID actorId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String action,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) String entityType,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) String entityId,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) String ipAddress,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) String detail) {

        static AuditLogResponse of(AuditLogView l) {
            return new AuditLogResponse(l.id(), l.createdAt(), l.actorId(), l.action(), l.entityType(), l.entityId(),
                    l.ipAddress(), l.detail());
        }
    }
}
