package com.htv.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.htv.shared.auth.PermissionCacheKeys;
import com.htv.shared.auth.PermissionProvider;
import com.htv.shared.common.BusinessException;
import com.htv.shared.common.CommonErrorCode;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreaker;
import org.springframework.data.redis.core.ReactiveSetOperations;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Thứ tự Redis -> identity, thử lại chỉ với lỗi tạm thời, và luôn từ chối khi không có dữ liệu đáng tin. */
@SuppressWarnings({"unchecked", "rawtypes"})
class RedisGrpcPermissionLookupTest {

    private final UUID user = UUID.randomUUID();
    private final String key = PermissionCacheKeys.userKey(user);

    private final ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
    private final ReactiveSetOperations<String, String> sets = mock(ReactiveSetOperations.class);
    private final PermissionProvider identity = mock(PermissionProvider.class);
    private final ReactiveCircuitBreaker breaker = mock(ReactiveCircuitBreaker.class);

    private RedisGrpcPermissionLookup lookup;

    @BeforeEach
    void setUp() {
        when(redis.opsForSet()).thenReturn(sets);
        // breaker giả: chạy thẳng, lỗi đi qua fallback
        when(breaker.run(any(Mono.class), any(Function.class))).thenAnswer(
                i -> ((Mono) i.getArgument(0)).onErrorResume((Function) i.getArgument(1)));
        lookup = new RedisGrpcPermissionLookup(redis, identity, breaker, new GatewayProperties.Permissions(
                Duration.ofMillis(200), 2, Duration.ofMillis(5), Duration.ofSeconds(3)));
    }

    private static BusinessException grpcFailure(Status status) {
        return new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE, "identity: " + status.getCode(),
                new StatusRuntimeException(status));
    }

    @Test
    void cacheHitDoesNotAskIdentity() {
        when(sets.members(key)).thenReturn(Flux.just("order:read", "order:create"));

        assertThat(lookup.permissionsOf(user).block()).containsExactlyInAnyOrder("order:read", "order:create");
        verify(identity, never()).permissionsOf(any());
    }

    @Test
    void noneMarkerMeansNoPermissionsWithoutAskingIdentity() {
        when(sets.members(key)).thenReturn(Flux.just(PermissionCacheKeys.NONE));

        assertThat(lookup.permissionsOf(user).block()).isEmpty();
        verify(identity, never()).permissionsOf(any());
    }

    @Test
    void cacheMissAsksIdentity() {
        when(sets.members(key)).thenReturn(Flux.empty());
        when(identity.permissionsOf(user)).thenReturn(Set.of("order:read"));

        assertThat(lookup.permissionsOf(user).block()).containsExactly("order:read");
    }

    @Test
    void redisFailureFallsBackToIdentity() {
        when(sets.members(key)).thenReturn(Flux.error(new IllegalStateException("redis down")));
        when(identity.permissionsOf(user)).thenReturn(Set.of("*"));

        assertThat(lookup.permissionsOf(user).block()).containsExactly("*");
    }

    @Test
    void transientIdentityErrorsAreRetriedThenSucceed() {
        when(sets.members(key)).thenReturn(Flux.empty());
        when(identity.permissionsOf(user))
                .thenThrow(grpcFailure(Status.UNAVAILABLE))
                .thenThrow(grpcFailure(Status.DEADLINE_EXCEEDED))
                .thenReturn(Set.of("order:read"));

        assertThat(lookup.permissionsOf(user).block()).containsExactly("order:read");
        verify(identity, times(3)).permissionsOf(user);
    }

    @Test
    void retriesAreLimitedAndTheFailureIsReported() {
        when(sets.members(key)).thenReturn(Flux.empty());
        when(identity.permissionsOf(user)).thenThrow(grpcFailure(Status.UNAVAILABLE));

        assertThatThrownBy(() -> lookup.permissionsOf(user).block()).isInstanceOf(BusinessException.class);
        verify(identity, times(3)).permissionsOf(user); // lần đầu + 2 lần thử lại
    }

    @Test
    void nonTransientErrorsAreNotRetriedAndNeverBecomeAnEmptySet() {
        when(sets.members(key)).thenReturn(Flux.empty());
        when(identity.permissionsOf(user)).thenThrow(grpcFailure(Status.PERMISSION_DENIED));

        assertThatThrownBy(() -> lookup.permissionsOf(user).block()).isInstanceOf(BusinessException.class);
        verify(identity, times(1)).permissionsOf(user);
    }

    @Test
    void unknownUserHasNoPermissions() {
        when(sets.members(key)).thenReturn(Flux.empty());
        when(identity.permissionsOf(user)).thenThrow(grpcFailure(Status.NOT_FOUND));

        assertThat(lookup.permissionsOf(user).block()).isEmpty();
        verify(identity, times(1)).permissionsOf(user);
    }
}
