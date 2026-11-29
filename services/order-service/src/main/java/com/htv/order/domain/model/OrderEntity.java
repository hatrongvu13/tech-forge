package com.htv.order.domain.model;

import com.htv.order.domain.enums.OrderStatus;
import com.htv.starter.jpa.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Đơn hàng. Mức tối thiểu để chạy luồng chính; nghiệp vụ (dòng hàng, thanh toán) thêm khi có yêu cầu. */
@Entity
@Table(name = "ord_order")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OrderEntity extends AuditableEntity {

    private static final Pattern CURRENCY = Pattern.compile("^[A-Z]{3}$");
    private static final int MAX_SCALE = 2;

    @Column(name = "code", nullable = false, updatable = false, length = 32)
    private String code;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private UUID ownerUserId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private OrderStatus status;

    @Column(name = "total_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalAmount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    public static OrderEntity place(String code, UUID ownerUserId, BigDecimal totalAmount, String currency) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("code must not be blank");
        }
        if (ownerUserId == null) {
            throw new IllegalArgumentException("ownerUserId must not be null");
        }
        if (totalAmount == null || totalAmount.signum() <= 0 || totalAmount.scale() > MAX_SCALE) {
            throw new IllegalArgumentException("totalAmount must be positive with at most 2 decimals");
        }
        if (currency == null || !CURRENCY.matcher(currency).matches()) {
            throw new IllegalArgumentException("currency must be 3 uppercase letters");
        }
        OrderEntity o = new OrderEntity();
        o.code = code;
        o.ownerUserId = ownerUserId;
        o.status = OrderStatus.NEW;
        o.totalAmount = totalAmount;
        o.currency = currency;
        return o;
    }
}
