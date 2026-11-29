package com.htv.gateway;

import com.htv.api.model.HeaderConstant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Chạy đầu tiên, trước cả bước xác thực. Gateway là biên tin cậy: những gì client tự khai về danh tính
 * không bao giờ được đi tiếp vào trong.
 *
 * <ul>
 *   <li>Xóa các header danh tính/quyền do client tự gửi ({@link #UNTRUSTED}). Danh tính thật nằm trong JWT,
 *       service tự kiểm lại chữ ký.
 *   <li>Giữ {@code X-Trace-Id} của client nếu hợp lệ (chuỗi ngắn, ký tự an toàn), nếu không thì sinh mới.
 *   <li>Luôn sinh {@code X-Request-Id} mới. Trả {@code X-Trace-Id} về client để tra log.
 * </ul>
 */
@Component
class RequestSanitizerFilter implements WebFilter, Ordered {

    static final String REQUEST_ID = "X-Request-Id";

    /** Header chuẩn nội bộ mà chỉ hệ thống được đặt. So sánh không phân biệt hoa thường (HttpHeaders lo việc đó). */
    static final List<String> UNTRUSTED = List.of(
            HeaderConstant.USER_ID, "X-Roles", "X-Permissions", "X-Source-Service", REQUEST_ID);

    private static final Pattern SAFE = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String incoming = exchange.getRequest().getHeaders().getFirst(HeaderConstant.TRACE_ID);
        String traceId = incoming != null && SAFE.matcher(incoming).matches() ? incoming : newId();
        String requestId = newId();

        ServerWebExchange mutated = exchange.mutate().request(r -> r.headers(h -> {
            UNTRUSTED.forEach(h::remove);
            h.set(HeaderConstant.TRACE_ID, traceId);
            h.set(REQUEST_ID, requestId);
        })).build();
        mutated.getAttributes().put(HeaderConstant.TRACE_ID, traceId);
        // beforeCommit: ghi đè giá trị mà service phía sau đã đặt, tránh trả hai header X-Trace-Id.
        mutated.getResponse().beforeCommit(() -> {
            mutated.getResponse().getHeaders().set(HeaderConstant.TRACE_ID, traceId);
            return Mono.empty();
        });
        return chain.filter(mutated);
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    private static String newId() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
