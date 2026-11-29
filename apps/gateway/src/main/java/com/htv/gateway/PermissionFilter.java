package com.htv.gateway;

import com.htv.shared.auth.PermissionCodes;
import com.htv.shared.common.CommonErrorCode;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Kiểm quyền thô tại Gateway: route nào khai báo {@code metadata.permission} thì người dùng phải có quyền đó
 * (hoặc một quyền bao trùm, ví dụ {@code order:*} hay {@code *}). Route không khai báo thì chỉ cần đăng nhập.
 *
 * <p>Đây là lớp chặn sớm cho các thao tác rõ ràng theo URL. Service sở hữu nghiệp vụ vẫn kiểm quyền chi tiết
 * bằng {@code @RequirePermission}; Gateway không phải nơi duy nhất.
 *
 * <p>Fail-closed: không lấy được quyền đáng tin (Redis và identity đều không trả lời, hoặc breaker mở) thì trả
 * 503, không bao giờ cho qua.
 */
@Component
class PermissionFilter implements GlobalFilter, Ordered {

    static final String METADATA_KEY = "permission";
    private static final Logger LOG = LoggerFactory.getLogger(PermissionFilter.class);

    private final PermissionLookup lookup;

    PermissionFilter(PermissionLookup lookup) {
        this.lookup = lookup;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        Route route = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
        Object required = route == null ? null : route.getMetadata().get(METADATA_KEY);
        if (required == null) {
            return chain.filter(exchange);
        }
        String permission = required.toString();
        // Optional để phân biệt "không có JWT" với "Mono<Void> hoàn tất rỗng" (Mono<Void> luôn rỗng).
        return ReactiveSecurityContextHolder.getContext()
                .map(ctx -> Optional.ofNullable(ctx.getAuthentication())
                        .filter(JwtAuthenticationToken.class::isInstance)
                        .map(a -> ((JwtAuthenticationToken) a).getToken()))
                .defaultIfEmpty(Optional.empty())
                .flatMap(jwt -> jwt.isPresent()
                        ? check(exchange, chain, jwt.get(), permission)
                        // route cần quyền mà không có JWT hợp lệ thì đã bị chặn 401 từ trước; chặn thêm cho chắc
                        : ErrorResponses.write(exchange, CommonErrorCode.UNAUTHORIZED));
    }

    private Mono<Void> check(ServerWebExchange exchange, GatewayFilterChain chain, Jwt jwt, String permission) {
        UUID userId;
        try {
            userId = UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException e) {
            return ErrorResponses.write(exchange, CommonErrorCode.UNAUTHORIZED);
        }
        UUID user = userId;
        // onErrorResume đặt NGAY SAU lookup để chỉ bắt lỗi lấy quyền, không bắt lỗi của service phía sau.
        return lookup.permissionsOf(user)
                .map(Optional::of)
                // không có dữ liệu thì coi như không lấy được quyền (từ chối), không bao giờ cho qua
                .defaultIfEmpty(Optional.empty())
                .onErrorResume(e -> {
                    LOG.warn("Denied {} for user {}: permissions unavailable ({})", exchange.getRequest().getPath(),
                            user, e.getClass().getSimpleName());
                    return Mono.just(Optional.<Set<String>>empty());
                })
                .flatMap(granted -> {
                    if (granted.isEmpty()) {
                        return ErrorResponses.write(exchange, CommonErrorCode.SERVICE_UNAVAILABLE);
                    }
                    if (PermissionCodes.anyCovers(granted.get(), permission)) {
                        return chain.filter(exchange);
                    }
                    LOG.info("Denied {} for user {}: missing permission {}", exchange.getRequest().getPath(), user,
                            permission);
                    return ErrorResponses.write(exchange, CommonErrorCode.FORBIDDEN);
                });
    }

    @Override
    public int getOrder() {
        return 0;
    }
}
