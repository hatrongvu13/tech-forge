package com.htv.identity.interfaces.rest;

import com.htv.api.model.BaseResponse;
import com.htv.identity.application.dto.RoleView;
import com.htv.identity.application.usecase.CreateRoleUseCase;
import com.htv.identity.application.usecase.ListRolesUseCase;
import com.htv.identity.application.usecase.ManageRolesUseCase;
import com.htv.identity.interfaces.rest.AdminDtos.CreateRoleRequest;
import com.htv.identity.interfaces.rest.AdminDtos.ReplacePermissionsRequest;
import com.htv.identity.interfaces.rest.AdminDtos.RoleResponse;
import com.htv.identity.interfaces.rest.AdminDtos.UpdateRoleRequest;
import com.htv.shared.auth.RequirePermission;
import com.htv.starter.web.ApiResponses;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/roles")
@Tag(name = "Roles", description = "Quản trị role")
public class RoleAdminController {

    private static final String COVERS = " Người gọi phải đang có mọi quyền của role: IDENTITY-4031 (403).";

    private final ListRolesUseCase listRoles;
    private final CreateRoleUseCase createRole;
    private final ManageRolesUseCase manageRoles;

    public RoleAdminController(ListRolesUseCase listRoles, CreateRoleUseCase createRole, ManageRolesUseCase manageRoles) {
        this.listRoles = listRoles;
        this.createRole = createRole;
        this.manageRoles = manageRoles;
    }

    @GetMapping
    @RequirePermission(value = "role:read", description = "Xem danh sách role và quyền của role")
    @Operation(operationId = "listRoles", summary = "Danh sách role kèm quyền", description = "Cần quyền role:read. Không phân trang (số role nhỏ).")
    public BaseResponse<List<RoleResponse>> list() {
        return ApiResponses.success(listRoles.execute().stream().map(RoleResponse::of).toList());
    }

    @GetMapping("/{roleId}")
    @RequirePermission("role:read")
    @Operation(operationId = "getRole", summary = "Chi tiết role", description = "Cần quyền role:read. Không có: IDENTITY-4042 (404).")
    public BaseResponse<RoleResponse> get(@PathVariable UUID roleId) {
        return ApiResponses.success(RoleResponse.of(manageRoles.get(roleId)));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(value = "role:create", description = "Tạo role")
    @Operation(operationId = "createRole", summary = "Tạo role",
            description = "Cần quyền role:create. Chỉ cấp được quyền mà người gọi đang có (IDENTITY-4031, 403), quyền phải "
                    + "có trong danh mục và đang active (IDENTITY-4003, 400). Role không có quyền nào là hợp lệ.")
    public BaseResponse<RoleResponse> create(@Valid @RequestBody CreateRoleRequest body,
                                             @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                             @Parameter(hidden = true) HttpServletRequest request) {
        RoleView role = createRole.execute(caller(jwt), request.getRemoteAddr(),
                new CreateRoleUseCase.Command(body.code(), body.name(), body.description(),
                        Boolean.TRUE.equals(body.mfaRequired()), body.permissions()));
        return ApiResponses.success(RoleResponse.of(role));
    }

    @PutMapping("/{roleId}")
    @RequirePermission(value = "role:update", description = "Sửa role và tập quyền của role")
    @Operation(operationId = "updateRole", summary = "Sửa tên, mô tả, bắt buộc MFA",
            description = "Cần quyền role:update. Mã role không đổi." + COVERS
                    + " Người khác vừa sửa: IDENTITY-4094 (409).")
    public BaseResponse<RoleResponse> update(@PathVariable UUID roleId, @Valid @RequestBody UpdateRoleRequest body,
                                             @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                             @Parameter(hidden = true) HttpServletRequest request) {
        RoleView role = manageRoles.update(caller(jwt), request.getRemoteAddr(), roleId,
                new ManageRolesUseCase.Update(body.name(), body.description(), body.mfaRequired(), body.version()));
        return ApiResponses.success(RoleResponse.of(role));
    }

    @PutMapping("/{roleId}/permissions")
    @RequirePermission("role:update")
    @Operation(operationId = "replaceRolePermissions", summary = "Thay cả tập quyền của role",
            description = "Cần quyền role:update và đang có mọi quyền cũ lẫn mới: IDENTITY-4031 (403). Quyền phải có "
                    + "trong danh mục và đang active: IDENTITY-4003 (400). Role hệ thống: IDENTITY-4096 (409). Bỏ * làm "
                    + "mất super admin cuối: IDENTITY-4095 (409). Quyền của người mang role cập nhật ngay.")
    public BaseResponse<RoleResponse> replacePermissions(@PathVariable UUID roleId,
                                                         @Valid @RequestBody ReplacePermissionsRequest body,
                                                         @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                                         @Parameter(hidden = true) HttpServletRequest request) {
        RoleView role = manageRoles.replacePermissions(caller(jwt), request.getRemoteAddr(), roleId, body.permissions(),
                body.version());
        return ApiResponses.success(RoleResponse.of(role));
    }

    @DeleteMapping("/{roleId}")
    @RequirePermission(value = "role:delete", description = "Xóa role")
    @Operation(operationId = "deleteRole", summary = "Xóa role không còn ai mang",
            description = "Cần quyền role:delete." + COVERS + " Còn người mang (kể cả lần gán sắp bắt đầu): "
                    + "IDENTITY-4093 (409). Role hệ thống: IDENTITY-4096 (409).")
    public BaseResponse<Void> delete(@PathVariable UUID roleId,
                                     @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                     @Parameter(hidden = true) HttpServletRequest request) {
        manageRoles.delete(caller(jwt), request.getRemoteAddr(), roleId);
        return ApiResponses.success();
    }

    private static UUID caller(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
