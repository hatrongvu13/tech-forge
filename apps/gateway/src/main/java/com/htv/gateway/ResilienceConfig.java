package com.htv.gateway;

import com.htv.shared.auth.PermissionProvider;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cloud.circuitbreaker.resilience4j.ReactiveResilience4JCircuitBreakerFactory;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JConfigBuilder;
import org.springframework.cloud.client.circuitbreaker.Customizer;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreakerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;

/**
 * Chịu lỗi của Gateway.
 *
 * <ul>
 *   <li>Mọi circuit breaker: mở khi quá nửa trong 20 lời gọi gần nhất lỗi (cần tối thiểu 10), chờ 10 giây rồi
 *       thử 3 lời gọi. Giới hạn thời gian 12 giây, lớn hơn {@code response-timeout} 10 giây của HTTP client để
 *       timeout của client là bên quyết định, không bị cắt sớm.
 *   <li>Breaker {@code identity-permissions} (hỏi quyền qua gRPC): giới hạn thời gian 5 giây, lớn hơn trần
 *       {@code htv.gateway.permissions.total-timeout}.
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
class ResilienceConfig {

    static final String PERMISSIONS_BREAKER = "identity-permissions";

    @Bean
    Customizer<ReactiveResilience4JCircuitBreakerFactory> circuitBreakers() {
        CircuitBreakerConfig breaker = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(20)
                .minimumNumberOfCalls(10)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(10))
                .permittedNumberOfCallsInHalfOpenState(3)
                .build();
        return factory -> {
            factory.configureDefault(id -> new Resilience4JConfigBuilder(id)
                    .circuitBreakerConfig(breaker)
                    .timeLimiterConfig(TimeLimiterConfig.custom().timeoutDuration(Duration.ofSeconds(12)).build())
                    .build());
            factory.configure(builder -> builder
                    .circuitBreakerConfig(breaker)
                    .timeLimiterConfig(TimeLimiterConfig.custom().timeoutDuration(Duration.ofSeconds(5)).build()),
                    PERMISSIONS_BREAKER);
        };
    }

    @Bean
    PermissionLookup permissionLookup(ReactiveStringRedisTemplate redis,
                                      @Qualifier("grpcPermissionProvider") PermissionProvider identity,
                                      ReactiveCircuitBreakerFactory<?, ?> breakers, GatewayProperties properties) {
        return new RedisGrpcPermissionLookup(redis, identity, breakers.create(PERMISSIONS_BREAKER),
                properties.permissions());
    }
}
