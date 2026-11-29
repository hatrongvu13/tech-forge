package com.htv.order.application.dto;

import com.htv.order.domain.enums.OrderStatus;
import com.htv.order.domain.model.OrderEntity;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Dữ liệu đơn hàng trả ra ngoài. Không lộ entity cho tầng giao diện. Mọi trường đều có giá trị. */
public record OrderView(@NotNull UUID id, @NotNull String code, @NotNull OrderStatus status,
                        @NotNull BigDecimal totalAmount, @NotNull String currency, @NotNull Instant createdAt) {

    public static OrderView of(OrderEntity o) {
        return new OrderView(o.getId(), o.getCode(), o.getStatus(), o.getTotalAmount(), o.getCurrency(),
                o.getCreatedAt());
    }
}
