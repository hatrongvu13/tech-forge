package com.htv.gateway;

import com.htv.api.model.HeaderConstant;
import com.htv.shared.common.ErrorCode;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Ghi lỗi ở biên với cùng dạng {@code BaseResponse} của các service. Chuỗi cố định; traceId đã được
 * {@link RequestSanitizerFilter} lọc ký tự an toàn nên có thể đặt thẳng vào JSON.
 */
final class ErrorResponses {

    private ErrorResponses() {
    }

    static Mono<Void> write(ServerWebExchange exchange, ErrorCode code) {
        ServerHttpResponse response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.empty();
        }
        response.setStatusCode(HttpStatusCode.valueOf(code.httpStatus()));
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        if (code.httpStatus() == 401) {
            response.getHeaders().set("WWW-Authenticate", "Bearer");
        }
        if (code.httpStatus() == 503) {
            response.getHeaders().set("Retry-After", "5");
        }
        Object trace = exchange.getAttribute(HeaderConstant.TRACE_ID);
        String json = "{\"traceId\":" + (trace == null ? "null" : "\"" + trace + "\"")
                + ",\"code\":\"" + code.code() + "\",\"message\":\"" + code.message() + "\",\"data\":null}";
        DataBuffer buffer = response.bufferFactory().wrap(json.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }
}
