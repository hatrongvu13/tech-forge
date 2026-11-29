package com.htv.order.application.usecase;

import com.htv.order.application.dto.OrderView;
import com.htv.order.domain.model.OrderEntity;
import com.htv.order.domain.repository.OrderRepository;
import com.htv.shared.common.BusinessException;
import com.htv.shared.common.CommonErrorCode;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Tạo đơn mới cho người dùng hiện tại. Mã đơn ngẫu nhiên, không đoán được và không lộ số lượng đơn. */
@Service
public class CreateOrderUseCase {

    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 10;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final OrderRepository orders;

    public CreateOrderUseCase(OrderRepository orders) {
        this.orders = orders;
    }

    @Transactional
    public OrderView execute(UUID ownerUserId, BigDecimal totalAmount, String currency) {
        OrderEntity order;
        try {
            order = OrderEntity.place(newCode(), ownerUserId, totalAmount, currency);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(CommonErrorCode.INVALID_REQUEST, e.getMessage(), e);
        }
        return OrderView.of(orders.save(order));
    }

    private static String newCode() {
        StringBuilder sb = new StringBuilder("ORD-");
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }
}
