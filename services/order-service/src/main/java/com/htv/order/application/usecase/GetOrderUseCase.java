package com.htv.order.application.usecase;

import com.htv.order.application.dto.OrderView;
import com.htv.order.domain.OrderErrorCode;
import com.htv.order.domain.repository.OrderRepository;
import com.htv.shared.common.BusinessException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GetOrderUseCase {

    private final OrderRepository orders;

    public GetOrderUseCase(OrderRepository orders) {
        this.orders = orders;
    }

    @Transactional(readOnly = true)
    public OrderView execute(UUID id) {
        return orders.findById(id).map(OrderView::of)
                .orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
    }
}
