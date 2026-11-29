package com.htv.gateway;

import com.htv.shared.common.CommonErrorCode;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** Đích {@code forward:/fallback} của circuit breaker: service phía sau lỗi hoặc đang tạm ngắt. */
@RestController
class FallbackController {

    @RequestMapping("/fallback")
    Mono<Void> fallback(ServerWebExchange exchange) {
        return ErrorResponses.write(exchange, CommonErrorCode.SERVICE_UNAVAILABLE);
    }
}
