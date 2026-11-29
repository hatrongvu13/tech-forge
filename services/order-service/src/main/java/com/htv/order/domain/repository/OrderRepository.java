package com.htv.order.domain.repository;

import com.htv.order.domain.model.OrderEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository {

    OrderEntity save(OrderEntity order);

    Optional<OrderEntity> findById(UUID id);

    /**
     * Lấy tối đa {@code limit} đơn mới nhất, bắt đầu sau con trỏ {@code after} (id nhỏ hơn; null = từ đầu).
     * Sắp xếp theo id giảm dần; id là UUIDv7 nên cũng là thứ tự thời gian.
     */
    List<OrderEntity> findNewestAfter(UUID after, int limit);
}
