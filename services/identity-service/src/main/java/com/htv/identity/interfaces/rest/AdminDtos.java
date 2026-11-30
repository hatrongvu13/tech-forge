package com.htv.identity.interfaces.rest;

import com.htv.identity.application.dto.AssignmentView;
import com.htv.identity.application.dto.RoleView;
import com.htv.identity.application.dto.UserView;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Dữ liệu vào/ra của API quản trị người dùng và role. Phản hồi luôn có mọi trường bắt buộc; không bao giờ có mật khẩu. */
final class AdminDtos {

    private AdminDtos() {
    }

    static final String VERSION_DOC = "version đọc được ở lần GET trước. Người khác đã sửa: IDENTITY-4094 (409), tải lại rồi thử lại";

    // ------------------------------------------------------------------ người dùng

    record CreateUserRequest(
            @NotBlank @Size(min = 3, max = 100) String username,
            @NotBlank @Size(max = 128) @Schema(description = "12 ký tự trở lên, tối đa 72 byte, không trùng tên đăng nhập") String password,
            @Email @Size(max = 255) String email,
            @Size(max = 32) String phone,
            @Size(max = 255) String fullName,
            @Schema(description = "Bắt người dùng bật MFA (chỉ có tác dụng khi hệ thống bật MFA). Mặc định false") Boolean mfaRequired) {
    }

    record UpdateUserRequest(
            @Email @Size(max = 255) @Schema(description = "Bỏ trống là xóa") String email,
            @Size(max = 32) @Schema(description = "Bỏ trống là xóa") String phone,
            @Size(max = 255) @Schema(description = "Bỏ trống là xóa") String fullName,
            @NotNull @Schema(description = VERSION_DOC) Long version) {
    }

    record ChangeStatusRequest(
            @NotBlank @Schema(allowableValues = {"ACTIVE", "INACTIVE", "LOCKED"}) String status,
            @NotNull @Schema(description = VERSION_DOC) Long version) {
    }

    record SetPasswordRequest(
            @NotBlank @Size(max = 128) @Schema(description = "12 ký tự trở lên, tối đa 72 byte, không trùng tên đăng nhập") String password) {
    }

    record UserResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = RequiredMode.REQUIRED) String username,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) String email,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) String phone,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) String fullName,
            @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = {"ACTIVE", "INACTIVE", "LOCKED", "DELETED"}) String status,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean mfaRequired,
            @Schema(requiredMode = RequiredMode.REQUIRED) long version,
            @Schema(requiredMode = RequiredMode.REQUIRED) Instant createdAt) {

        static UserResponse of(UserView u) {
            return new UserResponse(u.id(), u.username(), u.email(), u.phone(), u.fullName(), u.status(),
                    u.mfaRequired(), u.version(), u.createdAt());
        }
    }

    record UserDetailResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) UserResponse user,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<RoleAssignmentResponse> roles) {
    }

    // ------------------------------------------------------------------ gán role

    record AssignRoleRequest(
            @NotNull UUID roleId,
            @Schema(description = "Bắt đầu hiệu lực; bỏ trống là ngay bây giờ") Instant from,
            @Schema(description = "Hết hiệu lực; bỏ trống là vô thời hạn") Instant to) {
    }

    record AssignmentResponse(@Schema(requiredMode = RequiredMode.REQUIRED) UUID assignmentId) {
    }

    record RoleAssignmentResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) UUID assignmentId,
            @Schema(requiredMode = RequiredMode.REQUIRED) UUID roleId,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true, description = "null nếu role đã bị xóa") String roleCode,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) String roleName,
            @Schema(requiredMode = RequiredMode.REQUIRED) Instant from,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true, description = "null là vô thời hạn") Instant to,
            @Schema(requiredMode = RequiredMode.REQUIRED, description = "Đang hiệu lực lúc đọc") boolean active,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) UUID assignedBy) {

        static RoleAssignmentResponse of(AssignmentView a) {
            return new RoleAssignmentResponse(a.id(), a.roleId(), a.roleCode(), a.roleName(), a.from(), a.to(),
                    a.active(), a.assignedBy());
        }
    }

    // ------------------------------------------------------------------ role

    record CreateRoleRequest(
            @NotBlank @Size(min = 2, max = 64) @Schema(description = "Chữ hoa, số và dấu gạch dưới, bắt đầu bằng chữ") String code,
            @NotBlank @Size(max = 255) String name,
            @Size(max = 500) String description,
            @Schema(description = "Mọi người mang role phải bật MFA (khi hệ thống bật MFA). Mặc định false") Boolean mfaRequired,
            @Size(max = 100) @Schema(description = "Mã các quyền cấp cho role (đã có trong danh mục, đang active). Rỗng là hợp lệ") List<@NotBlank String> permissions) {
    }

    record UpdateRoleRequest(
            @NotBlank @Size(max = 255) String name,
            @Size(max = 500) String description,
            @NotNull Boolean mfaRequired,
            @NotNull @Schema(description = VERSION_DOC) Long version) {
    }

    record ReplacePermissionsRequest(
            @NotNull @Size(max = 100) @Schema(description = "Tập quyền mới, thay hoàn toàn tập cũ. Rỗng là hợp lệ") List<@NotBlank String> permissions,
            @NotNull @Schema(description = VERSION_DOC) Long version) {
    }

    record RoleResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = RequiredMode.REQUIRED) String code,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) String description,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean systemRole,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean mfaRequired,
            @Schema(requiredMode = RequiredMode.REQUIRED) long version,
            @Schema(requiredMode = RequiredMode.REQUIRED, description = "Số người đang mang role") long activeUsers,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> permissions) {

        static RoleResponse of(RoleView r) {
            return new RoleResponse(r.id(), r.code(), r.name(), r.description(), r.systemRole(), r.mfaRequired(),
                    r.version(), r.activeUsers(), r.permissions());
        }
    }
}
