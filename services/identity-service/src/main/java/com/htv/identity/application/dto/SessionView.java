package com.htv.identity.application.dto;

import com.htv.identity.domain.model.identity.UserSessionEntity;
import java.time.Instant;
import java.util.UUID;

/**
 * Một phiên đăng nhập đang mở (một thiết bị).
 *
 * @param amr     cách xác thực, ví dụ "pwd" hay "pwd otp"
 * @param current là phiên của chính lời gọi này
 */
public record SessionView(UUID id, String channel, String ipAddress, String userAgent, Instant createdAt,
                          Instant expiresAt, String amr, boolean current) {

    public static SessionView of(UserSessionEntity s, UUID currentSessionId) {
        return new SessionView(s.getId(), s.getChannel(), s.getIpAddress(), s.getUserAgent(), s.getCreatedAt(),
                s.getExpiresAt(), s.getAmr(), s.getId().equals(currentSessionId));
    }
}
