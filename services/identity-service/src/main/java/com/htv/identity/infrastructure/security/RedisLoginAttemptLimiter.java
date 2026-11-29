package com.htv.identity.infrastructure.security;

import com.htv.identity.application.port.LoginAttemptLimiter;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Đếm lần đăng nhập sai theo tên đăng nhập trong Redis (dùng chung giữa các instance). Khóa tự hết hạn sau
 * {@code lockout} kể từ lần sai đầu tiên.
 *
 * <p>Redis lỗi thì cho đăng nhập tiếp và ghi cảnh báo: ưu tiên không làm sập đăng nhập vì một cache.
 * Đổi lại, trong lúc Redis lỗi không có giới hạn đoán mật khẩu.
 */
class RedisLoginAttemptLimiter implements LoginAttemptLimiter {

    private static final Logger LOG = LoggerFactory.getLogger(RedisLoginAttemptLimiter.class);
    private static final String PREFIX = "iam:login:fail:";

    private final StringRedisTemplate redis;
    private final AuthProperties.Login properties;

    RedisLoginAttemptLimiter(StringRedisTemplate redis, AuthProperties.Login properties) {
        this.redis = redis;
        this.properties = properties;
    }

    @Override
    public boolean isBlocked(String username) {
        try {
            String value = redis.opsForValue().get(key(username));
            return value != null && Long.parseLong(value) >= properties.getMaxFailures();
        } catch (RuntimeException e) {
            LOG.warn("Login limiter unavailable (isBlocked): {}", e.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public void recordFailure(String username) {
        try {
            String key = key(username);
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redis.expire(key, properties.getLockout());
            }
        } catch (RuntimeException e) {
            LOG.warn("Login limiter unavailable (recordFailure): {}", e.getClass().getSimpleName());
        }
    }

    @Override
    public void reset(String username) {
        try {
            redis.delete(key(username));
        } catch (RuntimeException e) {
            LOG.warn("Login limiter unavailable (reset): {}", e.getClass().getSimpleName());
        }
    }

    private static String key(String username) {
        return PREFIX + username.toLowerCase(Locale.ROOT);
    }
}
