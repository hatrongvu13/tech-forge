package com.htv.identity.interfaces.rest;

import com.htv.api.model.BaseResponse;
import com.htv.identity.application.dto.MfaViews;
import com.htv.identity.application.usecase.AdminMfaUseCase;
import com.htv.identity.application.usecase.MfaSelfUseCase;
import com.htv.identity.interfaces.rest.AdminDtos.UserResponse;
import com.htv.identity.interfaces.rest.AuthDtos.EnrollmentResponse;
import com.htv.identity.interfaces.rest.MfaDtos.CodeRequest;
import com.htv.identity.interfaces.rest.MfaDtos.DisableMfaRequest;
import com.htv.identity.interfaces.rest.MfaDtos.MfaRequirementRequest;
import com.htv.identity.interfaces.rest.MfaDtos.MfaStatusResponse;
import com.htv.identity.interfaces.rest.MfaDtos.PasswordRequest;
import com.htv.identity.interfaces.rest.MfaDtos.RecoveryCodesResponse;
import com.htv.shared.auth.RequirePermission;
import com.htv.starter.web.ApiResponses;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * MFA: người dùng tự quản ({@code /api/v1/me/mfa}, chỉ cần JWT) và admin quản lý người dùng cấp dưới
 * ({@code /api/v1/users/{id}/mfa}). MFA của hệ thống tắt thì mọi API ở đây trả IDENTITY-4046 (404).
 */
@RestController
@Tag(name = "MFA", description = "Xác thực hai lớp")
class MfaController {

    private static final String DISABLED = " MFA của hệ thống tắt: IDENTITY-4046 (404).";
    private static final String GUARDS = " Người kia phải là cấp dưới và không phải chính mình: IDENTITY-4032 (403).";

    private final MfaSelfUseCase self;
    private final AdminMfaUseCase admin;

    MfaController(MfaSelfUseCase self, AdminMfaUseCase admin) {
        this.self = self;
        this.admin = admin;
    }

    // ---------------------------------------------------------------- tự quản

