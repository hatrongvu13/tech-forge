package com.htv.identity.application.dto;

import java.time.Instant;

/**
 * Kết quả đăng nhập hoặc làm mới.
 *
 * @param accessToken     JWT, ngắn hạn
 * @param accessExpiresAt hạn của access token
 * @param refreshToken    giá trị gốc, chỉ có ở đây một lần
 * @param refreshExpiresAt hạn của refresh token
 */
public record TokenPair(String accessToken, Instant accessExpiresAt, String refreshToken, Instant refreshExpiresAt) {
}
