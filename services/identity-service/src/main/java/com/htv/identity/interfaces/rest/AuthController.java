package com.htv.identity.interfaces.rest;

import com.htv.identity.application.dto.TokenPair;
import com.htv.identity.application.usecase.LoginUseCase;
import com.htv.identity.application.usecase.LogoutUseCase;
import com.htv.identity.application.usecase.RefreshTokenUseCase;
import com.htv.identity.interfaces.rest.AuthDtos.LoginRequest;
import com.htv.identity.interfaces.rest.AuthDtos.RefreshRequest;
import com.htv.identity.interfaces.rest.AuthDtos.TokenResponse;
import com.htv.api.model.BaseResponse;
import com.htv.starter.web.ApiResponses;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Đăng nhập, làm mới, đăng xuất.
 *
 * <p>Client gửi header {@code X-Client-Type}: {@code web} hoặc {@code android}. Với {@code web}, refresh nằm
 * trong cookie {@code HttpOnly; Secure; SameSite=Strict} (JavaScript không đọc được). Với client native, refresh
 * nằm trong body để cất ở Keystore. Header tùy biến còn có tác dụng chặn gửi chéo trang (CSRF) vì trình duyệt
 * phải hỏi trước (preflight) mới được gắn nó.
 */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Auth", description = "Đăng nhập, làm mới và đăng xuất")
class AuthController {

    static final String CLIENT_HEADER = "X-Client-Type";
    static final String REFRESH_COOKIE = "refresh_token";
    private static final String COOKIE_PATH = "/api/v1/auth";
    private static final Set<String> CHANNELS = Set.of("web", "android");

    private static final String CLIENT_DOC = "web: refresh nằm trong cookie HttpOnly (không có trong body). "
            + "android: refresh nằm trong body. Giá trị khác coi như client không rõ.";

    private final LoginUseCase login;
    private final RefreshTokenUseCase refresh;
    private final LogoutUseCase logout;
    private final Clock clock;

    AuthController(LoginUseCase login, RefreshTokenUseCase refresh, LogoutUseCase logout, Clock clock) {
        this.login = login;
        this.refresh = refresh;
        this.logout = logout;
        this.clock = clock;
    }

    @PostMapping("/login")
    @SecurityRequirements
    @Operation(summary = "Đăng nhập bằng tên đăng nhập và mật khẩu",
            description = "Sai tên, sai mật khẩu hoặc tài khoản bị tắt đều trả cùng lỗi IDENTITY-4011 (401). "
                    + "Sai quá 5 lần thì tạm khóa 15 phút (IDENTITY-4291, 429).",
            parameters = @Parameter(name = CLIENT_HEADER, in = ParameterIn.HEADER, description = CLIENT_DOC,
                    schema = @io.swagger.v3.oas.annotations.media.Schema(allowableValues = {"web", "android"})))
    ResponseEntity<BaseResponse<TokenResponse>> login(@Valid @RequestBody LoginRequest body,
                                                      HttpServletRequest request) {
        String channel = channel(request);
        TokenPair pair = login.execute(new LoginUseCase.Command(body.username(), body.password(), channel,
                request.getRemoteAddr(), truncate(request.getHeader(HttpHeaders.USER_AGENT), 500)));
        return respond(pair, channel);
    }

    @PostMapping("/refresh")
    @SecurityRequirements
    @Operation(summary = "Đổi refresh token lấy cặp token mới",
            description = "Mỗi refresh token chỉ dùng một lần. Dùng lại token cũ sẽ thu hồi cả phiên "
                    + "(IDENTITY-4012, 401). Client phải gộp các lần làm mới đồng thời thành một.",
            parameters = @Parameter(name = CLIENT_HEADER, in = ParameterIn.HEADER, description = CLIENT_DOC,
                    schema = @io.swagger.v3.oas.annotations.media.Schema(allowableValues = {"web", "android"})))
    ResponseEntity<BaseResponse<TokenResponse>> refresh(@RequestBody(required = false) RefreshRequest body,
                                                        HttpServletRequest request) {
        String channel = channel(request);
        String token = "web".equals(channel) ? cookie(request) : body == null ? null : body.refreshToken();
        return respond(refresh.execute(token), channel);
    }

    @PostMapping("/logout")
    @SecurityRequirements
    @Operation(summary = "Đăng xuất, thu hồi phiên",
            description = "Gọi lại hoặc gửi token lạ vẫn trả 200 (idempotent). Access token còn sống tối đa vài phút.",
            parameters = @Parameter(name = CLIENT_HEADER, in = ParameterIn.HEADER, description = CLIENT_DOC,
                    schema = @io.swagger.v3.oas.annotations.media.Schema(allowableValues = {"web", "android"})))
    ResponseEntity<BaseResponse<Void>> logout(@RequestBody(required = false) RefreshRequest body,
                                              HttpServletRequest request) {
        String channel = channel(request);
        logout.execute("web".equals(channel) ? cookie(request) : body == null ? null : body.refreshToken());
        ResponseEntity.BodyBuilder response = ResponseEntity.ok();
        if ("web".equals(channel)) {
            response.header(HttpHeaders.SET_COOKIE, refreshCookie("", Duration.ZERO).toString());
        }
        return response.body(ApiResponses.success());
    }

    private ResponseEntity<BaseResponse<TokenResponse>> respond(TokenPair pair, String channel) {
        long expiresIn = Math.max(0, Duration.between(clock.instant(), pair.accessExpiresAt()).toSeconds());
        boolean web = "web".equals(channel);
        TokenResponse data = new TokenResponse(pair.accessToken(), "Bearer", expiresIn,
                web ? null : pair.refreshToken());
        ResponseEntity.BodyBuilder response = ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store");
        if (web) {
            Duration maxAge = Duration.between(Instant.now(clock), pair.refreshExpiresAt());
            response.header(HttpHeaders.SET_COOKIE, refreshCookie(pair.refreshToken(), maxAge).toString());
        }
        return response.body(ApiResponses.success(data));
    }

    private static ResponseCookie refreshCookie(String value, Duration maxAge) {
        return ResponseCookie.from(REFRESH_COOKIE, value)
                .httpOnly(true).secure(true).sameSite("Strict").path(COOKIE_PATH).maxAge(maxAge).build();
    }

    private static String cookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie c : cookies) {
            if (REFRESH_COOKIE.equals(c.getName())) {
                return c.getValue();
            }
        }
        return null;
    }

    /** Chỉ nhận giá trị đã biết, còn lại là "other" (giá trị này được ghi vào DB nên không tin chuỗi tùy ý). */
    private static String channel(HttpServletRequest request) {
        String value = request.getHeader(CLIENT_HEADER);
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        return CHANNELS.contains(normalized) ? normalized : "other";
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
