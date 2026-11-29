package com.htv.identity.interfaces.rest;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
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

    record MeResponse(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String username,
            @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED, nullable = true) String email,
            @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED, nullable = true) String fullName,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Set<String> permissions) {
    }
}
