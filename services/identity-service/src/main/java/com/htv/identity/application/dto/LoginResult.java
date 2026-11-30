package com.htv.identity.application.dto;

import com.htv.identity.application.port.MfaChallengeStore.Purpose;
import java.time.Instant;

/**
 * Kết quả đăng nhập bằng mật khẩu: hoặc đã có token, hoặc còn bước MFA (đúng một trong hai khác null).
 *
 * @param mfa bước tiếp theo: nhập mã ({@code VERIFY}) hoặc phải đăng ký MFA trước ({@code ENROLL})
 */
public record LoginResult(TokenPair tokens, MfaPrompt mfa) {

    public LoginResult {
        if ((tokens == null) == (mfa == null)) {
            throw new IllegalArgumentException("exactly one of tokens and mfa");
        }
    }

    public static LoginResult authenticated(TokenPair tokens) {
        return new LoginResult(tokens, null);
    }

    public static LoginResult mfa(String challengeId, Purpose purpose, Instant expiresAt) {
        return new LoginResult(null, new MfaPrompt(challengeId, purpose, expiresAt));
    }

    public record MfaPrompt(String challengeId, Purpose purpose, Instant expiresAt) {
    }
}
