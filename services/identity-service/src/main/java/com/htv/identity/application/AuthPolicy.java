package com.htv.identity.application;

import java.time.Duration;

/**
 * Chính sách phiên đăng nhập.
 *
 * @param sessionTtl tuổi tối đa của một phiên, cũng là hạn của mọi refresh token trong phiên (không trượt)
 */
public record AuthPolicy(Duration sessionTtl) {

    public AuthPolicy {
        if (sessionTtl == null || sessionTtl.isNegative() || sessionTtl.isZero()) {
            throw new IllegalArgumentException("sessionTtl must be positive");
        }
    }
}
