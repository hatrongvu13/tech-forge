package com.htv.identity.interfaces.rest;

import com.htv.api.model.BaseResponse;
import com.htv.api.model.CursorPage;
import com.htv.identity.application.dto.UserDetailView;
import com.htv.identity.application.dto.UserView;
import com.htv.identity.application.usecase.AdminSessionsUseCase;
import com.htv.identity.application.usecase.CreateUserUseCase;
import com.htv.identity.application.usecase.ManageUserRolesUseCase;
import com.htv.identity.application.usecase.ManageUsersUseCase;
import com.htv.identity.application.usecase.QueryUsersUseCase;
import com.htv.identity.interfaces.rest.AdminDtos.AssignRoleRequest;
import com.htv.identity.interfaces.rest.AdminDtos.AssignmentResponse;
import com.htv.identity.interfaces.rest.AdminDtos.ChangeStatusRequest;
import com.htv.identity.interfaces.rest.AdminDtos.CreateUserRequest;
import com.htv.identity.interfaces.rest.AdminDtos.RoleAssignmentResponse;
import com.htv.identity.interfaces.rest.AdminDtos.SetPasswordRequest;
import com.htv.identity.interfaces.rest.AdminDtos.UpdateUserRequest;
import com.htv.identity.interfaces.rest.AdminDtos.UserDetailResponse;
import com.htv.identity.interfaces.rest.AdminDtos.UserResponse;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Quản trị người dùng và lần gán role. Mỗi thao tác cần quyền riêng. Thao tác ghi lên người khác còn cần người kia là
 * cấp dưới (IDENTITY-4032), không chạm role mạnh hơn mình (IDENTITY-4031) và không làm mất super admin cuối
 * (IDENTITY-4095). Xem docs/thiet-ke-mfa-quan-tri.md mục 2.
 */
@RestController
@RequestMapping("/api/v1/users")
@Tag(name = "Users", description = "Quản trị người dùng")
public class UserAdminController {

    private static final String GUARDS = " Người kia phải là cấp dưới và không phải chính mình: IDENTITY-4032 (403). "
            + "Người đã xóa hoặc không tồn tại: IDENTITY-4041 (404).";

    private final CreateUserUseCase createUser;
    private final QueryUsersUseCase queryUsers;
    private final ManageUsersUseCase manageUsers;
    private final ManageUserRolesUseCase manageRoles;
    private final AdminSessionsUseCase adminSessions;

