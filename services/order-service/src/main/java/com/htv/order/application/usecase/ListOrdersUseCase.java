package com.htv.order.application.usecase;

import com.htv.api.model.CursorPage;
import com.htv.order.application.dto.OrderView;
import com.htv.order.domain.model.OrderEntity;
import com.htv.order.domain.repository.OrderRepository;
import com.htv.shared.common.BusinessException;
import com.htv.shared.common.CommonErrorCode;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Danh sách đơn mới nhất trước, phân trang theo con trỏ. Hỏi {@code limit + 1} dòng để biết còn trang sau
 * mà không cần đếm tổng. Con trỏ là id của dòng cuối trang trước.
 */
@Service
public class ListOrdersUseCase {

    public static final int DEFAULT_LIMIT = 20;
    public static final int MAX_LIMIT = 100;

    private final OrderRepository orders;

    public ListOrdersUseCase(OrderRepository orders) {
        this.orders = orders;
    }

    @Transactional(readOnly = true)
    public CursorPage<OrderView> execute(String cursor, Integer requestedLimit) {
        int limit = requestedLimit == null ? DEFAULT_LIMIT : Math.min(Math.max(requestedLimit, 1), MAX_LIMIT);
        List<OrderEntity> rows = orders.findNewestAfter(parse(cursor), limit + 1);
        boolean hasMore = rows.size() > limit;
        List<OrderEntity> page = hasMore ? rows.subList(0, limit) : rows;
        String next = hasMore ? page.get(page.size() - 1).getId().toString() : null;
        return new CursorPage<>(page.stream().map(OrderView::of).toList(), next);
    }

    private static UUID parse(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(cursor);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "invalid cursor", e);
        }
    }
}