    @GetMapping("/api/v1/me/mfa")
    @Operation(operationId = "getMyMfa", summary = "Trạng thái MFA của mình", description = "Không cần quyền riêng." + DISABLED)
    BaseResponse<MfaStatusResponse> myStatus(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {
        return ApiResponses.success(MfaStatusResponse.of(self.status(me(jwt))));
    }

    @PostMapping("/api/v1/me/mfa/totp")
    @Operation(operationId = "beginMyMfaEnrollment", summary = "Bắt đầu bật MFA",
            description = "Cần mật khẩu: sai thì IDENTITY-4011 (401). Trả secret và otpauthUri (vẽ QR) một lần; gọi "
                    + "lại thì secret cũ hết tác dụng. Đã bật: IDENTITY-4097 (409)." + DISABLED)
    ResponseEntity<BaseResponse<EnrollmentResponse>> begin(@Valid @RequestBody PasswordRequest body,
                                                           @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {
        MfaViews.Enrollment e = self.begin(me(jwt), body.password());
        return noStore(new EnrollmentResponse(e.secret(), e.otpauthUri(), e.expiresAt()));
    }

    @PostMapping("/api/v1/me/mfa/totp/confirm")
    @Operation(operationId = "confirmMyMfaEnrollment", summary = "Xác nhận mã đầu tiên, bật MFA",
            description = "Trả mã khôi phục (chỉ hiện một lần). Mọi phiên khác bị đăng xuất. Mã sai: IDENTITY-4013 "
                    + "(401). Chưa bắt đầu hoặc quá 10 phút: IDENTITY-4045 (404)." + DISABLED)
    ResponseEntity<BaseResponse<RecoveryCodesResponse>> confirm(@Valid @RequestBody CodeRequest body,
                                                                @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                                                @Parameter(hidden = true) HttpServletRequest request) {
        return noStore(new RecoveryCodesResponse(self.confirm(me(jwt), session(jwt), request.getRemoteAddr(),
                body.code()).codes()));
    }

    @PostMapping("/api/v1/me/mfa/recovery-codes")
    @Operation(operationId = "regenerateMyRecoveryCodes", summary = "Tạo bộ mã khôi phục mới",
            description = "Cần mã 6 số hiện tại. Bộ cũ hết tác dụng. Chưa bật MFA: IDENTITY-4045 (404)." + DISABLED)
    ResponseEntity<BaseResponse<RecoveryCodesResponse>> regenerate(@Valid @RequestBody CodeRequest body,
                                                                   @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                                                   @Parameter(hidden = true) HttpServletRequest request) {
        return noStore(new RecoveryCodesResponse(self.regenerateRecoveryCodes(me(jwt), request.getRemoteAddr(),
                body.code()).codes()));
    }

    @PostMapping("/api/v1/me/mfa/disable")
    @Operation(operationId = "disableMyMfa", summary = "Tắt MFA",
            description = "Cần mật khẩu và mã 6 số. Bị bắt buộc (bởi admin hay role): IDENTITY-4033 (403). Mọi phiên "
                    + "khác bị đăng xuất." + DISABLED)
    BaseResponse<Void> disable(@Valid @RequestBody DisableMfaRequest body,
                               @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                               @Parameter(hidden = true) HttpServletRequest request) {
        self.disable(me(jwt), session(jwt), request.getRemoteAddr(), body.password(), body.code());
        return ApiResponses.success();
    }

    // ---------------------------------------------------------------- quản trị

    @GetMapping("/api/v1/users/{userId}/mfa")
    @RequirePermission(value = "mfa:read", description = "Xem trạng thái MFA của người dùng cấp dưới")
    @Operation(operationId = "getUserMfa", summary = "Trạng thái MFA của người dùng",
            description = "Cần quyền mfa:read." + GUARDS + DISABLED)
    BaseResponse<MfaStatusResponse> userStatus(@PathVariable UUID userId,
                                               @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {
        return ApiResponses.success(MfaStatusResponse.of(admin.status(me(jwt), userId)));
    }

    @PutMapping("/api/v1/users/{userId}/mfa/requirement")
    @RequirePermission(value = "mfa:require", description = "Bắt người dùng cấp dưới bật MFA")
    @Operation(operationId = "setUserMfaRequirement", summary = "Bắt hay bỏ bắt người dùng bật MFA",
            description = "Cần quyền mfa:require. Bật thì lần đăng nhập sau người kia phải đăng ký MFA (nếu chưa có). "
                    + "Người khác vừa sửa: IDENTITY-4094 (409)." + GUARDS + DISABLED)
    BaseResponse<UserResponse> setRequirement(@PathVariable UUID userId, @Valid @RequestBody MfaRequirementRequest body,
                                              @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                              @Parameter(hidden = true) HttpServletRequest request) {
        return ApiResponses.success(UserResponse.of(admin.setRequired(me(jwt), request.getRemoteAddr(), userId,
                body.required(), body.version())));
    }

    @PostMapping("/api/v1/users/{userId}/mfa/reset")
    @RequirePermission(value = "mfa:reset", description = "Khôi phục MFA cho người dùng cấp dưới")
    @Operation(operationId = "resetUserMfa", summary = "Khôi phục MFA (người dùng mất điện thoại)",
            description = "Cần quyền mfa:reset. Xóa MFA và mọi mã khôi phục, đăng xuất mọi phiên. Lần đăng nhập sau: "
                    + "bị bắt buộc thì đăng ký lại, không thì chỉ cần mật khẩu. Không đổi mật khẩu." + GUARDS + DISABLED)
    BaseResponse<Void> reset(@PathVariable UUID userId,
                             @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                             @Parameter(hidden = true) HttpServletRequest request) {
        admin.reset(me(jwt), request.getRemoteAddr(), userId);
        return ApiResponses.success();
    }

    private static <T> ResponseEntity<BaseResponse<T>> noStore(T data) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store").body(ApiResponses.success(data));
    }

    private static UUID me(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    private static UUID session(Jwt jwt) {
        String sid = jwt.getClaimAsString("sid");
        return sid == null ? null : UUID.fromString(sid);
    }
}
