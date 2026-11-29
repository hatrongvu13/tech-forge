package com.htv.gateway;

import com.htv.shared.common.CommonErrorCode;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;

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
    SecurityWebFilterChain gatewaySecurity(ServerHttpSecurity http, GatewayProperties properties) {
        String[] publicPaths = properties.publicPaths().toArray(String[]::new);
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .authorizeExchange(a -> a
                        // yêu cầu hỏi trước (CORS preflight) không mang JWT; việc cho phép nguồn do globalcors quyết định
                        .pathMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .pathMatchers(publicPaths).permitAll()
                        .anyExchange().authenticated())
                .oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults())
                        .authenticationEntryPoint(ENTRY_POINT).accessDeniedHandler(DENIED))
                .exceptionHandling(e -> e.authenticationEntryPoint(ENTRY_POINT).accessDeniedHandler(DENIED))
                .build();
    }

    private static final ServerAuthenticationEntryPoint ENTRY_POINT =
            (exchange, ex) -> ErrorResponses.write(exchange, CommonErrorCode.UNAUTHORIZED);

    private static final ServerAccessDeniedHandler DENIED =
            (exchange, ex) -> ErrorResponses.write(exchange, CommonErrorCode.FORBIDDEN);
}
