package com.htv.identity.application.port;

import java.time.Instant;
import java.util.UUID;

/** Phát access token (JWT). Token không chứa quyền, chỉ danh tính và phiên. */
public interface AccessTokenIssuer {

    /** @param amr cách xác thực của phiên ("pwd" hay "pwd otp"), thành claim {@code amr} (RFC 8176) */
    IssuedAccessToken issue(UUID userId, UUID sessionId, String amr);

    record IssuedAccessToken(String value, Instant expiresAt) {
    }
}
