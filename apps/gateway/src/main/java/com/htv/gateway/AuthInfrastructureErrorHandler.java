package com.htv.gateway;

import com.htv.shared.common.CommonErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;

/**
 * Lỗi hạ tầng khi xác thực (ví dụ không tải được JWKS của identity) không phải lỗi của client. Spring Security
 * ném {@link AuthenticationServiceException} thay vì 401 để không che lỗi này; ở đây đổi thành 503 để client thử lại,
 * thay vì 500 khó hiểu. JWT sai/hết hạn vẫn là 401 như cũ.
 */
@Component
@Order(-2)
class AuthInfrastructureErrorHandler implements WebExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(AuthInfrastructureErrorHandler.class);

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        if (ex instanceof AuthenticationServiceException) {
            LOG.warn("Cannot verify JWT, the identity key source is unavailable: {}", ex.getMessage());
            return ErrorResponses.write(exchange, CommonErrorCode.SERVICE_UNAVAILABLE);
        }
        return Mono.error(ex);
    }
}
