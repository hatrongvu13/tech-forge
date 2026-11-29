package com.htv.gateway;

import com.htv.shared.auth.PermissionCacheKeys;
import com.htv.shared.auth.PermissionProvider;
import com.htv.shared.common.BusinessException;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreaker;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.util.retry.Retry;

/**
 * Lấy quyền theo thứ tự: (1) Redis, nơi identity ghi cache quyền; (2) hỏi identity qua gRPC khi Redis thiếu
 * khóa hoặc lỗi. Không có dữ liệu đáng tin thì báo lỗi để Gateway từ chối, không tự cho phép.
 *
 * <p>Gọi gRPC: deadline mỗi lời gọi do grpc-starter đặt; thử lại tối đa {@code retries} lần, chỉ với lỗi tạm thời
 * ({@code UNAVAILABLE}, {@code DEADLINE_EXCEEDED}), có backoff và jitter; cả chuỗi bị chặn bởi {@code totalTimeout};
 * circuit breaker bọc ngoài để identity chết không bị dồn thêm tải. Lời gọi gRPC chặn luồng nên chạy trên
 * scheduler riêng, không chạy trên luồng Netty của Gateway.
 */
class RedisGrpcPermissionLookup implements PermissionLookup {

    private static final Logger LOG = LoggerFactory.getLogger(RedisGrpcPermissionLookup.class);

    private final ReactiveStringRedisTemplate redis;
    private final PermissionProvider identity;
    private final ReactiveCircuitBreaker breaker;
    private final GatewayProperties.Permissions properties;

    RedisGrpcPermissionLookup(ReactiveStringRedisTemplate redis, PermissionProvider identity,
                              ReactiveCircuitBreaker breaker, GatewayProperties.Permissions properties) {
        this.redis = redis;
        this.identity = identity;
        this.breaker = breaker;
        this.properties = properties;
    }

    @Override
    public Mono<Set<String>> permissionsOf(UUID userId) {
        return fromRedis(userId).switchIfEmpty(Mono.defer(() -> fromIdentity(userId)));
    }

    /** Rỗng (không phát phần tử) khi khóa không có hoặc Redis lỗi; có phần tử (kể cả tập rỗng) khi tìm thấy. */
    private Mono<Set<String>> fromRedis(UUID userId) {
        return redis.opsForSet().members(PermissionCacheKeys.userKey(userId))
                .collect(HashSet<String>::new, Set::add)
                .timeout(properties.redisTimeout())
                .flatMap(members -> {
                    if (members.isEmpty()) {
                        return Mono.<Set<String>>empty(); // khóa không có: chưa cache
                    }
                    members.remove(PermissionCacheKeys.NONE); // dấu "không có quyền nào"
                    return Mono.<Set<String>>just(Set.copyOf(members));
                })
                .onErrorResume(e -> {
                    LOG.warn("Permission cache (Redis) unavailable, asking identity: {}", e.getClass().getSimpleName());
                    return Mono.empty();
                });
    }

    private Mono<Set<String>> fromIdentity(UUID userId) {
        Mono<Set<String>> call = Mono.fromCallable(() -> identity.permissionsOf(userId))
                .subscribeOn(Schedulers.boundedElastic())
                .retryWhen(Retry.backoff(properties.retries(), properties.retryBackoff())
                        .jitter(0.5).filter(RedisGrpcPermissionLookup::isTransient)
                        .onRetryExhaustedThrow((spec, signal) -> signal.failure()))
                .timeout(properties.totalTimeout())
                .onErrorResume(e -> notFound(e) ? Mono.just(Set.<String>of()) : Mono.error(e));
        return breaker.run(call, e -> {
            LOG.warn("Cannot get permissions for a user, denying: {}", e.getClass().getSimpleName());
            return Mono.error(e);
        });
    }

    private static StatusRuntimeException grpcStatus(Throwable e) {
        Throwable t = e;
        while (t != null) {
            if (t instanceof StatusRuntimeException s) {
                return s;
            }
            t = t.getCause();
        }
        return null;
    }

    /** Chỉ lỗi tạm thời mới thử lại. Lỗi cấu hình hay lỗi nghiệp vụ thử lại cũng không khác. */
    static boolean isTransient(Throwable e) {
        StatusRuntimeException s = grpcStatus(e);
        return s != null && (s.getStatus().getCode() == Status.Code.UNAVAILABLE
                || s.getStatus().getCode() == Status.Code.DEADLINE_EXCEEDED);
    }

    /** Identity trả NOT_FOUND: người dùng không còn tồn tại, tức là không có quyền nào. */
    private static boolean notFound(Throwable e) {
        StatusRuntimeException s = grpcStatus(e);
        return e instanceof BusinessException && s != null && s.getStatus().getCode() == Status.Code.NOT_FOUND;
    }
}