    public UserAdminController(CreateUserUseCase createUser, QueryUsersUseCase queryUsers,
                               ManageUsersUseCase manageUsers, ManageUserRolesUseCase manageRoles,
                               AdminSessionsUseCase adminSessions) {
        this.createUser = createUser;
        this.queryUsers = queryUsers;
        this.manageUsers = manageUsers;
        this.manageRoles = manageRoles;
        this.adminSessions = adminSessions;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(value = "user:create", description = "Tạo người dùng")
    @Operation(operationId = "createUser", summary = "Tạo người dùng (chưa có role nào)",
            description = "Cần quyền user:create. Người dùng mới chưa có quyền gì cho tới khi được gán role. "
                    + "Trùng tên đăng nhập hoặc email: IDENTITY-4091 (409). Mật khẩu không đạt: IDENTITY-4002 (400).")
    public BaseResponse<UserResponse> create(@Valid @RequestBody CreateUserRequest body,
                                             @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                             @Parameter(hidden = true) HttpServletRequest request) {
        UserView user = createUser.execute(caller(jwt), request.getRemoteAddr(),
                new CreateUserUseCase.Command(body.username(), body.password(), body.email(), body.phone(),
                        body.fullName(), Boolean.TRUE.equals(body.mfaRequired())));
        return ApiResponses.success(UserResponse.of(user));
    }

    @GetMapping
    @RequirePermission(value = "user:read", description = "Xem và tìm người dùng")
    @Operation(operationId = "listUsers", summary = "Tìm người dùng",
            description = "Cần quyền user:read. Mới nhất trước. Phân trang theo con trỏ: gửi lại nguyên văn nextCursor "
                    + "làm cursor; nextCursor rỗng là trang cuối. limit mặc định 20, tối đa 100. Không có status thì "
                    + "không gồm người đã xóa.")
    public BaseResponse<CursorPage<UserResponse>> list(
            @Parameter(description = "Tiền tố tên đăng nhập, email hay họ tên") @RequestParam(required = false) String q,
            @Parameter(description = "ACTIVE, INACTIVE, LOCKED hoặc DELETED") @RequestParam(required = false) String status,
            @Parameter(description = "Chỉ người đang mang role này") @RequestParam(required = false) UUID roleId,
            @Parameter(description = "Con trỏ của trang trước (chuỗi mờ)") @RequestParam(required = false) String cursor,
            @Parameter(description = "Số dòng, 1 đến 100") @RequestParam(required = false) Integer limit) {
        CursorPage<UserView> page = queryUsers.list(new QueryUsersUseCase.Query(q, status, roleId, cursor, limit));
        return ApiResponses.success(new CursorPage<>(page.items().stream().map(UserResponse::of).toList(),
                page.nextCursor()));
    }

    @GetMapping("/{userId}")
    @RequirePermission("user:read")
    @Operation(operationId = "getUser", summary = "Chi tiết người dùng và các lần gán role",
            description = "Cần quyền user:read. Người đã xóa: IDENTITY-4041 (404).")
    public BaseResponse<UserDetailResponse> get(@PathVariable UUID userId) {
        UserDetailView detail = queryUsers.get(userId);
        return ApiResponses.success(new UserDetailResponse(UserResponse.of(detail.user()),
                detail.roles().stream().map(RoleAssignmentResponse::of).toList()));
    }

    @PutMapping("/{userId}")
    @RequirePermission(value = "user:update", description = "Sửa hồ sơ người dùng")
    @Operation(operationId = "updateUser", summary = "Sửa email, điện thoại, họ tên",
            description = "Cần quyền user:update. Thay cả ba trường: bỏ trống là xóa." + GUARDS
                    + " Email trùng: IDENTITY-4091 (409). Người khác vừa sửa: IDENTITY-4094 (409).")
    public BaseResponse<UserResponse> update(@PathVariable UUID userId, @Valid @RequestBody UpdateUserRequest body,
                                             @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                             @Parameter(hidden = true) HttpServletRequest request) {
        UserView user = manageUsers.updateProfile(caller(jwt), request.getRemoteAddr(), userId,
                new ManageUsersUseCase.Profile(body.email(), body.phone(), body.fullName(), body.version()));
        return ApiResponses.success(UserResponse.of(user));
    }

    @PutMapping("/{userId}/status")
    @RequirePermission(value = "user:change-status", description = "Khóa, tắt, mở người dùng")
    @Operation(operationId = "changeUserStatus", summary = "Đổi trạng thái: ACTIVE, INACTIVE, LOCKED",
            description = "Cần quyền user:change-status. Khóa hay tắt thì mọi phiên của người kia bị thu hồi." + GUARDS
                    + " Trạng thái khác: IDENTITY-4004 (400). Làm mất super admin cuối: IDENTITY-4095 (409).")
    public BaseResponse<UserResponse> changeStatus(@PathVariable UUID userId,
                                                   @Valid @RequestBody ChangeStatusRequest body,
                                                   @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                                   @Parameter(hidden = true) HttpServletRequest request) {
        UserView user = manageUsers.changeStatus(caller(jwt), request.getRemoteAddr(), userId, body.status(),
                body.version());
        return ApiResponses.success(UserResponse.of(user));
    }

    @PostMapping("/{userId}/password")
    @RequirePermission(value = "user:reset-password", description = "Đặt mật khẩu mới cho người dùng")
    @Operation(operationId = "setUserPassword", summary = "Đặt mật khẩu mới",
            description = "Cần quyền user:reset-password. Mọi phiên của người kia bị thu hồi." + GUARDS
                    + " Mật khẩu không đạt: IDENTITY-4002 (400).")
    public BaseResponse<Void> setPassword(@PathVariable UUID userId, @Valid @RequestBody SetPasswordRequest body,
                                          @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                          @Parameter(hidden = true) HttpServletRequest request) {
        manageUsers.setPassword(caller(jwt), request.getRemoteAddr(), userId, body.password());
        return ApiResponses.success();
    }

    @DeleteMapping("/{userId}")
    @RequirePermission(value = "user:delete", description = "Xóa người dùng")
    @Operation(operationId = "deleteUser", summary = "Xóa người dùng (xóa mềm)",
            description = "Cần quyền user:delete. Trạng thái thành DELETED, lần gán đang hiệu lực kết thúc, mọi phiên bị "
                    + "thu hồi. Không khôi phục được; tên đăng nhập không dùng lại được." + GUARDS
                    + " Làm mất super admin cuối: IDENTITY-4095 (409).")
    public BaseResponse<Void> delete(@PathVariable UUID userId,
                                     @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                     @Parameter(hidden = true) HttpServletRequest request) {
        manageUsers.delete(caller(jwt), request.getRemoteAddr(), userId);
        return ApiResponses.success();
    }

    @GetMapping("/{userId}/roles")
    @RequirePermission("user:read")
    @Operation(operationId = "listUserRoles", summary = "Mọi lần gán role của người dùng (kể cả đã hết hạn)",
            description = "Cần quyền user:read. Mới nhất trước.")
    public BaseResponse<List<RoleAssignmentResponse>> roles(@PathVariable UUID userId) {
        return ApiResponses.success(queryUsers.roles(userId).stream().map(RoleAssignmentResponse::of).toList());
    }

    @PostMapping("/{userId}/roles")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(value = "user:assign-role", description = "Gán và thu hồi role của người dùng")
    @Operation(operationId = "assignRole", summary = "Gán role cho người dùng",
            description = "Cần quyền user:assign-role, và người gọi phải đang có mọi quyền của role đó, nếu không: "
                    + "IDENTITY-4031 (403)." + GUARDS + " Quyền hiệu lực của người dùng cập nhật ngay (cache bị xóa).")
    public BaseResponse<AssignmentResponse> assign(@PathVariable UUID userId, @Valid @RequestBody AssignRoleRequest body,
                                                   @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                                   @Parameter(hidden = true) HttpServletRequest request) {
        UUID id = manageRoles.assign(caller(jwt), request.getRemoteAddr(), userId, body.roleId(), body.from(), body.to());
        return ApiResponses.success(new AssignmentResponse(id));
    }

    @DeleteMapping("/{userId}/roles/{assignmentId}")
    @RequirePermission("user:assign-role")
    @Operation(operationId = "revokeRole", summary = "Thu hồi một lần gán role",
            description = "Cần quyền user:assign-role và đang có mọi quyền của role bị thu hồi." + GUARDS
                    + " Lần gán không thuộc người dùng này: IDENTITY-4044 (404). Làm mất super admin cuối: "
                    + "IDENTITY-4095 (409).")
    public BaseResponse<Void> revoke(@PathVariable UUID userId, @PathVariable UUID assignmentId,
                                     @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                     @Parameter(hidden = true) HttpServletRequest request) {
        manageRoles.revoke(caller(jwt), request.getRemoteAddr(), userId, assignmentId);
        return ApiResponses.success();
    }

    @GetMapping("/{userId}/sessions")
    @RequirePermission(value = "session:read", description = "Xem phiên đăng nhập của người dùng")
    @Operation(operationId = "listUserSessions", summary = "Phiên đang mở của người dùng",
            description = "Cần quyền session:read. Mới nhất trước.")
    public BaseResponse<List<SelfDtos.SessionResponse>> sessions(@PathVariable UUID userId) {
        return ApiResponses.success(adminSessions.list(userId).stream().map(SelfDtos.SessionResponse::of).toList());
    }

    @DeleteMapping("/{userId}/sessions")
    @RequirePermission(value = "session:revoke", description = "Đăng xuất người dùng khỏi mọi thiết bị")
    @Operation(operationId = "revokeUserSessions", summary = "Đăng xuất người dùng khỏi mọi thiết bị",
            description = "Cần quyền session:revoke. Access token đã phát còn dùng được tối đa 5 phút." + GUARDS)
    public BaseResponse<Void> revokeSessions(@PathVariable UUID userId,
                                             @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                             @Parameter(hidden = true) HttpServletRequest request) {
        adminSessions.revokeAll(caller(jwt), request.getRemoteAddr(), userId);
        return ApiResponses.success();
    }

    private static UUID caller(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
