package com.htv.gateway;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Thuộc tính {@code htv.gateway.*}.
 *
 * @param publicPaths đường dẫn (kiểu Ant) không cần JWT. Mọi đường dẫn khác bắt buộc có JWT hợp lệ.
 * @param permissions cách lấy quyền để kiểm quyền thô theo route
 */
@ConfigurationProperties(prefix = "htv.gateway")
public record GatewayProperties(
        @DefaultValue({"/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/logout",
                "/api/v1/auth/mfa/verify", "/api/v1/auth/mfa/enroll", "/api/v1/auth/mfa/enroll/confirm",
                "/.well-known/jwks.json"}) List<String> publicPaths,
        @DefaultValue Permissions permissions) {

    public GatewayProperties {
        publicPaths = List.copyOf(publicPaths);
    }

    /**
     * @param redisTimeout thời gian chờ Redis tối đa trước khi hỏi identity
     * @param retries      số lần thử lại gRPC tối đa (không tính lần đầu), chỉ với lỗi tạm thời
     * @param retryBackoff thời gian chờ ban đầu giữa các lần thử (tăng dần, có jitter)
     * @param totalTimeout trần cho cả chuỗi hỏi identity, gồm mọi lần thử
     */
    public record Permissions(@DefaultValue("300ms") Duration redisTimeout, @DefaultValue("2") int retries,
                              @DefaultValue("100ms") Duration retryBackoff,
                              @DefaultValue("4s") Duration totalTimeout) {
    }
}
