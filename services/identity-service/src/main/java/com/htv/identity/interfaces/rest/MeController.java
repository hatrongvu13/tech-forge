package com.htv.identity.interfaces.rest;

import com.htv.api.model.BaseResponse;
import com.htv.identity.application.usecase.GetCurrentUserUseCase;
import com.htv.identity.application.usecase.SelfServiceUseCase;
import com.htv.identity.interfaces.rest.AdminDtos.UserResponse;
import com.htv.identity.interfaces.rest.AuthDtos.MeResponse;
import com.htv.identity.interfaces.rest.SelfDtos.ChangePasswordRequest;
import com.htv.identity.interfaces.rest.SelfDtos.SessionResponse;
import com.htv.identity.interfaces.rest.SelfDtos.UpdateProfileRequest;
import com.htv.starter.web.ApiResponses;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Người đang đăng nhập tự quản tài khoản. Chỉ cần JWT, không cần quyền riêng. Danh sách quyền ở {@code GET /me} chỉ để
 * client ẩn/hiện chức năng, không thay cho việc kiểm ở server.
 */
@RestController
@RequestMapping("/api/v1/me")
@Tag(name = "Me", description = "Người đang đăng nhập")
class MeController {

    private final GetCurrentUserUseCase currentUser;
    private final SelfServiceUseCase self;

    MeController(GetCurrentUserUseCase currentUser, SelfServiceUseCase self) {
        this.currentUser = currentUser;
        this.self = self;
    }

    @GetMapping
    @Operation(summary = "Thông tin người dùng và quyền hiệu lực",
            description = "Quyền chỉ để ẩn/hiện chức năng trên giao diện. Server luôn kiểm quyền thật ở mỗi lời gọi.")
    BaseResponse<MeResponse> me(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {
        GetCurrentUserUseCase.CurrentUser user = currentUser.execute(UUID.fromString(jwt.getSubject()));
        return ApiResponses.success(new MeResponse(user.id(), user.username(), user.email(), user.fullName(),
                user.permissions()));
    }

    @PutMapping
    @Operation(operationId = "updateMyProfile", summary = "Sửa email, điện thoại, họ tên của mình",
            description = "Thay cả ba trường: bỏ trống là xóa. Email trùng: IDENTITY-4091 (409).")
    BaseResponse<UserResponse> updateProfile(@Valid @RequestBody UpdateProfileRequest body,
                                             @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                             @Parameter(hidden = true) HttpServletRequest request) {
        return ApiResponses.success(UserResponse.of(self.updateProfile(UUID.fromString(jwt.getSubject()),
                request.getRemoteAddr(), new SelfServiceUseCase.Profile(body.email(), body.phone(), body.fullName()))));
    }

    @PutMapping("/password")
    @Operation(operationId = "changeMyPassword", summary = "Đổi mật khẩu của mình",
            description = "Cần mật khẩu hiện tại; sai: IDENTITY-4011 (401) và tính vào giới hạn đăng nhập sai "
                    + "(IDENTITY-4291). Mật khẩu mới không đạt: IDENTITY-4002 (400). Mọi phiên khác bị đăng xuất, phiên "
                    + "này giữ nguyên.")
    BaseResponse<Void> changePassword(@Valid @RequestBody ChangePasswordRequest body,
                                      @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                      @Parameter(hidden = true) HttpServletRequest request) {
        self.changePassword(UUID.fromString(jwt.getSubject()), sessionOf(jwt), request.getRemoteAddr(),
                body.currentPassword(), body.newPassword());
        return ApiResponses.success();
    }

    @GetMapping("/sessions")
    @Operation(operationId = "listMySessions", summary = "Các thiết bị đang đăng nhập", description = "Mới nhất trước.")
    BaseResponse<List<SessionResponse>> sessions(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {
        return ApiResponses.success(self.sessions(UUID.fromString(jwt.getSubject()), sessionOf(jwt)).stream()
                .map(SessionResponse::of).toList());
    }

    @DeleteMapping("/sessions/{sessionId}")
    @Operation(operationId = "revokeMySession", summary = "Đăng xuất một thiết bị",
            description = "Phiên không phải của mình hoặc đã đóng: IDENTITY-4047 (404). Access token của thiết bị đó "
                    + "còn dùng được tối đa 5 phút.")
    BaseResponse<Void> revokeSession(@PathVariable UUID sessionId,
                                     @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                     @Parameter(hidden = true) HttpServletRequest request) {
        self.revokeSession(UUID.fromString(jwt.getSubject()), request.getRemoteAddr(), sessionId);
        return ApiResponses.success();
    }

    private static UUID sessionOf(Jwt jwt) {
        String sid = jwt.getClaimAsString("sid");
        return sid == null ? null : UUID.fromString(sid);
    }
}
