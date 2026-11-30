package com.htv.gateway;

import com.htv.shared.common.CommonErrorCode;
import java.net.InetSocketAddress;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;

/**
 * Xác thực tại biên: mọi đường dẫn cần JWT hợp lệ (chữ ký, hạn, {@code iss}, {@code aud}), trừ danh sách công khai.
 * Khóa công khai và các quy tắc kiểm do Spring Boot dựng từ {@code spring.security.oauth2.resourceserver.jwt.*}.
 *
 * <p>Gateway chỉ xác thực danh tính. Việc phân quyền nghiệp vụ nằm ở service sở hữu nghiệp vụ.
 */
@Configuration(proxyBeanMethods = false)
@EnableWebFluxSecurity
class GatewaySecurityConfig {

    @Bean
    SecurityWebFilterChain gatewaySecurity(ServerHttpSecurity http, GatewayProperties properties, Environment environment) {
        String[] publicPaths = properties.publicPaths().toArray(String[]::new);
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .authorizeExchange(a -> a
                        // cổng quản trị riêng (probe của kubelet, Prometheus): không đưa ra ngoài nên không đòi JWT
                        .matchers(managementPort(environment)).permitAll()
                        // yêu cầu hỏi trước (CORS preflight) không mang JWT; việc cho phép nguồn do globalcors quyết định
                        .pathMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .pathMatchers(publicPaths).permitAll()
                        .anyExchange().authenticated())
                .oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults())
                        .authenticationEntryPoint(ENTRY_POINT).accessDeniedHandler(DENIED))
                .exceptionHandling(e -> e.authenticationEntryPoint(ENTRY_POINT).accessDeniedHandler(DENIED))
                .build();
    }

    /**
     * Khớp yêu cầu đến cổng quản trị ({@code management.server.port}). Chỉ khớp khi cổng đó KHÁC cổng API; nếu hai cổng
     * trùng thì không khớp gì (nếu không, mọi đường dẫn của API sẽ thành công khai). Bản servlet của việc này nằm ở
     * {@code ManagementPortRequestMatcher} trong security-starter.
     */
    static ServerWebExchangeMatcher managementPort(Environment environment) {
        return exchange -> {
            Integer management = environment.getProperty("management.server.port", Integer.class);
            Integer api = environment.getProperty("server.port", Integer.class);
            InetSocketAddress local = exchange.getRequest().getLocalAddress();
            boolean separate = management != null && management > 0 && !management.equals(api);
            return separate && local != null && local.getPort() == management
                    ? ServerWebExchangeMatcher.MatchResult.match()
                    : ServerWebExchangeMatcher.MatchResult.notMatch();
        };
    }

    private static final ServerAuthenticationEntryPoint ENTRY_POINT =
            (exchange, ex) -> ErrorResponses.write(exchange, CommonErrorCode.UNAUTHORIZED);

    private static final ServerAccessDeniedHandler DENIED =
            (exchange, ex) -> ErrorResponses.write(exchange, CommonErrorCode.FORBIDDEN);
}
