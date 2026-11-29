package com.htv.identity.application.port;

import java.time.Instant;
import java.util.UUID;

/** Phát access token (JWT). Token không chứa quyền, chỉ danh tính và phiên. */
public interface AccessTokenIssuer {

    IssuedAccessToken issue(UUID userId, UUID sessionId);

    record IssuedAccessToken(String value, Instant expiresAt) {
    }
}
